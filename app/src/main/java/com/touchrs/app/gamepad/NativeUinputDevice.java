package com.touchrs.app.gamepad;

/**
 * JNI bridge to libtouchrs_uinput.so.
 * Must only be invoked inside the Shizuku UserService process (shell/root uid).
 */
public final class NativeUinputDevice {

    private static final boolean LOADED;
    private static final String LOAD_ERROR;

    static {
        boolean loaded;
        String error = null;
        try {
            System.loadLibrary("touchrs_uinput");
            loaded = true;
        } catch (Throwable t) {
            loaded = false;
            error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        LOADED = loaded;
        LOAD_ERROR = error;
    }

    private NativeUinputDevice() {
    }

    public static boolean isLoaded() {
        return LOADED;
    }

    public static String getLoadError() {
        return LOAD_ERROR;
    }

    public static native int nativeCreate(int axisMode);

    public static native void nativeSetRightStick(int fd, int rightX, int rightY);

    public static native void nativeSetPhysicalBridge(int fd, int enabled, int grab);

    public static native String nativeGetBridgedDeviceName(int fd);

    public static native void nativeDestroy(int fd);
}
