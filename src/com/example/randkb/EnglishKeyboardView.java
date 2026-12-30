package com.example.randkb;

import android.content.Context;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * 英文输入模式：QWERTY 字母（带右上角数字/符号上标）、Shift/Caps、符号页、退格。
 * 底部功能行由服务统一管理（符 / 123 / , / 空格 / . / 英 / 回车），本类不再自带功能行。
 *
 * 布局统一：所有行使用 {@link KeyboardRowLayout}，每行严格 10 槽，
 * 从根本上消除 weight + margin 混搭造成的列漂移。
 * 上标使用 {@link HintKeyView} 的独立右上角 TextView 显示，主字母保持居中。
 * 所有输入都通过 KeyboardActions 交给服务，键盘视图本身不保存输入内容。
 */
final class EnglishKeyboardView {

    private static final int SLOTS_PER_ROW = 10;

    // 右上角上标：! 与 ? 只保留在底栏 , / . 上，避免与字母键重复。
    private static final String ROW1_HINTS = "1234567890";   // q..p
    private static final String ROW2_HINTS = "~@#$%&*()";    // a..l
    private static final String ROW3_HINTS = "'/-_:;\"";    // z..m

    private static final String[] SYMBOL_ROW_1 = {
            "1", "2", "3", "4", "5", "6", "7", "8", "9", "0"
    };
    // 英文符号页：与参考图一致，使用英文/半角标点。
    private static final String[] SYMBOL_ROW_2 = {
            "-", "/", ":", ";", "(", ")", "&", "\"", "@"
    };
    // 与字母页相同的三行结构：10 +（0.5+9+0.5）+（1.5 字母 + 7 + 1.5 退格）。
    private static final String[] SYMBOL_ROW_3 = {
            "~", ",", "!", "$", "'", "?", "+"
    };

    private static final class LetterKey {
        final HintKeyView button;
        final char lower;
        final String hint;
        String currentHint;

        LetterKey(HintKeyView button, char lower, String hint) {
            this.button = button;
            this.lower = lower;
            this.hint = hint;
            this.currentHint = hint;
        }
    }

    private final Context context;
    private final KeyboardActions actions;
    private final FrameLayout root;
    private final LinearLayout lettersPage;
    private final LinearLayout symbolsPage;
    private final List<LetterKey> letterKeys = new ArrayList<>();
    private final List<View> charButtons = new ArrayList<>();
    private final List<View> backspaceButtons = new ArrayList<>();
    private final List<View> allButtons = new ArrayList<>();
    private final List<KeyboardRowLayout> rows = new ArrayList<>();
    private final List<BackspaceGesture> backspaceGestures = new ArrayList<>();

    private View shiftButton;
    private android.widget.Button symbolLettersButton;
    private KeyboardStyle style;
    private boolean shiftOn;
    private boolean capsLock;
    private long lastShiftTapUptime;

    EnglishKeyboardView(Context context, KeyboardActions actions) {
        this.context = context;
        this.actions = actions;

        root = new FrameLayout(context);
        lettersPage = createPage();
        symbolsPage = createPage();
        root.addView(lettersPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(symbolsPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        buildLettersPage();
        buildSymbolsPage();
        setSymbolsShown(false);
    }

    View getView() {
        return root;
    }

    void applyAppearance(KeyboardStyle newStyle) {
        style = newStyle;
        lettersPage.setPadding(style.outerPaddingPx, style.outerPaddingPx,
                style.outerPaddingPx, 0);
        symbolsPage.setPadding(style.outerPaddingPx, style.outerPaddingPx,
                style.outerPaddingPx, 0);

        // 所有行注入完全相同的度量：10 槽 + 统一间距 + 统一行高。
        for (KeyboardRowLayout row : rows) {
            row.configure(SLOTS_PER_ROW, style.spacingPx, style.keyHeightPx);
        }

        for (View button : allButtons) {
            applyButtonBase(button);
        }
        for (LetterKey key : letterKeys) {
            HintKeyView button = key.button;
            KeyButtonFactory.applyBase(button, style, style.keyBackground,
                    style.keyPressed, style.keyText, style.letterTextPx);
        }
        for (View button : charButtons) {
            KeyButtonFactory.applyBase((android.widget.Button) button, style, style.keyBackground,
                    style.keyPressed, style.keyText, style.letterTextPx);
        }
        for (View button : backspaceButtons) {
            KeyButtonFactory.applyBase((android.widget.Button) button, style, style.keyModifier,
                    style.keyModifierPressed, style.keyText, style.iconTextPx);
        }
        if (symbolLettersButton != null) {
            KeyButtonFactory.applyBase(symbolLettersButton, style, style.keyModifier,
                    style.keyModifierPressed, style.keyText, style.actionTextPx);
        }
        // 上标独立锚定：颜色、字号与位置都不影响主字母居中。
        for (LetterKey key : letterKeys) {
            key.button.setHint(key.hint, style.hintText, style.hintTextPx);
        }
        updateShiftState();
    }

    private void applyButtonBase(View button) {
        // 基础样式按具体类型在下面分类设置；这里仅保证无额外阴影。
        if (button instanceof android.widget.Button) {
            ((android.widget.Button) button).setStateListAnimator(null);
        }
    }

    void prepareForInput() {
        cancelBackspaceRepeats();
        shiftOn = false;
        capsLock = false;
        lastShiftTapUptime = 0;
        setSymbolsShown(false);
        updateShiftState();
    }

    void stopRepeat() {
        cancelBackspaceRepeats();
    }

    void onFinishInput() {
        stopRepeat();
        shiftOn = false;
        capsLock = false;
        lastShiftTapUptime = 0;
        setSymbolsShown(false);
        updateShiftState();
    }

    private LinearLayout createPage() {
        LinearLayout page = new LinearLayout(context);
        page.setOrientation(LinearLayout.VERTICAL);
        return page;
    }

    private KeyboardRowLayout addRow(LinearLayout page) {
        KeyboardRowLayout row = new KeyboardRowLayout(context, SLOTS_PER_ROW);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        page.addView(row);
        rows.add(row);
        return row;
    }

    private android.widget.Button addKey(KeyboardRowLayout row, String label, float span) {
        android.widget.Button button = KeyButtonFactory.create(context);
        button.setText(label);
        row.addSlot(button, span);
        allButtons.add(button);
        return button;
    }

    private android.widget.Button addGlyphKey(KeyboardRowLayout row, String label,
            float span) {
        android.widget.Button button = KeyButtonFactory.createGlyphButton(context);
        button.setText(label);
        row.addSlot(button, span);
        allButtons.add(button);
        return button;
    }

    private void addLetterKey(KeyboardRowLayout row, char lower, String hint, float span) {
        HintKeyView button = new HintKeyView(context);
        LetterKey key = new LetterKey(button, lower, hint);
        row.addSlot(button, span);
        allButtons.add(button);
        letterKeys.add(key);
        button.setOnClickListener(v -> {
            if (style == null) {
                return;
            }
            if (style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            lastShiftTapUptime = 0;
            String text = (capsLock || shiftOn)
                    ? String.valueOf(Character.toUpperCase(lower))
                    : String.valueOf(lower);
            actions.commitText(text);
            if (shiftOn && !capsLock) {
                shiftOn = false;
                updateShiftState();
            }
        });
        button.setOnLongClickListener(v -> {
            if (style == null) {
                return true;
            }
            if (style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            String current = key.currentHint;
            actions.commitText(current);
            return true;
        });
    }

    private void addCharKey(KeyboardRowLayout row, final String text, float span) {
        android.widget.Button button = addKey(row, text, span);
        charButtons.add(button);
        button.setOnClickListener(v -> {
            if (style == null) {
                return;
            }
            if (style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            actions.commitText(text);
        });
    }

    /** 占位槽：占若干槽但不绘制、不响应，保证列网格与其他行一致。 */
    private void addSpacer(KeyboardRowLayout row, float span) {
        View spacer = new View(context);
        spacer.setVisibility(View.INVISIBLE);
        row.addSlot(spacer, span);
    }

    private android.widget.Button addBackspaceKey(KeyboardRowLayout row, float span) {
        android.widget.Button button = addGlyphKey(row, "⌫", span);
        button.setContentDescription(context.getString(R.string.backspace));
        button.setLongClickable(false);
        button.setOnClickListener(v -> {
            if (style != null && style.vibrateBackspace) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            actions.deleteBackward();
        });
        BackspaceGesture gesture = new BackspaceGesture(button,
                new BackspaceGesture.Callback() {
                    @Override
                    public boolean deleteOnce() {
                        return actions.deleteBackward();
                    }

                    @Override
                    public boolean shouldVibrate() {
                        return style != null && style.vibrateBackspace;
                    }
                });
        button.setOnTouchListener(gesture);
        backspaceGestures.add(gesture);
        backspaceButtons.add(button);
        return button;
    }

    private void buildLettersPage() {
        // 第 1 行：q w e r t y u i o p（10 × 1 槽），上标 1..0
        KeyboardRowLayout row = addRow(lettersPage);
        String letters1 = "qwertyuiop";
        for (int i = 0; i < letters1.length(); i++) {
            addLetterKey(row, letters1.charAt(i), String.valueOf(ROW1_HINTS.charAt(i)), 1f);
        }

        // 第 2 行：0.5 占位 + a..l（9 × 1）+ 0.5 占位 = 10 槽，缩进半键
        row = addRow(lettersPage);
        addSpacer(row, 0.5f);
        String letters2 = "asdfghjkl";
        for (int i = 0; i < letters2.length(); i++) {
            addLetterKey(row, letters2.charAt(i), String.valueOf(ROW2_HINTS.charAt(i)), 1f);
        }
        addSpacer(row, 0.5f);

        // 第 3 行：Shift 1.5 + z..m（7 × 1）+ 退格 1.5 = 10 槽
        row = addRow(lettersPage);
        shiftButton = addGlyphKey(row, "⇧", 1.5f);
        shiftButton.setContentDescription(context.getString(R.string.key_shift));
        shiftButton.setOnClickListener(v -> {
            if (style == null) {
                return;
            }
            if (style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            handleShiftTap();
        });
        String letters3 = "zxcvbnm";
        for (int i = 0; i < letters3.length(); i++) {
            addLetterKey(row, letters3.charAt(i), String.valueOf(ROW3_HINTS.charAt(i)), 1f);
        }
        addBackspaceKey(row, 1.5f);
    }

    private void buildSymbolsPage() {
        KeyboardRowLayout row = addRow(symbolsPage);
        for (String symbol : SYMBOL_ROW_1) {
            addCharKey(row, symbol, 1f);
        }
        row = addRow(symbolsPage);
        addSpacer(row, 0.5f);
        for (String symbol : SYMBOL_ROW_2) {
            addCharKey(row, symbol, 1f);
        }
        addSpacer(row, 0.5f);
        row = addRow(symbolsPage);
        symbolLettersButton = addKey(row, context.getString(R.string.key_letters), 1.5f);
        symbolLettersButton.setContentDescription(context.getString(R.string.key_letters));
        symbolLettersButton.setOnClickListener(v -> {
            if (style != null && style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            actions.showLettersPage();
        });
        for (String symbol : SYMBOL_ROW_3) {
            addCharKey(row, symbol, 1f);
        }
        addBackspaceKey(row, 1.5f);
    }

    private void handleShiftTap() {
        long now = SystemClock.uptimeMillis();
        long timeout = ViewConfiguration.get(context).getDoubleTapTimeout();
        if (capsLock) {
            capsLock = false;
            shiftOn = false;
            lastShiftTapUptime = 0;
        } else if (lastShiftTapUptime != 0 && now - lastShiftTapUptime <= timeout) {
            capsLock = true;
            shiftOn = false;
            lastShiftTapUptime = 0;
        } else {
            shiftOn = !shiftOn;
            lastShiftTapUptime = shiftOn ? now : 0;
        }
        updateShiftState();
    }

    private void updateShiftState() {
        boolean upper = capsLock || shiftOn;
        for (LetterKey key : letterKeys) {
            key.button.setText(upper
                    ? String.valueOf(Character.toUpperCase(key.lower))
                    : String.valueOf(key.lower));
            // 去重后 a 键固定 ~，! 只由底栏逗号长按输入；上标不再随 Shift 变化。
            if (style != null) {
                key.currentHint = key.hint;
                key.button.setHint(key.hint, style.hintText, style.hintTextPx);
            }
        }
        if (shiftButton == null || style == null) {
            return;
        }
        ((android.widget.Button) shiftButton).setText(capsLock ? "⇪" : "⇧");
        shiftButton.setContentDescription(context.getString(
                capsLock ? R.string.key_caps_lock : R.string.key_shift));
        boolean active = capsLock || shiftOn;
        KeyButtonFactory.applyBase((android.widget.Button) shiftButton, style,
                active ? style.accent : style.keyModifier,
                active ? style.accentPressed : style.keyModifierPressed,
                active ? Color.WHITE : style.keyText,
                style.iconTextPx);
    }

    /** 由服务调用：切换字母页 / 符号页。 */
    void setSymbolsShown(boolean show) {
        lettersPage.setVisibility(show ? View.GONE : View.VISIBLE);
        symbolsPage.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void cancelBackspaceRepeats() {
        for (BackspaceGesture gesture : backspaceGestures) {
            gesture.cancel();
        }
    }
}
