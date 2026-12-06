package studio.gba.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Spannable;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.EditText;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashMap;

/** Small, dependency-free C editor for the Android GBA tool. */
final class CodeEditorView extends EditText {
    interface SuggestionsListener { void onSuggestions(List<CCompletionEngine.Suggestion> suggestions); }

    private static final int COLOR_TEXT = Color.rgb(238, 232, 220);
    private static final int COLOR_KEYWORD = Color.rgb(255, 190, 74);
    private static final int COLOR_TYPE = Color.rgb(110, 215, 198);
    private static final int COLOR_FUNCTION = Color.rgb(142, 190, 255);
    private static final int COLOR_NUMBER = Color.rgb(205, 163, 255);
    private static final int COLOR_STRING = Color.rgb(237, 145, 156);
    private static final int COLOR_COMMENT = Color.rgb(134, 145, 132);
    private static final int COLOR_PREPROCESSOR = Color.rgb(255, 218, 124);

    private static final Set<String> KEYWORDS = new LinkedHashSet<>(Arrays.asList(
            "auto", "break", "case", "char", "const", "continue", "default", "do", "else", "enum",
            "extern", "for", "goto", "if", "inline", "register", "restrict", "return", "short", "signed",
            "sizeof", "static", "struct", "switch", "typedef", "union", "unsigned", "void", "volatile", "while",
            "bool", "true", "false", "NULL"));
    private static final Set<String> TYPES = new LinkedHashSet<>(Arrays.asList(
            "int", "long", "float", "double", "uint8_t", "uint16_t", "uint32_t", "int8_t", "int16_t", "int32_t",
            "size_t", "bool", "char", "void", "unsigned", "signed", "short"));

    private final LinkedHashSet<String> completionSymbols = new LinkedHashSet<>();
    private final LinkedHashSet<String> projectCompletionSymbols = new LinkedHashSet<>();
    private final LinkedHashSet<String> projectAssetCompletionSymbols = new LinkedHashSet<>();
    private final LinkedHashSet<String> includeHeaders = new LinkedHashSet<>();
    private final java.util.LinkedHashMap<String, String> functionSignatures = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<String, String> projectFunctionSignatures = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<String, String> projectAssetFunctionSignatures = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<String, Map<String, String>> sdkStructureMembers = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<String, Map<String, String>> projectStructureMembers = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<String, String> sdkVariableTypes = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<String, String> projectVariableTypes = new java.util.LinkedHashMap<>();
    private final Handler highlightHandler = new Handler(Looper.getMainLooper());
    private final Runnable highlightTask = () -> applyColors(getText());
    private SuggestionsListener suggestionsListener;
    private TextView lineNumberView;
    private boolean internalEdit;
    private int changedStart;
    private int changedBefore;
    private int changedCount;
    private int removedNewlines;
    private int supplementalNewlines;
    private int lineCount = 1;
    private int renderedLineCount = -1;
    private List<CCompletionEngine.Suggestion> currentSuggestions = new ArrayList<>();

    CodeEditorView(Context context) { super(context); initialize(); }
    CodeEditorView(Context context, AttributeSet attrs) { super(context, attrs); initialize(); }

    private void initialize() {
        setGravity(Gravity.TOP | Gravity.START);
        setTextColor(COLOR_TEXT);
        setHintTextColor(Color.rgb(141, 130, 168));
        setTextSize(12);
        setTypeface(Typeface.MONOSPACE);
        setHorizontallyScrolling(true);
        setShowSoftInputOnFocus(true);
        completionSymbols.addAll(CCompletionEngine.extractIdentifiers(
                "GBA_WIDTH GBA_HEIGHT GBA_MODE_0 GBA_MODE_3 GBA_MODE_4 GBA_KEY_A GBA_KEY_B GBA_KEY_START "
                        + "GBA_KEY_SELECT GBA_KEY_UP GBA_KEY_DOWN GBA_KEY_LEFT GBA_KEY_RIGHT GBA_KEY_L GBA_KEY_R game_main"));
        includeHeaders.addAll(java.util.Arrays.asList("gba.h", "gba_project_assets.h", "stdbool.h", "stddef.h", "stdarg.h", "stdio.h", "stdint.h", "stdlib.h", "string.h"));
        addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                if (internalEdit) return;
                changedStart = start;
                changedBefore = count;
                changedCount = after;
                removedNewlines = 0;
                for (int i = start; i < start + count; i++) if (s.charAt(i) == '\n') removedNewlines++;
            }

            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override public void afterTextChanged(Editable editable) {
                if (internalEdit) return;
                applyTypingAssist(editable);
                highlightHandler.removeCallbacks(highlightTask);
                highlightHandler.postDelayed(highlightTask, 80);
                updateLineNumbers(editable);
                updateSuggestions();
            }
        });
        setOnKeyListener((view, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            boolean requestCompletions = keyCode == KeyEvent.KEYCODE_SPACE
                    && event.isCtrlPressed();
            if ((keyCode == KeyEvent.KEYCODE_TAB || requestCompletions) && !currentSuggestions.isEmpty()) {
                completeSuggestion(currentSuggestions.get(0));
                return true;
            }
            return false;
        });
    }

    void setSuggestionsListener(SuggestionsListener listener) {
        suggestionsListener = listener;
        updateSuggestions();
    }

    void addCompletionSymbols(Iterable<String> symbols) {
        if (symbols == null) return;
        for (String symbol : symbols) if (isIdentifier(symbol)) completionSymbols.add(symbol);
        updateSuggestions();
    }

    void addFunctionSignatures(Map<String, String> signatures) {
        if (signatures == null) return;
        functionSignatures.putAll(signatures);
        completionSymbols.addAll(signatures.keySet());
        updateSuggestions();
    }

    void addIncludeHeaders(Iterable<String> headers) {
        if (headers == null) return;
        for (String header : headers) if (header != null && !header.trim().isEmpty()) includeHeaders.add(header.trim());
        updateSuggestions();
    }

    void setProjectCompletionIndex(Iterable<String> symbols, Map<String, String> signatures) {
        projectCompletionSymbols.clear();
        if (symbols != null) {
            for (String symbol : symbols) if (isIdentifier(symbol)) projectCompletionSymbols.add(symbol);
        }
        projectFunctionSignatures.clear();
        if (signatures != null) projectFunctionSignatures.putAll(signatures);
        projectCompletionSymbols.addAll(projectFunctionSignatures.keySet());
        updateSuggestions();
    }

    void setProjectAssetIndex(Iterable<String> symbols, Map<String, String> signatures) {
        projectAssetCompletionSymbols.clear();
        if (symbols != null) {
            for (String symbol : symbols) if (isIdentifier(symbol)) projectAssetCompletionSymbols.add(symbol);
        }
        projectAssetFunctionSignatures.clear();
        if (signatures != null) projectAssetFunctionSignatures.putAll(signatures);
        projectAssetCompletionSymbols.addAll(projectAssetFunctionSignatures.keySet());
        updateSuggestions();
    }

    void setSdkTypeIndex(Map<String, Map<String, String>> structures, Map<String, String> variables) {
        sdkStructureMembers.clear();
        if (structures != null) sdkStructureMembers.putAll(structures);
        sdkVariableTypes.clear();
        if (variables != null) sdkVariableTypes.putAll(variables);
        updateSuggestions();
    }

    void setProjectTypeIndex(Map<String, Map<String, String>> structures, Map<String, String> variables) {
        projectStructureMembers.clear();
        if (structures != null) projectStructureMembers.putAll(structures);
        projectVariableTypes.clear();
        if (variables != null) projectVariableTypes.putAll(variables);
        updateSuggestions();
    }

    void setDiagnostics(List<CCodeAnalyzer.Diagnostic> diagnostics) {
        Editable editable = getText();
        for (DiagnosticSpan span : editable.getSpans(0, editable.length(), DiagnosticSpan.class)) editable.removeSpan(span);
        if (diagnostics == null) return;
        for (CCodeAnalyzer.Diagnostic diagnostic : diagnostics) {
            if (diagnostic.end <= diagnostic.start || diagnostic.start >= editable.length()) continue;
            int start = Math.max(0, diagnostic.start);
            int end = Math.min(editable.length(), diagnostic.end);
            int tint = diagnostic.severity == CCodeAnalyzer.Severity.ERROR ? 0xFFFF7777
                    : diagnostic.severity == CCodeAnalyzer.Severity.WARNING ? 0xFFFFC45C : 0xFF7ED7C5;
            editable.setSpan(new DiagnosticSpan(tint), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    void attachLineNumbers(TextView lineNumbers) {
        lineNumberView = lineNumbers;
        updateLineNumbers(getText());
        setOnScrollChangeListener((view, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (lineNumberView != null) lineNumberView.scrollTo(0, scrollY);
        });
    }

    void insertAtCursor(String text) {
        if (text == null || text.isEmpty()) return;
        int start = Math.max(0, getSelectionStart());
        int end = Math.max(start, getSelectionEnd());
        getText().replace(start, end, text);
        setSelection(Math.min(getText().length(), start + text.length()));
        requestFocus();
    }

    void completeSuggestion(CCompletionEngine.Suggestion suggestion) {
        if (suggestion == null) return;
        Editable editable = getText();
        int start = Math.max(0, Math.min(suggestion.replaceStart, editable.length()));
        int end = Math.max(start, Math.min(suggestion.replaceEnd, editable.length()));
        editable.replace(start, end, suggestion.insertion);
        setSelection(Math.max(0, Math.min(editable.length(), start + suggestion.cursorOffset)));
        requestFocus();
    }

    private void applyTypingAssist(Editable editable) {
        if (changedBefore != 0 || changedCount != 1 || changedStart < 0 || changedStart >= editable.length()) return;
        char inserted = editable.charAt(changedStart);
        if (inserted == '\n') {
            int lineStart = changedStart - 1;
            while (lineStart >= 0 && editable.charAt(lineStart) != '\n') lineStart--;
            lineStart++;
            int indentEnd = lineStart;
            while (indentEnd < changedStart && (editable.charAt(indentEnd) == ' ' || editable.charAt(indentEnd) == '\t')) indentEnd++;
            StringBuilder indent = new StringBuilder(editable.subSequence(lineStart, indentEnd));
            for (int i = lineStart; i < changedStart; i++) {
                if (editable.charAt(i) == '{') indent.append("    ");
            }
            int lineContent = changedStart + 1;
            boolean splitBeforeClose = lineContent < editable.length() && editable.charAt(lineContent) == '}' && indent.length() >= 4;
            if (indent.length() > 0) {
                internalEdit = true;
                int insertionPoint = changedStart + 1;
                if (splitBeforeClose) {
                    String innerIndent = indent.toString();
                    String outerIndent = innerIndent.substring(0, innerIndent.length() - 4);
                    editable.insert(insertionPoint, innerIndent + "\n" + outerIndent);
                    supplementalNewlines++;
                    setSelection(insertionPoint + innerIndent.length());
                } else {
                    editable.insert(insertionPoint, indent);
                    setSelection(insertionPoint + indent.length());
                }
                internalEdit = false;
            }
        } else {
            char closer = inserted == '<' && isIncludeDirectiveBefore(editable, changedStart)
                    ? '>' : closingFor(inserted);
            if (inserted == ')' || inserted == ']' || inserted == '}') {
                if (changedStart + 1 < editable.length() && editable.charAt(changedStart + 1) == inserted) {
                    internalEdit = true;
                    editable.delete(changedStart, changedStart + 1);
                    setSelection(changedStart + 1);
                    internalEdit = false;
                    return;
                }
            }
            if (closer != 0 && (changedStart + 1 >= editable.length() || editable.charAt(changedStart + 1) != closer)) {
                internalEdit = true;
                editable.insert(changedStart + 1, Character.toString(closer));
                setSelection(changedStart + 1);
                internalEdit = false;
            }
        }
    }

    private void applyColors(Editable text) {
        for (CodeColorSpan span : text.getSpans(0, text.length(), CodeColorSpan.class)) text.removeSpan(span);
        int length = text.length();
        int i = 0;
        boolean lineStart = true;
        while (i < length) {
            char c = text.charAt(i);
            if (c == '\n') { lineStart = true; i++; continue; }
            if (lineStart && Character.isWhitespace(c)) { i++; continue; }
            if (lineStart && c == '#') {
                int end = i;
                while (end < length && text.charAt(end) != '\n') end++;
                color(text, i, end, COLOR_PREPROCESSOR);
                i = end;
                lineStart = false;
                continue;
            }
            lineStart = false;
            if (c == '/' && i + 1 < length && text.charAt(i + 1) == '/') {
                int end = i + 2;
                while (end < length && text.charAt(end) != '\n') end++;
                color(text, i, end, COLOR_COMMENT);
                i = end;
            } else if (c == '/' && i + 1 < length && text.charAt(i + 1) == '*') {
                int end = i + 2;
                while (end + 1 < length && !(text.charAt(end) == '*' && text.charAt(end + 1) == '/')) end++;
                end = Math.min(length, end + 2);
                color(text, i, end, COLOR_COMMENT);
                i = end;
            } else if (c == '"' || c == '\'') {
                char quote = c;
                int end = i + 1;
                while (end < length) {
                    if (text.charAt(end) == '\\') { end = Math.min(length, end + 2); continue; }
                    if (text.charAt(end++) == quote) break;
                }
                color(text, i, end, COLOR_STRING);
                i = end;
            } else if (Character.isDigit(c)) {
                int end = i + 1;
                while (end < length && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '.' || text.charAt(end) == '_')) end++;
                color(text, i, end, COLOR_NUMBER);
                i = end;
            } else if (isIdentifierStart(c)) {
                int end = i + 1;
                while (end < length && isIdentifierPart(text.charAt(end))) end++;
                String word = text.subSequence(i, end).toString();
                if (KEYWORDS.contains(word)) color(text, i, end, COLOR_KEYWORD);
                else if (TYPES.contains(word)) color(text, i, end, COLOR_TYPE);
                else if (isFunctionCall(text, end)) color(text, i, end, COLOR_FUNCTION);
                i = end;
            } else i++;
        }
        highlightCurrentLine(text);
    }

    private void highlightCurrentLine(Editable text) {
        for (CurrentLineSpan span : text.getSpans(0, text.length(), CurrentLineSpan.class)) text.removeSpan(span);
        if (text.length() == 0) return;
        int cursor = Math.max(0, Math.min(getSelectionStart(), text.length()));
        int start = cursor;
        while (start > 0 && text.charAt(start - 1) != '\n') start--;
        int end = cursor;
        while (end < text.length() && text.charAt(end) != '\n') end++;
        if (end < text.length()) end++;
        if (end > start) text.setSpan(new CurrentLineSpan(0xFF211A34), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void updateLineNumbers(CharSequence text) {
        if (lineNumberView == null) return;
        int addedNewlines = 0;
        int end = Math.min(text.length(), Math.max(changedStart, changedStart + changedCount));
        for (int i = Math.max(0, changedStart); i < end; i++) if (text.charAt(i) == '\n') addedNewlines++;
        lineCount = Math.max(1, lineCount - removedNewlines + addedNewlines + supplementalNewlines);
        supplementalNewlines = 0;
        if (renderedLineCount == lineCount) return;
        StringBuilder result = new StringBuilder(lineCount * 4);
        for (int line = 1; line <= lineCount; line++) {
            if (line > 1) result.append('\n');
            result.append(line);
        }
        lineNumberView.setText(result);
        renderedLineCount = lineCount;
        lineNumberView.scrollTo(0, getScrollY());
    }

    private void updateSuggestions() {
        int cursor = Math.max(0, getSelectionStart());
        LinkedHashSet<String> symbols = new LinkedHashSet<>(completionSymbols);
        symbols.addAll(projectCompletionSymbols);
        symbols.addAll(projectAssetCompletionSymbols);
        java.util.LinkedHashMap<String, String> signatures = new java.util.LinkedHashMap<>(functionSignatures);
        signatures.putAll(projectAssetFunctionSignatures);
        signatures.putAll(projectFunctionSignatures);
        Map<String, Map<String, String>> structures = new LinkedHashMap<>(sdkStructureMembers);
        structures.putAll(projectStructureMembers);
        Map<String, String> variables = new LinkedHashMap<>(sdkVariableTypes);
        variables.putAll(projectVariableTypes);
        currentSuggestions = CCompletionEngine.suggest(getText(), cursor, symbols, signatures, includeHeaders,
                structures, variables);
        if (suggestionsListener != null) suggestionsListener.onSuggestions(currentSuggestions);
    }

    private static boolean isIncludeDirectiveBefore(CharSequence text, int cursor) {
        int lineStart = cursor;
        while (lineStart > 0 && text.charAt(lineStart - 1) != '\n') lineStart--;
        String prefix = text.subSequence(lineStart, cursor).toString().trim();
        return prefix.matches("#include\\s*");
    }

    @Override protected void onSelectionChanged(int selStart, int selEnd) {
        super.onSelectionChanged(selStart, selEnd);
        if (getText() != null) {
            highlightCurrentLine(getText());
            if (suggestionsListener != null) updateSuggestions();
        }
    }

    @Override protected void onDetachedFromWindow() {
        highlightHandler.removeCallbacks(highlightTask);
        super.onDetachedFromWindow();
    }

    private static boolean isFunctionCall(CharSequence text, int from) {
        while (from < text.length() && Character.isWhitespace(text.charAt(from))) from++;
        return from < text.length() && text.charAt(from) == '(';
    }

    private static void color(Editable text, int start, int end, int color) {
        if (end > start) text.setSpan(new CodeColorSpan(color), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static char closingFor(char open) {
        switch (open) {
            case '(': return ')';
            case '[': return ']';
            case '{': return '}';
            case '"': return '"';
            case '\'': return '\'';
            default: return 0;
        }
    }

    private static boolean isIdentifier(String value) {
        if (value == null || value.isEmpty() || !isIdentifierStart(value.charAt(0))) return false;
        for (int i = 1; i < value.length(); i++) if (!isIdentifierPart(value.charAt(i))) return false;
        return true;
    }

    private static boolean isIdentifierStart(char c) { return c == '_' || Character.isLetter(c); }
    private static boolean isIdentifierPart(char c) { return c == '_' || Character.isLetterOrDigit(c); }

    private static final class CodeColorSpan extends ForegroundColorSpan {
        CodeColorSpan(int color) { super(color); }
    }

    private static final class CurrentLineSpan extends BackgroundColorSpan {
        CurrentLineSpan(int color) { super(color); }
    }

    private static final class DiagnosticSpan extends CharacterStyle {
        private final int color;
        DiagnosticSpan(int color) { this.color = color; }
        @Override public void updateDrawState(android.text.TextPaint paint) {
            paint.setColor(color);
            paint.setUnderlineText(true);
        }
    }
}
