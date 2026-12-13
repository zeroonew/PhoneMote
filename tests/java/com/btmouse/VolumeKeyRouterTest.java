package com.btmouse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class VolumeKeyRouterTest {
    private static int passed;

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        passed++;
        System.out.println("PASS " + passed + ": " + name);
    }

    private static final class FakeTarget implements VolumeKeyRouter.Target {
        boolean connected;
        boolean sendResult = true;
        final List<Integer> steps = new ArrayList<>();

        @Override
        public boolean isConnected() { return connected; }

        @Override
        public boolean sendVolumeStep(int direction) {
            steps.add(direction);
            return sendResult;
        }
    }

    public static void main(String[] args) {
        check(VolumeKeyRouter.isVolumeKey(24) && VolumeKeyRouter.isVolumeKey(25)
                        && !VolumeKeyRouter.isVolumeKey(4),
                "只识别 Android 音量加/减实体键");

        FakeTarget target = new FakeTarget();
        VolumeKeyRouter router = new VolumeKeyRouter(target);
        check(!router.onKeyDown(VolumeKeyRouter.VOLUME_UP_KEY)
                        && !router.onKeyDown(VolumeKeyRouter.VOLUME_DOWN_KEY)
                        && target.steps.isEmpty(),
                "默认关闭时不接管音量键");

        router.setEnabled(true);
        target.connected = false;
        check(!router.onKeyDown(VolumeKeyRouter.VOLUME_UP_KEY) && target.steps.isEmpty(),
                "开关开启但蓝牙未连接时仍交还手机系统");

        target.connected = true;
        check(router.onKeyDown(VolumeKeyRouter.VOLUME_UP_KEY)
                        && router.onKeyDown(VolumeKeyRouter.VOLUME_DOWN_KEY)
                        && target.steps.equals(Arrays.asList(1, -1)),
                "已连接时音量加/减分别发送 +1/-1 步进");

        check(router.onKeyDown(VolumeKeyRouter.VOLUME_UP_KEY)
                        && router.onKeyDown(VolumeKeyRouter.VOLUME_UP_KEY)
                        && target.steps.equals(Arrays.asList(1, -1, 1, 1)),
                "Android 长按重复回调每次都形成电脑音量步进");

        check(router.onKeyUp(VolumeKeyRouter.VOLUME_UP_KEY)
                        && !router.onKeyUp(VolumeKeyRouter.VOLUME_UP_KEY)
                        && router.onKeyUp(VolumeKeyRouter.VOLUME_DOWN_KEY)
                        && !router.onKeyUp(4),
                "只消费已接管的抬起且每次只消费一次");

        router.onKeyDown(VolumeKeyRouter.VOLUME_UP_KEY);
        target.connected = false;
        check(router.onKeyUp(VolumeKeyRouter.VOLUME_UP_KEY),
                "按下后即使断连也不把对应抬起泄漏给手机系统");

        target.connected = true;
        target.sendResult = false;
        int beforeFailure = target.steps.size();
        check(router.onKeyDown(VolumeKeyRouter.VOLUME_DOWN_KEY)
                        && target.steps.size() == beforeFailure + 1,
                "HID 提交失败时仍消费事件，避免突然改变手机自身音量");
        router.onKeyUp(VolumeKeyRouter.VOLUME_DOWN_KEY);

        router.onKeyDown(VolumeKeyRouter.VOLUME_UP_KEY);
        router.setEnabled(false);
        check(!router.isEnabled() && !router.onKeyUp(VolumeKeyRouter.VOLUME_UP_KEY),
                "关闭开关会清理待处理按键并恢复手机音量行为");

        router.setEnabled(true);
        router.onKeyDown(VolumeKeyRouter.VOLUME_DOWN_KEY);
        router.reset();
        check(!router.onKeyUp(VolumeKeyRouter.VOLUME_DOWN_KEY),
                "Activity 离开前台时 reset 清理按键状态");

        System.out.println("ALL VOLUME KEY ROUTER TESTS PASSED: " + passed + " groups");
    }
}
