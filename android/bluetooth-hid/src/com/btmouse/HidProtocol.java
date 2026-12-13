package com.btmouse;

/** 纯 Java HID 协议层：报告描述符、报告编码和美式键盘键码映射。 */
final class HidProtocol {
    static final int MOUSE_ID = 1;
    static final int KEYBOARD_ID = 2;
    static final int PAN_ID = 3;
    static final int CONSUMER_ID = 4;
    static final int VOLUME_UP_BIT = 1;
    static final int VOLUME_DOWN_BIT = 2;

    private HidProtocol() {}

    static byte[] descriptor() {
        return new byte[] {
            // 鼠标：Report ID 1，3 键 + X/Y/Wheel 三个有符号相对字节。
            (byte)0x05, (byte)0x01, (byte)0x09, (byte)0x02, (byte)0xA1, (byte)0x01,
            (byte)0x85, (byte)0x01, (byte)0x09, (byte)0x01, (byte)0xA1, (byte)0x00,
            (byte)0x05, (byte)0x09, (byte)0x19, (byte)0x01, (byte)0x29, (byte)0x03,
            (byte)0x15, (byte)0x00, (byte)0x25, (byte)0x01, (byte)0x95, (byte)0x03,
            (byte)0x75, (byte)0x01, (byte)0x81, (byte)0x02, (byte)0x95, (byte)0x01,
            (byte)0x75, (byte)0x05, (byte)0x81, (byte)0x03, (byte)0x05, (byte)0x01,
            (byte)0x09, (byte)0x30, (byte)0x09, (byte)0x31, (byte)0x09, (byte)0x38,
            (byte)0x15, (byte)0x81, (byte)0x25, (byte)0x7F, (byte)0x75, (byte)0x08,
            (byte)0x95, (byte)0x03, (byte)0x81, (byte)0x06, (byte)0xC0, (byte)0xC0,
            // 键盘：Report ID 2，8 个修饰位 + 保留字节 + 6 键 rollover。
            (byte)0x05, (byte)0x01, (byte)0x09, (byte)0x06, (byte)0xA1, (byte)0x01,
            (byte)0x85, (byte)0x02, (byte)0x05, (byte)0x07, (byte)0x19, (byte)0xE0,
            (byte)0x29, (byte)0xE7, (byte)0x15, (byte)0x00, (byte)0x25, (byte)0x01,
            (byte)0x75, (byte)0x01, (byte)0x95, (byte)0x08, (byte)0x81, (byte)0x02,
            (byte)0x95, (byte)0x01, (byte)0x75, (byte)0x08, (byte)0x81, (byte)0x01,
            // 标准键盘 LED 输出报告：5 个 LED 位 + 3 位填充，总长 1 字节。
            (byte)0x95, (byte)0x05, (byte)0x75, (byte)0x01, (byte)0x05, (byte)0x08,
            (byte)0x19, (byte)0x01, (byte)0x29, (byte)0x05, (byte)0x91, (byte)0x02,
            (byte)0x95, (byte)0x01, (byte)0x75, (byte)0x03, (byte)0x91, (byte)0x01,
            (byte)0x05, (byte)0x07,
            (byte)0x95, (byte)0x06, (byte)0x75, (byte)0x08, (byte)0x15, (byte)0x00,
            (byte)0x25, (byte)0x65, (byte)0x19, (byte)0x00, (byte)0x29, (byte)0x65,
            (byte)0x81, (byte)0x00, (byte)0xC0,
            // Consumer AC Pan：Report ID 3，Windows 支持的水平滚动。
            (byte)0x05, (byte)0x0C, (byte)0x09, (byte)0x01, (byte)0xA1, (byte)0x01,
            (byte)0x85, (byte)0x03, (byte)0x16, (byte)0x01, (byte)0x80,
            (byte)0x26, (byte)0xFF, (byte)0x7F, (byte)0x75, (byte)0x10,
            (byte)0x95, (byte)0x01, (byte)0x0A, (byte)0x38, (byte)0x02,
            (byte)0x81, (byte)0x06, (byte)0xC0,
            // Consumer Control：Report ID 4，bit0/bit1 分别为系统音量加、音量减。
            (byte)0x05, (byte)0x0C, (byte)0x09, (byte)0x01, (byte)0xA1, (byte)0x01,
            (byte)0x85, (byte)0x04, (byte)0x15, (byte)0x00, (byte)0x25, (byte)0x01,
            (byte)0x75, (byte)0x01, (byte)0x95, (byte)0x02,
            (byte)0x09, (byte)0xE9, (byte)0x09, (byte)0xEA, (byte)0x81, (byte)0x02,
            (byte)0x95, (byte)0x01, (byte)0x75, (byte)0x06, (byte)0x81, (byte)0x03, (byte)0xC0
        };
    }

    static int clamp127(int value) {
        return Math.max(-127, Math.min(127, value));
    }

    static byte[] mouse(int buttons, int dx, int dy, int wheel) {
        return new byte[] {(byte)(buttons & 7), (byte)clamp127(dx),
                (byte)clamp127(dy), (byte)clamp127(wheel)};
    }

    static byte[] keyboard(int modifiers, int usage) {
        byte[] report = new byte[8];
        report[0] = (byte)(modifiers & 0x0F);
        report[2] = (byte)(usage & 0xFF);
        return report;
    }

    static byte[] pan(int amount) {
        int value = Math.max(-32767, Math.min(32767, amount));
        return new byte[] {(byte)(value & 0xFF), (byte)((value >> 8) & 0xFF)};
    }

    static byte[] consumer(int buttons) {
        return new byte[] {(byte)(buttons & 0x03)};
    }

    static int buttonBit(String which) {
        if ("left".equals(which)) return 1;
        if ("right".equals(which)) return 2;
        if ("middle".equals(which)) return 4;
        return 0;
    }

    static int modifier(String name) {
        if ("ctrl".equals(name)) return 0x01;
        if ("shift".equals(name)) return 0x02;
        if ("alt".equals(name)) return 0x04;
        if ("win".equals(name) || "cmd".equals(name) || "meta".equals(name)) return 0x08;
        return 0;
    }

    /** 返回 {usage, modifiers}；不支持时返回 null。 */
    static int[] namedKey(String raw) {
        if (raw == null) return null;
        String key = raw.trim().toLowerCase();
        if (key.length() == 1) {
            char c = key.charAt(0);
            if (c >= 'a' && c <= 'z') return new int[] {4 + c - 'a', 0};
            if (c >= '0' && c <= '9') return asciiKey(c);
        }
        if (key.matches("f([1-9]|1[0-2])")) {
            return new int[] {58 + Integer.parseInt(key.substring(1)) - 1, 0};
        }
        if ("enter".equals(key) || "return".equals(key)) return new int[] {40, 0};
        if ("esc".equals(key) || "escape".equals(key)) return new int[] {41, 0};
        if ("backspace".equals(key)) return new int[] {42, 0};
        if ("tab".equals(key)) return new int[] {43, 0};
        if ("space".equals(key)) return new int[] {44, 0};
        if ("minus".equals(key)) return new int[] {45, 0};
        if ("home".equals(key)) return new int[] {74, 0};
        if ("pgup".equals(key) || "pageup".equals(key)) return new int[] {75, 0};
        if ("del".equals(key) || "delete".equals(key)) return new int[] {76, 0};
        if ("end".equals(key)) return new int[] {77, 0};
        if ("pgdn".equals(key) || "pagedown".equals(key)) return new int[] {78, 0};
        if ("right".equals(key)) return new int[] {79, 0};
        if ("left".equals(key)) return new int[] {80, 0};
        if ("down".equals(key)) return new int[] {81, 0};
        if ("up".equals(key)) return new int[] {82, 0};
        return null;
    }

    /** 解析 ctrl+c / ctrl+shift+s / win+d 等组合，返回 {usage, modifiers}。 */
    static int[] combo(String raw) {
        if (raw == null) return null;
        String[] parts = raw.toLowerCase().split("\\+");
        if (parts.length == 0) return null;
        int modifiers = 0;
        for (int i = 0; i < parts.length - 1; i++) {
            int mod = modifier(parts[i].trim());
            if (mod == 0) return null;
            modifiers |= mod;
        }
        int[] mapped = namedKey(parts[parts.length - 1]);
        if (mapped == null) return null;
        return new int[] {mapped[0], modifiers | mapped[1]};
    }

    /** ASCII 字符按美式物理键盘布局转换；不支持中文或其他 Unicode 字符。 */
    static int[] asciiKey(char c) {
        if (c >= 'a' && c <= 'z') return new int[] {4 + c - 'a', 0};
        if (c >= 'A' && c <= 'Z') return new int[] {4 + c - 'A', 2};
        if (c >= '1' && c <= '9') return new int[] {30 + c - '1', 0};
        if (c == '0') return new int[] {39, 0};
        switch (c) {
            case '\n': case '\r': return new int[] {40, 0};
            case '\t': return new int[] {43, 0};
            case ' ': return new int[] {44, 0};
            case '-': return new int[] {45, 0};
            case '=': return new int[] {46, 0};
            case '[': return new int[] {47, 0};
            case ']': return new int[] {48, 0};
            case '\\': return new int[] {49, 0};
            case ';': return new int[] {51, 0};
            case '\'': return new int[] {52, 0};
            case '`': return new int[] {53, 0};
            case ',': return new int[] {54, 0};
            case '.': return new int[] {55, 0};
            case '/': return new int[] {56, 0};
            case '_': return new int[] {45, 2};
            case '+': return new int[] {46, 2};
            case '{': return new int[] {47, 2};
            case '}': return new int[] {48, 2};
            case '|': return new int[] {49, 2};
            case ':': return new int[] {51, 2};
            case '"': return new int[] {52, 2};
            case '~': return new int[] {53, 2};
            case '<': return new int[] {54, 2};
            case '>': return new int[] {55, 2};
            case '?': return new int[] {56, 2};
            case ')': return new int[] {39, 2};
            case '!': return new int[] {30, 2};
            case '@': return new int[] {31, 2};
            case '#': return new int[] {32, 2};
            case '$': return new int[] {33, 2};
            case '%': return new int[] {34, 2};
            case '^': return new int[] {35, 2};
            case '&': return new int[] {36, 2};
            case '*': return new int[] {37, 2};
            case '(': return new int[] {38, 2};
            default: return null;
        }
    }
}
