package ir.farsivoice;

/** Thin JNI wrapper over tinyasr. All calls must come from one thread. */
final class Asr {
    static { System.loadLibrary("farsivoice"); }

    /** Returns 0 on failure. */
    static native long load(String asrPath, String vadPath, String parPath, int threads);
    static native long start(long models);
    /** Both return a JSON array of events as UTF-8. */
    static native byte[] push(long session, float[] pcm, int n);
    static native byte[] finish(long session);
    static native void freeSession(long session);
    static native void free(long models);
}
