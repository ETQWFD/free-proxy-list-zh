package com.etc.freeproxylist.core;

/**
 * Clash（mihomo 1.19.35）内核 JNI 封装。
 * 原生库 libclash.so 由 Go 以 c-shared 方式编译，libclashjni.so 负责 JNI 桥接。
 */
public final class ClashCore {

    private static volatile boolean loaded;

    private ClashCore() {
    }

    public static synchronized boolean load() {
        if (loaded) return true;
        try {
            System.loadLibrary("clash");
            System.loadLibrary("clashjni");
            loaded = true;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static native int nativeInit(String home, String versionName, String configYaml);

    public static native int nativeStartTun(int fd, String stack, String gateway, String portal,
                                            String dns, String device);

    public static native int nativeStopTun();

    public static native int nativeStop();

    public static native String nativeLastError();

    public static native String nativeVersion();
}