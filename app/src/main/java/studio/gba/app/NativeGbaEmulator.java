package studio.gba.app;

/** JNI owner for the bundled mGBA core. */
final class NativeGbaEmulator {
    static final int WIDTH = 240;
    static final int HEIGHT = 160;

    static final int A = 1 << 0;
    static final int B = 1 << 1;
    static final int SELECT = 1 << 2;
    static final int START = 1 << 3;
    static final int RIGHT = 1 << 4;
    static final int LEFT = 1 << 5;
    static final int UP = 1 << 6;
    static final int DOWN = 1 << 7;
    static final int R = 1 << 8;
    static final int L = 1 << 9;

    static { System.loadLibrary("gbaemulator"); }

    private long handle;

    boolean open(byte[] rom) {
        close();
        handle = nativeOpen(rom);
        return handle != 0;
    }

    void setKeys(int keys) { if (handle != 0) nativeSetKeys(handle, keys); }
    boolean step(int[] pixels) { return handle != 0 && nativeStep(handle, pixels); }
    boolean stepInstruction(int[] pixels) { return handle != 0 && nativeStepInstruction(handle, pixels); }
    int[] getDebugState() { return handle == 0 ? null : nativeGetDebugState(handle); }
    String getDisassembly() { return handle == 0 ? "" : nativeGetDisassembly(handle); }
    void setBreakpoints(int[] addresses) { if (handle != 0) nativeSetBreakpoints(handle, addresses); }
    int readMemory(int address, int width) { return handle == 0 ? 0 : nativeReadMemory(handle, address, width); }
    int pullAudio(short[] output) { return handle == 0 ? 0 : nativePullAudio(handle, output); }
    String pullDebugLog() { return handle == 0 ? null : nativeGetDebugLog(handle); }
    int getAudioRate() { return handle == 0 ? 32768 : nativeGetAudioRate(handle); }
    static byte[] compileGbaC(String[] sourceFiles, String runtimeSource, String includeDirectory,
            String runtimeLibrary, String projectDirectory, String generatedAssetsSource, String outputElf) {
        return nativeCompileGbaC(sourceFiles, runtimeSource, includeDirectory, runtimeLibrary, projectDirectory,
                generatedAssetsSource, outputElf);
    }

    void close() {
        if (handle != 0) {
            nativeClose(handle);
            handle = 0;
        }
    }

    private native long nativeOpen(byte[] rom);
    private native void nativeClose(long handle);
    private native void nativeSetKeys(long handle, int keys);
    private native boolean nativeStep(long handle, int[] outputArgb);
    private native boolean nativeStepInstruction(long handle, int[] outputArgb);
    private native int[] nativeGetDebugState(long handle);
    private native String nativeGetDisassembly(long handle);
    private native void nativeSetBreakpoints(long handle, int[] addresses);
    private native int nativeReadMemory(long handle, int address, int width);
    private native int nativePullAudio(long handle, short[] output);
    private native String nativeGetDebugLog(long handle);
    private native int nativeGetAudioRate(long handle);
    private static native byte[] nativeCompileGbaC(String[] sourceFiles, String runtimeSource,
            String includeDirectory, String runtimeLibrary, String projectDirectory,
            String generatedAssetsSource, String outputElf);
}
