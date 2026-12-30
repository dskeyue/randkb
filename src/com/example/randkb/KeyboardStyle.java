package com.example.randkb;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;

/**
 * 一次外观刷新使用的样式值。随机数字键盘和英文键盘共用同一份样式，
 * 避免两个视图各自读取设置后出现颜色或尺寸不一致。
 */
final class KeyboardStyle {
    int background;
    int keyBackground;
    int keyPressed;
    int keyText;
    int hintText;
    int keyModifier;
    int keyModifierPressed;
    int accent;
    int accentPressed;
    int danger;
    int dangerPressed;

    int keyHeightPx;
    int digitTextPx;
    int letterTextPx;
    int actionTextPx;
    int iconTextPx;
    int enterTextPx;
    int hintTextPx;
    int labelTextPx;
    int cornerPx;
    int spacingPx;
    int outerPaddingPx;

    boolean soundEnabled;
    boolean vibrateDigit;
    boolean vibrateEnglish;
    boolean vibrateBackspace;
    boolean vibrateDone;

    static Drawable roundedBackground(int normalColor, int pressedColor, int radiusPx) {
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(normalColor);
        normal.setCornerRadius(radiusPx);

        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(pressedColor);
        pressed.setCornerRadius(radiusPx);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, normal);
        return states;
    }
}
