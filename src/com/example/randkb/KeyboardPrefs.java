package com.example.randkb;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 集中定义键盘设置项的 key、默认值和取值范围。
 * 保存主题、反馈偏好和上次使用的输入模式；按键尺寸/间距/圆角/背景色由屏幕与主题自动决定，不落盘。
 * 不保存任何输入内容。
 */
final class KeyboardPrefs {

    static final String FILE = "randkb_prefs";

    static final String KEY_THEME = "theme";
    static final String KEY_VIB_DIGIT = "vibrate_digit";
    static final String KEY_VIB_ENGLISH = "vibrate_english";
    static final String KEY_VIB_BACKSPACE = "vibrate_backspace";
    static final String KEY_VIB_DONE = "vibrate_done";
    static final String KEY_SOUND = "key_sound";
    static final String KEY_LAST_MODE = "last_mode";
    static final String KEY_LAST_TEXT_MODE = "last_text_mode";

    static final int THEME_LIGHT = 0;
    static final int THEME_DARK = 1;
    static final int THEME_SYSTEM = 2;

    static final int DEFAULT_THEME = THEME_SYSTEM;
    static final boolean DEFAULT_VIB_DIGIT = true;
    static final boolean DEFAULT_VIB_ENGLISH = true;
    static final boolean DEFAULT_VIB_BACKSPACE = true;
    static final boolean DEFAULT_VIB_DONE = true;
    static final boolean DEFAULT_SOUND = true;
    static final int DEFAULT_MODE = 0; // KeyboardMode.RANDOM.code()
    static final int DEFAULT_TEXT_MODE = 1; // KeyboardMode.ENGLISH.code()

    private KeyboardPrefs() {
    }

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static int clamp(int value, int min, int max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    static void reset(SharedPreferences prefs) {
        prefs.edit()
                .putInt(KEY_THEME, DEFAULT_THEME)
                .putBoolean(KEY_VIB_DIGIT, DEFAULT_VIB_DIGIT)
                .putBoolean(KEY_VIB_ENGLISH, DEFAULT_VIB_ENGLISH)
                .putBoolean(KEY_VIB_BACKSPACE, DEFAULT_VIB_BACKSPACE)
                .putBoolean(KEY_VIB_DONE, DEFAULT_VIB_DONE)
                .putBoolean(KEY_SOUND, DEFAULT_SOUND)
                .remove(KEY_LAST_MODE)
                .remove(KEY_LAST_TEXT_MODE)
                .commit();
    }
}
