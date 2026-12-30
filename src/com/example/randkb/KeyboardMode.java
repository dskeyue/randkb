package com.example.randkb;

/** 输入模式：随机数字 / 英文 / 中文拼音。 */
enum KeyboardMode {
    RANDOM(0),
    ENGLISH(1),
    PINYIN(2);

    /**
     * 持久化的稳定编号。不要用 ordinal()，避免以后调整枚举顺序时
     * 让旧版本保存的模式错位。
     */
    private final int code;

    KeyboardMode(int code) {
        this.code = code;
    }

    int code() {
        return code;
    }

    static KeyboardMode fromCode(int code) {
        for (KeyboardMode mode : values()) {
            if (mode.code == code) {
                return mode;
            }
        }
        return RANDOM;
    }
}
