package com.example.randkb;

import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 随机数字模式：4×4 布局，数字随机打乱防偷窥。
 * 10 个数字槽位（0-9 全部随机打乱，0 不固定在底部），另留 2 个占位格对齐；
 * 功能键为退格、↻重新随机、返回(切回上次文字模式)、回车。
 * 底部共用功能行在此模式隐藏，回车与返回由本盘自带。
 */
final class RandomKeyboardView {

    // 4×4 = 16 格。数字槽位按下标：九宫格 0..8 + 底部 0（下标 13）。
    private static final int[] DIGIT_SLOTS = {0, 1, 2, 4, 5, 6, 8, 9, 10, 13};
    private static final int SLOT_BACKSPACE = 3;
    private static final int SLOT_SHUFFLE = 7;
    private static final int SLOT_RETURN = 12;
    private static final int SLOT_DONE = 15;

    private final Context context;
    private final View rootView;
    private final LinearLayout grid;
    private final List<KeyboardRowLayout> rows = new ArrayList<>();
    private final Button[] cells = new Button[16];
    private final List<Button> digitButtons = new ArrayList<>();
    private final List<Character> digits = new ArrayList<>();
    private final SecureRandom rng = new SecureRandom();
    private final KeyboardActions actions;
    private final BackspaceGesture backspaceGesture;

    private Button backspaceButton;
    private Button shuffleButton;
    private Button returnButton;
    private Button doneButton;
    private char[] lastPermutation;
    private KeyboardStyle style;

    RandomKeyboardView(Context context, KeyboardActions actions) {
        this.context = context;
        this.actions = actions;
        rootView = LayoutInflater.from(context).inflate(R.layout.keyboard_random, null);
        grid = (LinearLayout) rootView;

        for (int r = 0; r < 4; r++) {
            KeyboardRowLayout row = new KeyboardRowLayout(context, 4);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            grid.addView(row);
            rows.add(row);
            for (int c = 0; c < 4; c++) {
                int i = r * 4 + c;
                int slot = indexOfSlot(i, DIGIT_SLOTS);
                boolean glyphKey = slot < 0
                        && (i == SLOT_BACKSPACE || i == SLOT_SHUFFLE || i == SLOT_DONE);
                Button button = glyphKey
                        ? KeyButtonFactory.createGlyphButton(context)
                        : KeyButtonFactory.create(context);
                row.addSlot(button, 1f);
                cells[i] = button;

                if (slot >= 0) {
                    // 监听器只绑定一次，输入的字符从标签读取，随后续洗牌更新。
                    button.setOnClickListener(v -> {
                        Character digit = (Character) v.getTag();
                        if (digit == null) {
                            return;
                        }
                        if (style != null && style.vibrateDigit) {
                            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        }
                        actions.commitText(String.valueOf(digit.charValue()));
                    });
                    digitButtons.add(button);
                } else if (i == SLOT_BACKSPACE) {
                    backspaceButton = button;
                } else if (i == SLOT_SHUFFLE) {
                    shuffleButton = button;
                } else if (i == SLOT_RETURN) {
                    returnButton = button;
                } else if (i == SLOT_DONE) {
                    doneButton = button;
                } else {
                    // 空格位（11、14）：占槽由 KeyboardRowLayout 按添加顺序固定，
                    // GONE 只跳过绘制/测量，不会破坏 4×4 槽位对齐。
                    button.setVisibility(View.GONE);
                }
            }
        }

        backspaceButton.setText("⌫");
        backspaceButton.setContentDescription(context.getString(R.string.backspace));
        backspaceButton.setOnClickListener(v -> {
            if (style != null && style.vibrateBackspace) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            actions.deleteBackward();
        });
        backspaceButton.setLongClickable(false);
        backspaceGesture = new BackspaceGesture(backspaceButton,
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
        backspaceButton.setOnTouchListener(backspaceGesture);

        // 圆形箭头：重新打乱随机数字。
        shuffleButton.setText(context.getString(R.string.key_shuffle));
        shuffleButton.setContentDescription(context.getString(R.string.shuffle));
        shuffleButton.setOnClickListener(v -> shuffleAndBind());

        // 返回：切回上次使用的文字输入界面（英文 / 中文）。
        returnButton.setText(context.getString(R.string.key_return));
        returnButton.setContentDescription(context.getString(R.string.key_return));
        returnButton.setOnClickListener(v -> actions.switchToLastTextMode());

        // 回车：提交编辑器动作。
        doneButton.setText("↵");
        doneButton.setContentDescription(context.getString(R.string.action_done));
        doneButton.setOnClickListener(v -> {
            if (style != null && style.vibrateDone) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            actions.submitEditorAction();
        });
    }

    private static int indexOfSlot(int cellIndex, int[] slots) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == cellIndex) {
                return i;
            }
        }
        return -1;
    }

    View getView() {
        return rootView;
    }

    void applyAppearance(KeyboardStyle newStyle) {
        style = newStyle;
        grid.setPadding(style.outerPaddingPx, style.outerPaddingPx,
                style.outerPaddingPx, style.outerPaddingPx);
        for (KeyboardRowLayout row : rows) {
            row.configure(4, style.spacingPx, style.keyHeightPx);
        }

        for (Button button : digitButtons) {
            applyCellButton(button, style.keyBackground, style.keyPressed,
                    style.keyText, style.digitTextPx);
        }
        // 三个功能键 + 返回键用灰色功能键样式，贴近截图。
        applyCellButton(backspaceButton, style.keyModifier, style.keyModifierPressed,
                style.keyText, style.iconTextPx);
        applyCellButton(shuffleButton, style.keyModifier, style.keyModifierPressed,
                style.keyText, style.iconTextPx);
        applyCellButton(returnButton, style.keyModifier, style.keyModifierPressed,
                style.keyText, style.actionTextPx);
        applyCellButton(doneButton, style.keyModifier, style.keyModifierPressed,
                style.keyText, style.enterTextPx);
    }

    private void applyCellButton(Button button, int normalColor, int pressedColor,
                                 int textColor, int textSizePx) {
        KeyButtonFactory.applyBase(button, style, normalColor, pressedColor,
                textColor, textSizePx);
    }

    void prepareForInput() {
        backspaceGesture.cancel();
        shuffleDigits();
        bindDigits();
    }

    void shuffleAndBind() {
        shuffleDigits();
        bindDigits();
    }

    void stopRepeat() {
        backspaceGesture.cancel();
    }

    void onFinishInput() {
        backspaceGesture.cancel();
        digits.clear();
    }

    /**
     * 使用 SecureRandom 重新排列 0-9，避免与上一次排列完全相同；
     * 重试次数用尽后用循环移位做确定性调整，不会死循环。
     */
    private void shuffleDigits() {
        char[] next = new char[10];
        for (int attempt = 0; attempt < 8; attempt++) {
            for (int i = 0; i < 10; i++) {
                next[i] = (char) ('0' + i);
            }
            for (int i = 9; i > 0; i--) {
                int j = rng.nextInt(i + 1);
                char tmp = next[i];
                next[i] = next[j];
                next[j] = tmp;
            }
            if (lastPermutation == null || !Arrays.equals(lastPermutation, next)) {
                break;
            }
        }
        if (lastPermutation != null && Arrays.equals(lastPermutation, next)) {
            char first = next[0];
            System.arraycopy(next, 1, next, 0, next.length - 1);
            next[next.length - 1] = first;
        }
        lastPermutation = next.clone();
        digits.clear();
        for (char c : next) {
            digits.add(c);
        }
    }

    private void bindDigits() {
        for (int i = 0; i < digitButtons.size() && i < digits.size(); i++) {
            char c = digits.get(i);
            Button button = digitButtons.get(i);
            button.setTag(Character.valueOf(c));
            String s = String.valueOf(c);
            CharSequence current = button.getText();
            if (current == null || !current.toString().contentEquals(s)) {
                button.setText(s);
                button.setContentDescription(s);
            }
        }
    }
}
