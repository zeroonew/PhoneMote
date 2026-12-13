package com.btmouse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class HidProtocolTest {
    private static int passed;

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        passed++;
        System.out.println("PASS " + passed + ": " + name);
    }

    private static void array(int[] actual, int... expected) {
        if (!Arrays.equals(actual, expected)) {
            throw new AssertionError(Arrays.toString(actual) + " != " + Arrays.toString(expected));
        }
    }

    public static void main(String[] args) {
        byte[] descriptor = HidProtocol.descriptor();
        List<Integer> ids = new ArrayList<>();
        List<Integer> consumerUsages = new ArrayList<>();
        int offset = 0, collections = 0, currentId = 0, keyboardOutputItems = 0, keyboardOutputBits = 0;
        int consumerInputItems = 0, consumerInputBits = 0;
        int reportSize = 0, reportCount = 0;
        while (offset < descriptor.length) {
            int prefix = descriptor[offset++] & 0xFF;
            if (prefix == 0xFE) throw new AssertionError("Unexpected long item");
            int sizeCode = prefix & 3;
            int size = sizeCode == 3 ? 4 : sizeCode;
            if (offset + size > descriptor.length) throw new AssertionError("Truncated descriptor");
            int type = (prefix >> 2) & 3, tag = (prefix >> 4) & 15;
            int itemValue = 0;
            for (int i = 0; i < size; i++) itemValue |= (descriptor[offset + i] & 0xFF) << (8 * i);
            if (prefix == 0x75) reportSize = itemValue;
            else if (prefix == 0x95) reportCount = itemValue;
            if (prefix == 0x85) {
                currentId = descriptor[offset] & 0xFF;
                ids.add(currentId);
            }
            if (type == 0 && tag == 9 && currentId == 2) {
                keyboardOutputItems++;
                keyboardOutputBits += reportSize * reportCount;
            }
            if (prefix == 0x09 && currentId == 4) consumerUsages.add(itemValue);
            if (type == 0 && tag == 8 && currentId == 4) {
                consumerInputItems++;
                consumerInputBits += reportSize * reportCount;
            }
            if (type == 0 && tag == 10) collections++;
            if (type == 0 && tag == 12) collections--;
            if (collections < 0) throw new AssertionError("Unbalanced descriptor");
            offset += size;
        }
        check(offset == descriptor.length && collections == 0, "HID 描述符完整且 Collection 闭合");
        check(ids.equals(Arrays.asList(1, 2, 3, 4)), "鼠标/键盘/横滚/音量 Report ID 为 1/2/3/4");
        check(keyboardOutputItems == 2 && keyboardOutputBits == 8,
                "键盘包含 5 位 LED 与 3 位填充，输出总长 1 字节且输入仍为 8 字节");
        check(consumerInputItems == 2 && consumerInputBits == 8
                        && consumerUsages.equals(Arrays.asList(0xE9, 0xEA)),
                "音量描述符包含 Volume Up/Down 两位输入和 6 位填充，总长 1 字节");

        byte[] mouse = HidProtocol.mouse(3, -200, 200, -1);
        check(mouse.length == 4 && mouse[0] == 3 && mouse[1] == (byte)0x81
                && mouse[2] == 0x7F && mouse[3] == (byte)0xFF, "鼠标按钮、负方向及 ±127 限幅编码");
        check(HidProtocol.clamp127(-999) == -127 && HidProtocol.clamp127(999) == 127
                && HidProtocol.clamp127(0) == 0, "位移上下界不溢出");
        check(HidProtocol.buttonBit("left") == 1 && HidProtocol.buttonBit("right") == 2
                && HidProtocol.buttonBit("middle") == 4 && HidProtocol.buttonBit("bad") == 0,
                "左/右/中键位映射");

        byte[] keyboard = HidProtocol.keyboard(3, 6);
        check(keyboard.length == 8 && keyboard[0] == 3 && keyboard[1] == 0
                && keyboard[2] == 6 && keyboard[7] == 0, "8 字节键盘报告及修饰键位置");
        array(HidProtocol.namedKey("a"), 4, 0);
        array(HidProtocol.namedKey("z"), 29, 0);
        array(HidProtocol.namedKey("f1"), 58, 0);
        array(HidProtocol.namedKey("f12"), 69, 0);
        check(true, "字母 a/z 与 F1/F12 键码");
        array(HidProtocol.namedKey("enter"), 40, 0);
        array(HidProtocol.namedKey("backspace"), 42, 0);
        array(HidProtocol.namedKey("left"), 80, 0);
        array(HidProtocol.namedKey("right"), 79, 0);
        check(HidProtocol.namedKey("f13") == null && HidProtocol.namedKey("中") == null,
                "特殊键、方向键及非法键安全处理");

        array(HidProtocol.combo("ctrl+c"), 6, 1);
        array(HidProtocol.combo("ctrl+shift+s"), 22, 3);
        array(HidProtocol.combo("alt+tab"), 43, 4);
        array(HidProtocol.combo("win+d"), 7, 8);
        check(HidProtocol.combo("ctrl+中") == null && HidProtocol.combo("bad+c") == null,
                "常用组合键及非法组合解析");

        for (char c = 32; c <= 126; c++) {
            if (HidProtocol.asciiKey(c) == null) throw new AssertionError("Missing ASCII: " + c);
        }
        check(true, "美式键盘全部 95 个可打印 ASCII 字符均有映射");
        array(HidProtocol.asciiKey('A'), 4, 2);
        array(HidProtocol.asciiKey('!'), 30, 2);
        array(HidProtocol.asciiKey('?'), 56, 2);
        array(HidProtocol.asciiKey('0'), 39, 0);
        check(HidProtocol.asciiKey('中') == null && HidProtocol.asciiKey('\u20AC') == null,
                "大小写、数字、Shift 符号及非 ASCII 拒绝");
        check(HidProtocol.asciiKey('\n') != null && HidProtocol.asciiKey('\t') != null,
                "换行和 Tab 文本键支持");

        byte[] pan = HidProtocol.pan(-2);
        check(pan.length == 2 && pan[0] == (byte)0xFE && pan[1] == (byte)0xFF,
                "AC Pan 有符号小端编码");
        byte[] panMax = HidProtocol.pan(99999);
        check(panMax[0] == (byte)0xFF && panMax[1] == 0x7F, "AC Pan 上限保护");

        check(HidProtocol.consumer(0)[0] == 0
                        && HidProtocol.consumer(HidProtocol.VOLUME_UP_BIT)[0] == 1
                        && HidProtocol.consumer(HidProtocol.VOLUME_DOWN_BIT)[0] == 2
                        && HidProtocol.consumer(255)[0] == 3,
                "系统音量加/减位映射、全释放报告及未知高位屏蔽");

        System.out.println("ALL HID PROTOCOL TESTS PASSED: " + passed + " groups");
    }
}
