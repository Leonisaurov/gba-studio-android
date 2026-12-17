package studio.gba.qa;

import java.util.Locale;

/** Exact QA-only captions for visible Material Buttons and alert buttons. */
final class PortalButtonCaption {
    private PortalButtonCaption(){}

    static boolean matches(String className,String actual,String requested,Locale locale){
        return "android.widget.Button".equals(className)&&
            (requested.equals(actual)||requested.toUpperCase(locale).equals(actual));
    }
}
