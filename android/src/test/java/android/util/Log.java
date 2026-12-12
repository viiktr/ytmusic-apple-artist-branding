package android.util;

/** Minimal JVM stand-in so extension classes that log can be unit tested off-device. */
public final class Log {
    private Log() { }
    public static int i(String tag, String msg) { return 0; }
    public static int w(String tag, String msg) { return 0; }
    public static int w(String tag, String msg, Throwable t) { return 0; }
    public static int e(String tag, String msg) { return 0; }
    public static int e(String tag, String msg, Throwable t) { return 0; }
    public static int d(String tag, String msg) { return 0; }
}
