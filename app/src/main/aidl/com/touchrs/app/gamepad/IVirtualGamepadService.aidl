package com.touchrs.app.gamepad;

interface IVirtualGamepadService {
    /**
     * Creates the virtual uinput gamepad.
     * @param axisMode 0 = Xbox One S (ABS_Z / ABS_RZ), 1 = Generic (ABS_RX / ABS_RY)
     * @return 0 on success, negative -errno on failure.
     */
    int create(int axisMode) = 1;

    /**
     * Updates only the right stick axes (-32768 .. 32767).
     */
    void setRightStick(int rightX, int rightY) = 2;

    /**
     * Destroys the virtual gamepad and releases /dev/uinput.
     */
    void release() = 3;

    /**
     * Returns true if the virtual gamepad device is currently created.
     */
    boolean isCreated() = 4;

    /**
     * Enables or disables bridging of a connected physical gamepad into the virtual gamepad.
     */
    void setPhysicalBridge(boolean enabled, boolean grab) = 5;

    /**
     * Returns the currently bridged physical gamepad name (empty string if none).
     */
    String getBridgedDeviceName() = 6;

    /**
     * Shizuku UserService exit transaction code (16777114 in AIDL -> 16777115 on wire).
     */
    void exitService() = 16777114;
}
