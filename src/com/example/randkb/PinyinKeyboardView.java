package com.example.randkb;

import android.content.Context;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * 中文拼音输入模式：候选栏 + QWERTY 字母页 + 符号页 + 退格。
 * 字母先进入拼音组合串（由服务通过 InputConnection 设为 composing text），
 * 选中候选后由服务提交汉字/词语，未消耗的拼音继续保留组合。
 * 键盘视图本身不保存已提交内容，也不持久化任何输入。
 */
final class PinyinKeyboardView {

    interface Listener {
        void onLetter(char letter);

        void onSplit();

        boolean onBackspace();

        void onSymbol(String symbol);

        void onShowLetters();
    }

    private static final int SLOTS_PER_ROW = 10;
    // 中文模式：数字与技术符号保持半角，语句标点用全角，与中文符号页统一。
    private static final String ROW1_HINTS = "1234567890";  // q..p
    private static final String ROW2_HINTS = "～@#$%&*（）";   // a..l
    private static final String ROW3_HINTS = "'/-_：；、";     // z..m（？只留在底栏句号）

    private static final String[] SYMBOL_ROW_1 = {
            "1", "2", "3", "4", "5", "6", "7", "8", "9", "0"
    };
    // 中文符号页：与英文符号页区分，使用中文/全角标点。
    private static final String[] SYMBOL_ROW_2 = {
            "-", "/", "：", "；", "（", "）", "—", "“", "”"
    };
    private static final String[] SYMBOL_ROW_3 = {
            "～", "、", "？", "！", "，", "。", "￥"
    };

    private static final class LetterKey {
        final HintKeyView button;
        final char lower;
        final String hint;

        LetterKey(HintKeyView button, char lower, String hint) {
            this.button = button;
            this.lower = lower;
            this.hint = hint;
        }
    }

    private final Context context;
    private final Listener listener;

    private final LinearLayout root;
    private final FrameLayout pages;
    private final LinearLayout lettersPage;
    private final LinearLayout symbolsPage;

    private final List<LetterKey> letterKeys = new ArrayList<>();
    private final List<Button> charButtons = new ArrayList<>();
    private final List<Button> modifierButtons = new ArrayList<>();
    private final List<Button> backspaceButtons = new ArrayList<>();
    private final List<View> allButtons = new ArrayList<>();
    private final List<KeyboardRowLayout> rows = new ArrayList<>();
    private final List<BackspaceGesture> backspaceGestures = new ArrayList<>();

    private KeyboardStyle style;

    PinyinKeyboardView(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;

        root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);

        pages = new FrameLayout(context);
        lettersPage = createPage();
        symbolsPage = createPage();
        pages.addView(lettersPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        pages.addView(symbolsPage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(pages, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        buildLettersPage();
        buildSymbolsPage();
        setSymbolsShown(false);
    }

    View getView() {
        return root;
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

    private Button addKey(KeyboardRowLayout row, String label, float span) {
        Button button = KeyButtonFactory.create(context);
        button.setText(label);
        row.addSlot(button, span);
        allButtons.add(button);
        return button;
    }

    private Button addGlyphKey(KeyboardRowLayout row, String label, float span) {
        Button button = KeyButtonFactory.createGlyphButton(context);
        button.setText(label);
        row.addSlot(button, span);
        allButtons.add(button);
        return button;
    }

    private void addLetterKey(KeyboardRowLayout row, char lower, String hint, float span) {
        HintKeyView button = new HintKeyView(context);
        button.setText(String.valueOf(Character.toUpperCase(lower)));
        row.addSlot(button, span);
        allButtons.add(button);
        letterKeys.add(new LetterKey(button, lower, hint));
        button.setOnClickListener(v -> {
            if (style == null) {
                return;
            }
            if (style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            listener.onLetter(lower);
        });
        button.setOnLongClickListener(v -> {
            if (style == null) {
                return true;
            }
            if (style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            listener.onSymbol(hint);
            return true;
        });
    }

    private void addCharKey(KeyboardRowLayout row, final String text, float span) {
        Button button = addKey(row, text, span);
        charButtons.add(button);
        button.setOnClickListener(v -> {
            if (style == null) {
                return;
            }
            if (style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            listener.onSymbol(text);
        });
    }

    private void addSpacer(KeyboardRowLayout row, float span) {
        View spacer = new View(context);
        spacer.setVisibility(View.INVISIBLE);
        row.addSlot(spacer, span);
    }

    private Button addBackspaceKey(KeyboardRowLayout row, float span) {
        Button button = addGlyphKey(row, "⌫", span);
        button.setContentDescription(context.getString(R.string.backspace));
        button.setLongClickable(false);
        button.setOnClickListener(v -> {
            if (style != null && style.vibrateBackspace) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            listener.onBackspace();
        });
        BackspaceGesture gesture = new BackspaceGesture(button,
                new BackspaceGesture.Callback() {
                    @Override
                    public boolean deleteOnce() {
                        return listener.onBackspace();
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
        // 第 1 行：Q W E R T Y U I O P（10 槽），上标 1..0
        KeyboardRowLayout row = addRow(lettersPage);
        String letters1 = "qwertyuiop";
        for (int i = 0; i < letters1.length(); i++) {
            addLetterKey(row, letters1.charAt(i),
                    String.valueOf(ROW1_HINTS.charAt(i)), 1f);
        }

        // 第 2 行：0.5 占位 + a..l（9 槽）+ 0.5 占位 = 10 槽
        row = addRow(lettersPage);
        addSpacer(row, 0.5f);
        String letters2 = "asdfghjkl";
        for (int i = 0; i < letters2.length(); i++) {
            addLetterKey(row, letters2.charAt(i),
                    String.valueOf(ROW2_HINTS.charAt(i)), 1f);
        }
        addSpacer(row, 0.5f);

        // 第 3 行：分词 1.5 + z..m（7 槽）+ 退格 1.5 = 10 槽
        row = addRow(lettersPage);
        Button splitButton = addKey(row, context.getString(R.string.key_split), 1.5f);
        splitButton.setContentDescription(context.getString(R.string.key_split));
        modifierButtons.add(splitButton);
        splitButton.setOnClickListener(v -> {
            if (style != null && style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            listener.onSplit();
        });
        String letters3 = "zxcvbnm";
        for (int i = 0; i < letters3.length(); i++) {
            addLetterKey(row, letters3.charAt(i),
                    String.valueOf(ROW3_HINTS.charAt(i)), 1f);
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
        Button lettersButton = addKey(row, context.getString(R.string.key_letters), 1.5f);
        lettersButton.setContentDescription(context.getString(R.string.key_letters));
        modifierButtons.add(lettersButton);
        lettersButton.setOnClickListener(v -> {
            if (style != null && style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            listener.onShowLetters();
        });
        for (String symbol : SYMBOL_ROW_3) {
            addCharKey(row, symbol, 1f);
        }
        addBackspaceKey(row, 1.5f);
    }

    void applyAppearance(KeyboardStyle newStyle) {
        style = newStyle;

        lettersPage.setPadding(style.outerPaddingPx, style.outerPaddingPx,
                style.outerPaddingPx, 0);
        symbolsPage.setPadding(style.outerPaddingPx, style.outerPaddingPx,
                style.outerPaddingPx, 0);

        for (KeyboardRowLayout row : rows) {
            row.configure(SLOTS_PER_ROW, style.spacingPx, style.keyHeightPx);
        }
        for (View button : allButtons) {
            button.setStateListAnimator(null);
        }
        for (LetterKey key : letterKeys) {
            KeyButtonFactory.applyBase(key.button, style, style.keyBackground,
                    style.keyPressed, style.keyText, style.letterTextPx);
            key.button.setHint(key.hint, style.hintText, style.hintTextPx);
        }
        for (Button button : charButtons) {
            KeyButtonFactory.applyBase(button, style, style.keyBackground,
                    style.keyPressed, style.keyText, style.letterTextPx);
        }
        for (Button button : modifierButtons) {
            KeyButtonFactory.applyBase(button, style, style.keyModifier,
                    style.keyModifierPressed, style.keyText, style.actionTextPx);
        }
        for (Button button : backspaceButtons) {
            KeyButtonFactory.applyBase(button, style, style.keyModifier,
                    style.keyModifierPressed, style.keyText, style.iconTextPx);
        }
    }

    void prepareForInput() {
        cancelBackspaceRepeats();
        setSymbolsShown(false);
    }

    void stopRepeat() {
        cancelBackspaceRepeats();
    }

    void onFinishInput() {
        stopRepeat();
        setSymbolsShown(false);
    }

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
