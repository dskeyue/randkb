package com.example.randkb;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;

/** 键盘按键的统一创建和基础样式设置。 */
final class KeyButtonFactory {

    private KeyButtonFactory() {
    }

    static Button create(Context context) {
        Button button = new Button(context);
        configureBase(button);
        return button;
    }

    /** 创建按实际字形边界居中的符号键，用于 ↻ / ⌫ / ↵ / ⇧ 等非对称字形。 */
    static Button createGlyphButton(Context context) {
        HintKeyButton button = new HintKeyButton(context);
        configureBase(button);
        button.setOpticalCenter(true);
        return button;
    }

    /** 对已构造的 Button（含子类如 HintKeyButton）套用统一基础配置。 */
    static void createBase(Button button) {
        configureBase(button);
    }

    private static void configureBase(Button button) {
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setPadding(0, 0, 0, 0);
        button.setMinWidth(0);
        button.setMinHeight(0);
        button.setMinimumWidth(0);
        button.setMinimumHeight(0);
        button.setIncludeFontPadding(false);
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setTypeface(Typeface.DEFAULT);
        button.setSingleLine(true);
    }

    static void applyBase(Button button, KeyboardStyle style, int normalColor,
                          int pressedColor, int textColor, int textSizePx) {
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx);
        button.setTextColor(textColor);
        button.setBackground(KeyboardStyle.roundedBackground(normalColor, pressedColor,
                style.cornerPx));
        button.setSoundEffectsEnabled(style.soundEnabled);
        if (button instanceof HintKeyButton
                && ((HintKeyButton) button).isOpticalCenter()) {
            HintKeyButton glyph = (HintKeyButton) button;
            CharSequence label = glyph.getText();
            glyph.setOpticalText(label == null ? "" : label.toString(),
                    textColor, textSizePx);
        }
    }

    static void applyBase(HintKeyView view, KeyboardStyle style, int normalColor,
                          int pressedColor, int textColor, int textSizePx) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx);
        view.setTextColor(textColor);
        view.setBackground(KeyboardStyle.roundedBackground(normalColor, pressedColor,
                style.cornerPx));
        view.setSoundEffectsEnabled(style.soundEnabled);
        if (view.isOpticalCenter()) {
            CharSequence label = view.getText();
            view.setOpticalText(label == null ? "" : label.toString(),
                    textColor, textSizePx);
        }
    }

}
