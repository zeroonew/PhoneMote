package com.btmouse;

/**
 * 纯 Java 音量键接管状态机。Activity 只在前台收到这些回调；Target 负责真实连接判断和 HID 发送。
 * 已接管的按下即使在抬起前断连，也仍消费对应抬起，避免把半个按键事件泄漏给手机系统。
 */
final class VolumeKeyRouter {
    interface Target {
        boolean isConnected();
        boolean sendVolumeStep(int direction);
    }

    // Android KeyEvent.KEYCODE_VOLUME_UP / DOWN 的固定系统键值，保持本类可在普通 JVM 中测试。
    static final int VOLUME_UP_KEY = 24;
    static final int VOLUME_DOWN_KEY = 25;

    private final Target target;
    private boolean enabled;
    private boolean capturedUp;
    private boolean capturedDown;

    VolumeKeyRouter(Target target) {
        this.target = target;
    }

    void setEnabled(boolean value) {
        enabled = value;
        if (!enabled) reset();
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean onKeyDown(int keyCode) {
        if (!isVolumeKey(keyCode) || !enabled || target == null) return false;
        try {
            if (!target.isConnected()) return false;
        } catch (RuntimeException e) {
            return false;
        }
        if (keyCode == VOLUME_UP_KEY) capturedUp = true;
        else capturedDown = true;
        // 即使 HID 提交失败也消费本次事件，避免用户想控制电脑时手机突然改变自身音量。
        try { target.sendVolumeStep(keyCode == VOLUME_UP_KEY ? 1 : -1); }
        catch (RuntimeException ignored) {}
        return true;
    }

    boolean onKeyUp(int keyCode) {
        if (keyCode == VOLUME_UP_KEY) {
            boolean captured = capturedUp;
            capturedUp = false;
            return captured;
        }
        if (keyCode == VOLUME_DOWN_KEY) {
            boolean captured = capturedDown;
            capturedDown = false;
            return captured;
        }
        return false;
    }

    void reset() {
        capturedUp = false;
        capturedDown = false;
    }

    static boolean isVolumeKey(int keyCode) {
        return keyCode == VOLUME_UP_KEY || keyCode == VOLUME_DOWN_KEY;
    }
}
