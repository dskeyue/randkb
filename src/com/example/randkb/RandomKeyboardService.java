package com.example.randkb;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;

public class RandomKeyboardService extends InputMethodService
        implements SharedPreferences.OnSharedPreferenceChangeListener, KeyboardActions {

    private static final int MAX_CONTENT_WIDTH_DP = 640;
    private static final float MAX_KEYBOARD_SCREEN_FRACTION = 0.48f;
    // 全部按键尺寸由屏幕自动派生，不再有任何用户尺寸旋钮。
    // 派生链严格单向无环：屏幕 → 基准键高 → 间距 → 键高 → 圆角/字号/边距。
    private static final int MIN_KEY_HEIGHT_DP = 40;
    private static final int MAX_KEY_HEIGHT_DP = 52;
    private static final float SPACING_TO_KEY_HEIGHT_RATIO = 0.07f;
    private static final int MIN_SPACING_DP = 2;
    private static final int MAX_SPACING_DP = 4;
    private static final float CORNER_TO_KEY_HEIGHT_RATIO = 0.15f;
    private static final int MAX_CORNER_DP = 16;

    private SharedPreferences prefs;
    private boolean viewReady;
    private View root;
    private View bottomBar;
    private KeyboardRowLayout bottomRow;
    private Button symbolButton;
    private Button numberButton;
    private HintKeyView commaButton;
    private Button spaceButton;
    private HintKeyView periodButton;
    private Button langButton;
    private Button doneButton;
    private FrameLayout container;
    private RandomKeyboardView randomKeyboardView;
    private EnglishKeyboardView englishKeyboardView;
    private PinyinKeyboardView pinyinKeyboardView;
    private TopBarView topBar;
    private KeyboardStyle currentStyle;
    private int lastAppearanceKey = Integer.MIN_VALUE;
    private int lastBottomStyleKey = Integer.MIN_VALUE;
    private CharSequence lastDoneLabel;
    private boolean windowSecured;
    private final android.text.TextPaint fitPaint = new android.text.TextPaint();
    private KeyboardMode currentMode = KeyboardMode.RANDOM;
    private boolean symbolsShown;

    // 拼音组合输入状态：只保留当前未确认的拼音，不落盘、不记录输入历史。
    private static final int MAX_PINYIN_LENGTH = 40;
    private final StringBuilder pinyinBuffer = new StringBuilder();
    // 组合串内的光标位置（0..pinyinBuffer.length()），用于中间定位删除/插入。
    private int pinyinCursor;
    // 组合串在输入框中的绝对起始位置；-1 表示尚未同步。
    private int pinyinComposingStart = -1;
    // 最近一次目标输入框的光标位置，用于首次建立组合串时定位起点。
    private int editorSelectionStart = -1;
    // 后台线程构建完成后一次性发布，主线程只读。
    private volatile PinyinEngine pinyinEngine;
    private List<Candidate> currentCandidates = Collections.emptyList();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final PinyinKeyboardView.Listener pinyinListener =
            new PinyinKeyboardView.Listener() {
                @Override
                public void onLetter(char letter) {
                    appendPinyin(letter);
                }

                @Override
                public void onSplit() {
                    appendPinyin('\'');
                }

                @Override
                public boolean onBackspace() {
                    return deletePinyinOrText();
                }

                @Override
                public void onSymbol(String symbol) {
                    commitPunctuation(symbol);
                }

                @Override
                public void onShowLetters() {
                    showLettersPage();
                }
            };

    private final TopBarView.Listener topBarListener = new TopBarView.Listener() {
        @Override
        public void onCandidateSelected(Candidate candidate) {
            selectCandidate(candidate);
        }

        @Override
        public boolean onCursorMove(int delta) {
            return movePinyinCursor(delta);
        }

        @Override
        public void onPullDown() {
            handleToolbarPullDown();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = KeyboardPrefs.get(this);
        prefs.registerOnSharedPreferenceChangeListener(this);
        preloadPinyinEngine();
    }

    /** 后台线程构建词库，避免首次输入拼音时阻塞主线程；完成后回主线程刷新候选。 */
    private void preloadPinyinEngine() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                android.os.Process.setThreadPriority(
                        android.os.Process.THREAD_PRIORITY_BACKGROUND);
                PinyinEngine built;
                try (InputStream in = getAssets().open("dictionary/pinyin_words.dat")) {
                    built = new PinyinEngine(in);
                } catch (IOException | RuntimeException e) {
                    // 词库缺失时保持空引擎，不影响随机数字/英文输入。
                    built = new PinyinEngine();
                }
                pinyinEngine = built; // volatile 发布
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        // 加载完成时若用户已在输入拼音，补刷一次候选。
                        if (currentMode == KeyboardMode.PINYIN
                                && pinyinBuffer.length() > 0) {
                            updatePinyinCandidates();
                        }
                    }
                });
            }
        }, "randkb-dict-loader").start();
    }

    @Override
    public void onDestroy() {
        stopKeyboardRepeats();
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(this);
        }
        super.onDestroy();
    }

    @Override
    public View onCreateInputView() {
        if (prefs == null) {
            prefs = KeyboardPrefs.get(this);
        }
        stopKeyboardRepeats();

        root = getLayoutInflater().inflate(R.layout.keyboard_ime, null);
        bottomBar = root.findViewById(R.id.bottom_bar);
        container = root.findViewById(R.id.keyboard_container);

        // 顶部全局栏：所有模式共用，既是候选栏也是工具栏。
        topBar = new TopBarView(this, topBarListener);
        LinearLayout keyboardRoot = root.findViewById(R.id.keyboard_root);
        keyboardRoot.addView(topBar, 0, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        // 底部功能行用统一槽位布局器构建：7 个键占满 10 槽，与字母区共用度量。
        // 槽位分配：符1 + 123 1 + ,1 + 空格3.5 + 。1 + 中/英1 + 回车1.5 = 10
        bottomRow = new KeyboardRowLayout(this, 10);
        bottomRow.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        ((ViewGroup) bottomBar).addView(bottomRow);

        symbolButton = makeBottomKey(getString(R.string.key_symbol), 1f);
        numberButton = makeBottomKey(getString(R.string.key_123), 1f);
        commaButton = makeHintBottomKey(getString(R.string.key_comma), 1f);
        spaceButton = makeBottomKey(getString(R.string.key_space), 3.5f);
        periodButton = makeHintBottomKey("。", 1f);
        langButton = makeBottomKey(getString(R.string.key_lang), 1f);
        doneButton = makeGlyphBottomKey(getString(R.string.key_enter), 1.5f);
        symbolButton.setContentDescription(getString(R.string.key_symbols));
        numberButton.setContentDescription(getString(R.string.mode_random));
        langButton.setContentDescription(getString(R.string.key_lang));

        // 底部功能行：「符」切到当前文字模式的符号页；「123」随机数字盘；「中/英」切换文字模式。
        symbolButton.setOnClickListener(v -> {
            tapFeedback();
            setMode(currentMode == KeyboardMode.PINYIN
                    ? KeyboardMode.PINYIN : KeyboardMode.ENGLISH, true);
        });
        numberButton.setOnClickListener(v -> {
            tapFeedback();
            setMode(KeyboardMode.RANDOM, false);
        });
        langButton.setOnClickListener(v -> {
            tapFeedback();
            setMode(currentMode == KeyboardMode.PINYIN
                    ? KeyboardMode.ENGLISH : KeyboardMode.PINYIN, symbolsShown);
        });
        // 共用的标点/空格键：在任意模式下都可直接输入。
        commaButton.setOnClickListener(v -> {
            tapFeedback();
            commitPunctuation(currentMode == KeyboardMode.PINYIN ? "，" : ",");
        });
        commaButton.setOnLongClickListener(v -> {
            tapFeedback();
            String symbol = commaLongPressSymbol();
            commitPunctuation(symbol);
            return true;
        });
        spaceButton.setOnClickListener(v -> {
            tapFeedback();
            handleSpace();
        });
        periodButton.setOnClickListener(v -> {
            tapFeedback();
            commitPunctuation(currentMode == KeyboardMode.PINYIN ? "。" : ".");
        });
        periodButton.setOnLongClickListener(v -> {
            tapFeedback();
            String symbol = periodLongPressSymbol();
            commitPunctuation(symbol);
            return true;
        });
        doneButton.setOnClickListener(v -> handleDone());

        randomKeyboardView = new RandomKeyboardView(this, this);
        englishKeyboardView = new EnglishKeyboardView(this, this);
        pinyinKeyboardView = new PinyinKeyboardView(this, pinyinListener);
        container.addView(randomKeyboardView.getView(), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        container.addView(englishKeyboardView.getView(), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        container.addView(pinyinKeyboardView.getView(), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        viewReady = true;
        // 新视图树必须重新套用一次样式。
        lastAppearanceKey = Integer.MIN_VALUE;
        lastBottomStyleKey = Integer.MIN_VALUE;
        lastDoneLabel = null;
        restoreLastMode();
        applyAppearance();
        applyModeUi();
        randomKeyboardView.prepareForInput();
        englishKeyboardView.prepareForInput();
        pinyinKeyboardView.prepareForInput();
        return root;
    }

    /** 创建一个底部功能键并放入统一槽位布局；具体配色/字号由 styleBottomButtons 统一设置。 */
    private Button makeBottomKey(String label, float span) {
        Button button = KeyButtonFactory.create(this);
        button.setText(label);
        bottomRow.addSlot(button, span);
        return button;
    }

    /** 创建一个带上标的底部功能键（逗号 !、句号 ?）。 */
    private HintKeyView makeHintBottomKey(String label, float span) {
        HintKeyView button = new HintKeyView(this);
        button.setText(label);
        bottomRow.addSlot(button, span);
        return button;
    }

    /** 创建一个按实际字形边界居中的底栏符号键（回车 ↵）。 */
    private Button makeGlyphBottomKey(String label, float span) {
        Button button = KeyButtonFactory.createGlyphButton(this);
        button.setText(label);
        bottomRow.addSlot(button, span);
        return button;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        stopKeyboardRepeats();
        // 每次弹出默认显示字母页，与各视图 prepareForInput 的状态保持一致。
        symbolsShown = false;
        restoreLastMode();
        applyAppearance();
        applyModeUi();
        // 只准备当前显示的模式，跳过无关视图的洗牌与测量；
        // 其他模式的残留状态在模式切换或收起时已清理。
        if (currentMode == KeyboardMode.RANDOM && randomKeyboardView != null) {
            randomKeyboardView.prepareForInput();
        } else if (currentMode == KeyboardMode.ENGLISH && englishKeyboardView != null) {
            englishKeyboardView.prepareForInput();
        } else if (currentMode == KeyboardMode.PINYIN) {
            // 新输入框：清掉上一个编辑框遗留的组合拼音，避免串字。
            resetPinyinState();
            if (pinyinKeyboardView != null) {
                pinyinKeyboardView.prepareForInput();
            }
        }
        applyEditorAction(info);
        secureWindow();
    }

    @Override
    public void onWindowShown() {
        super.onWindowShown();
        secureWindow();
    }

    @Override
    public void onFinishInput() {
        // 在输入会话结束、连接可能关闭前提交未确认拼音。
        flushPinyinBufferAsText();
        resetPinyinState();
        super.onFinishInput();
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        stopKeyboardRepeats();
        if (randomKeyboardView != null) {
            randomKeyboardView.onFinishInput();
        }
        if (englishKeyboardView != null) {
            englishKeyboardView.onFinishInput();
        }
        flushPinyinBufferAsText();
        if (pinyinKeyboardView != null) {
            pinyinKeyboardView.onFinishInput();
        }
        resetPinyinState();
        symbolsShown = false;
        super.onFinishInputView(finishingInput);
    }

    /**
     * 从设置中恢复上次使用的输入模式。
     * 数字盘只是临时输入，不会覆盖文字模式；有中/英记录时优先恢复文字模式，
     * 只有首次安装（还没有文字模式记录）才默认随机数字盘。
     */
    private void restoreLastMode() {
        if (prefs == null) {
            return;
        }
        int textCode = prefs.getInt(KeyboardPrefs.KEY_LAST_TEXT_MODE, -1);
        if (textCode >= 0) {
            KeyboardMode textMode = KeyboardMode.fromCode(textCode);
            if (textMode == KeyboardMode.ENGLISH || textMode == KeyboardMode.PINYIN) {
                currentMode = textMode;
                return;
            }
        }
        // 兼容 v1.7.2 只存了 KEY_LAST_MODE 的旧数据。
        KeyboardMode last = KeyboardMode.fromCode(prefs.getInt(
                KeyboardPrefs.KEY_LAST_MODE, KeyboardPrefs.DEFAULT_MODE));
        if (last == KeyboardMode.ENGLISH || last == KeyboardMode.PINYIN) {
            currentMode = last;
            return;
        }
        currentMode = KeyboardMode.RANDOM;
    }

    /** 上次使用的文字模式；没有记录时回退英文，供数字盘“返回”键使用。 */
    private KeyboardMode lastTextMode() {
        if (prefs == null) {
            return KeyboardMode.ENGLISH;
        }
        int code = prefs.getInt(KeyboardPrefs.KEY_LAST_TEXT_MODE, -1);
        if (code < 0) {
            code = prefs.getInt(KeyboardPrefs.KEY_LAST_MODE,
                    KeyboardPrefs.DEFAULT_TEXT_MODE);
        }
        KeyboardMode mode = KeyboardMode.fromCode(code);
        return mode == KeyboardMode.PINYIN ? KeyboardMode.PINYIN : KeyboardMode.ENGLISH;
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        // 横屏时也保持普通键盘，不进入全屏提取模式。
        return false;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (viewReady) {
            applyAppearance();
        }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if (viewReady) {
            applyAppearance();
        }
    }

    private void secureWindow() {
        if (windowSecured) {
            return;
        }
        if (getWindow() != null && getWindow().getWindow() != null) {
            getWindow().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            windowSecured = true;
        }
    }

    /**
     * 按当前主题、外观和反馈设置刷新键盘视图。
     * 每次窗口显示、配置变化或设置变化时都会调用。
     */
    private void applyAppearance() {
        if (!viewReady) {
            return;
        }
        // 外观相关的输入都没变时跳过整套重建（弹键盘、模式切换、偏好回调都可能重复触发）。
        int appearanceKey = computeAppearanceKey();
        if (appearanceKey == lastAppearanceKey && currentStyle != null) {
            return;
        }
        lastAppearanceKey = appearanceKey;

        boolean dark = resolveDarkTheme();
        // 背景色完全跟随主题自动决定，不再有独立背景色设置。
        // 浅灰蓝底 + 白色字母键 + 灰色功能键（贴近截图整体风格）
        int effectiveBackground = dark ? 0xFF1C1F24 : 0xFFD6DBE3;

        KeyboardStyle style = new KeyboardStyle();
        style.background = effectiveBackground;
        style.keyBackground = dark ? 0xFF333840 : 0xFFFFFFFF;
        style.keyPressed = dark ? 0xFF454B54 : 0xFFD2D7DF;
        style.keyModifier = dark ? 0xFF2A2E35 : 0xFFADB5C1;
        style.keyModifierPressed = dark ? 0xFF3A4048 : 0xFF9BA4B1;
        style.keyText = dark ? 0xFFF2F2F2 : 0xFF1A1A1A;
        style.hintText = dark ? 0xFFB0B6C0 : 0xFF6B7280;
        style.accent = dark ? 0xFF5C6BC0 : 0xFF3F51B5;
        style.accentPressed = dark ? 0xFF3F51B5 : 0xFF303F9F;
        style.danger = dark ? 0xFFE57373 : 0xFFFF7043;
        style.dangerPressed = dark ? 0xFFEF5350 : 0xFFF4511E;

        style.soundEnabled = prefs.getBoolean(KeyboardPrefs.KEY_SOUND,
                KeyboardPrefs.DEFAULT_SOUND);
        style.vibrateDigit = prefs.getBoolean(KeyboardPrefs.KEY_VIB_DIGIT,
                KeyboardPrefs.DEFAULT_VIB_DIGIT);
        style.vibrateEnglish = prefs.getBoolean(KeyboardPrefs.KEY_VIB_ENGLISH,
                KeyboardPrefs.DEFAULT_VIB_ENGLISH);
        style.vibrateBackspace = prefs.getBoolean(KeyboardPrefs.KEY_VIB_BACKSPACE,
                KeyboardPrefs.DEFAULT_VIB_BACKSPACE);
        style.vibrateDone = prefs.getBoolean(KeyboardPrefs.KEY_VIB_DONE,
                KeyboardPrefs.DEFAULT_VIB_DONE);

        // 屏幕自适应：一次算出全部尺寸，派生链单向无环。
        applyAutoMetrics(style);

        currentStyle = style;
        root.setBackgroundColor(effectiveBackground);
        bottomBar.setBackgroundColor(effectiveBackground);

        int contentWidth = Math.min(
                getResources().getDisplayMetrics().widthPixels,
                dp(MAX_CONTENT_WIDTH_DP));
        setViewWidth(bottomBar, contentWidth);
        setViewWidth(container, contentWidth);
        if (topBar != null) {
            setViewWidth(topBar, contentWidth);
        }

        // 底栏与字母区共用完全相同的槽位度量与左右内边距，保证列网格与边缘对齐。
        if (bottomRow != null) {
            // 上下边距分布：字母/符号页顶部留 outer、底部 0；底栏顶部 0、底部留 outer。
            // 这样最后一行字母到底栏的间距与其他行一致，键盘底部也不会贴边。
            bottomRow.setPadding(style.outerPaddingPx, 0,
                    style.outerPaddingPx, style.outerPaddingPx);
            bottomRow.configure(10, style.spacingPx, style.keyHeightPx);
        }

        styleBottomButtons();
        if (randomKeyboardView != null) {
            randomKeyboardView.applyAppearance(style);
        }
        if (englishKeyboardView != null) {
            englishKeyboardView.applyAppearance(style);
        }
        if (pinyinKeyboardView != null) {
            pinyinKeyboardView.applyAppearance(style);
        }
        if (topBar != null) {
            topBar.applyAppearance(style);
        }
    }

    /** 外观输入签名：主题、反馈开关、屏幕尺寸/密度与夜间模式。 */
    private int computeAppearanceKey() {
        int h = prefs.getInt(KeyboardPrefs.KEY_THEME, KeyboardPrefs.DEFAULT_THEME);
        h = 31 * h + (prefs.getBoolean(KeyboardPrefs.KEY_SOUND,
                KeyboardPrefs.DEFAULT_SOUND) ? 1 : 0);
        h = 31 * h + (prefs.getBoolean(KeyboardPrefs.KEY_VIB_DIGIT,
                KeyboardPrefs.DEFAULT_VIB_DIGIT) ? 1 : 0);
        h = 31 * h + (prefs.getBoolean(KeyboardPrefs.KEY_VIB_ENGLISH,
                KeyboardPrefs.DEFAULT_VIB_ENGLISH) ? 1 : 0);
        h = 31 * h + (prefs.getBoolean(KeyboardPrefs.KEY_VIB_BACKSPACE,
                KeyboardPrefs.DEFAULT_VIB_BACKSPACE) ? 1 : 0);
        h = 31 * h + (prefs.getBoolean(KeyboardPrefs.KEY_VIB_DONE,
                KeyboardPrefs.DEFAULT_VIB_DONE) ? 1 : 0);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        h = 31 * h + dm.widthPixels;
        h = 31 * h + dm.heightPixels;
        h = 31 * h + Math.round(dm.density * 100f);
        h = 31 * h + (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK);
        return h;
    }

    /** 底部功能行：切换键高亮，标点/空格/完成键为浅色日常工作键。 */
    private void styleBottomButtons() {
        if (currentStyle == null || bottomBar == null) {
            return;
        }
        // 状态没变时跳过整套文字测量、Drawable 与 Span 构建。
        int key = computeBottomStyleKey();
        if (key == lastBottomStyleKey) {
            return;
        }
        lastBottomStyleKey = key;

        boolean english = currentMode == KeyboardMode.ENGLISH;
        boolean pinyin = currentMode == KeyboardMode.PINYIN;
        boolean numberActive = currentMode == KeyboardMode.RANDOM;
        boolean symbolActive = (english || pinyin) && symbolsShown;

        styleLangButton(pinyin);
        styleSwitchKey(symbolButton, symbolActive, 1f);
        styleSwitchKey(numberButton, numberActive, 1f);
        styleSwitchKey(langButton, false, 1f);

        // 先写入当前模式的标点文本，再按最终文案测量字号，
        // 避免用上一个模式的文本（“.”与“。”宽度不同）算字号。
        if (commaButton != null) {
            commaButton.setText(pinyin ? "，" : ",");
            commaButton.setHint(commaLongPressSymbol(),
                    currentStyle.hintText, currentStyle.hintTextPx);
            commaButton.setContentDescription(getString(R.string.key_comma_desc));
        }
        if (periodButton != null) {
            periodButton.setText(pinyin ? "。" : ".");
            periodButton.setHint(periodLongPressSymbol(),
                    currentStyle.hintText, currentStyle.hintTextPx);
            periodButton.setContentDescription(getString(R.string.key_period_desc));
        }
        // 底栏功能键统一使用更大的功能字号；仅在文字放不下时按槽宽等比缩小。
        styleActionKey(commaButton, 1f);
        styleActionKey(spaceButton, 3.5f);
        styleActionKey(periodButton, 1f);
        // 中英文句号/逗号在字体 em 框中的位置不同，按实际字形居中，
        // 切换中英时标点相对按键的视觉位置保持不变。
        styleOpticalPunctuation(commaButton);
        styleOpticalPunctuation(periodButton);
        styleDoneKey(doneButton, 1.5f);
    }

    /** 底栏样式签名：只有模式/符号页/外观变化时才需要重设。 */
    private int computeBottomStyleKey() {
        int h = currentMode == null ? 0 : currentMode.code();
        h = 31 * h + (symbolsShown ? 1 : 0);
        h = 31 * h + computeAppearanceKey();
        return h;
    }

    /** 底栏逗号/句号长按符号：中文模式用全角感叹号/问号，英文与数字模式保持半角。 */
    private String commaLongPressSymbol() {
        return currentMode == KeyboardMode.PINYIN ? "！" : "!";
    }

    private String periodLongPressSymbol() {
        return currentMode == KeyboardMode.PINYIN ? "？" : "?";
    }

    private void styleOpticalPunctuation(HintKeyView button) {
        if (button == null) {
            return;
        }
        button.setOpticalCenter(true);
        button.setOpticalText(button.getText().toString(), currentStyle.keyText,
                button.getTextSize());
    }

    /**
     * 中/英切换键：当前语言高亮加粗、另一语言弱化显示，
     * 让用户一眼看出当前处于中文还是英文模式。
     */
    private void styleLangButton(boolean pinyin) {
        if (langButton == null || currentStyle == null) {
            return;
        }
        String text = getString(R.string.key_lang);
        int slash = text.indexOf('/');
        SpannableString label = new SpannableString(text);
        if (slash > 0) {
            int activeStart = pinyin ? 0 : slash + 1;
            int activeEnd = pinyin ? slash : text.length();
            int inactiveStart = pinyin ? slash : 0;
            int inactiveEnd = pinyin ? text.length() : slash;
            label.setSpan(new ForegroundColorSpan(currentStyle.accent),
                    activeStart, activeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            label.setSpan(new StyleSpan(Typeface.BOLD),
                    activeStart, activeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            label.setSpan(new ForegroundColorSpan(currentStyle.hintText),
                    inactiveStart, inactiveEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        langButton.setText(label);
        langButton.setContentDescription(getString(R.string.key_lang) + "，当前："
                + getString(pinyin ? R.string.mode_pinyin : R.string.mode_english));
    }

    private void styleSwitchKey(Button button, boolean selected, float span) {
        button.setTextColor(selected ? Color.WHITE : currentStyle.keyText);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                fitBottomTextSize(button, span, currentStyle.actionTextPx));
        button.setBackground(KeyboardStyle.roundedBackground(
                selected ? currentStyle.accent : currentStyle.keyModifier,
                selected ? currentStyle.accentPressed : currentStyle.keyModifierPressed,
                currentStyle.cornerPx));
        button.setSoundEffectsEnabled(currentStyle.soundEnabled);
        button.setPadding(0, 0, 0, 0);
    }

    private void styleActionKey(Button button, float span) {
        button.setTextColor(currentStyle.keyText);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                fitBottomTextSize(button, span, currentStyle.actionTextPx));
        button.setBackground(KeyboardStyle.roundedBackground(
                currentStyle.keyBackground, currentStyle.keyPressed, currentStyle.cornerPx));
        button.setSoundEffectsEnabled(currentStyle.soundEnabled);
        button.setPadding(0, 0, 0, 0);
    }

    private void styleActionKey(HintKeyView button, float span) {
        button.setTextColor(currentStyle.keyText);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                fitBottomTextSize(button, span, currentStyle.actionTextPx));
        button.setBackground(KeyboardStyle.roundedBackground(
                currentStyle.keyBackground, currentStyle.keyPressed, currentStyle.cornerPx));
        button.setSoundEffectsEnabled(currentStyle.soundEnabled);
        button.setPadding(0, 0, 0, 0);
    }

    private void styleDoneKey(Button button, float span) {
        int textSizePx = fitBottomTextSize(button, span, currentStyle.enterTextPx);
        button.setTextColor(currentStyle.keyText);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx);
        button.setBackground(KeyboardStyle.roundedBackground(
                currentStyle.keyModifier, currentStyle.keyModifierPressed, currentStyle.cornerPx));
        button.setSoundEffectsEnabled(currentStyle.soundEnabled);
        button.setPadding(0, 0, 0, 0);
        if (button instanceof HintKeyButton
                && ((HintKeyButton) button).isOpticalCenter()) {
            CharSequence label = button.getText();
            ((HintKeyButton) button).setOpticalText(
                    label == null ? "" : label.toString(),
                    currentStyle.keyText, textSizePx);
        }
    }

    /** 在给定槽宽内按需缩小底栏文字字号，避免长文案被裁切。 */
    private int fitBottomTextSize(Button button, float span, int preferredPx) {
        CharSequence label = button.getText();
        return fitBottomTextSize(label, button.getPaint(), span, preferredPx);
    }

    private int fitBottomTextSize(HintKeyView button, float span, int preferredPx) {
        return fitBottomTextSize(button.getText(), button.getPaint(), span, preferredPx);
    }

    private int fitBottomTextSize(CharSequence label, android.text.TextPaint basePaint,
                                  float span, int preferredPx) {
        if (label == null || label.length() == 0) {
            return preferredPx;
        }
        int contentWidth = Math.min(
                getResources().getDisplayMetrics().widthPixels, dp(MAX_CONTENT_WIDTH_DP));
        int available = contentWidth - 2 * currentStyle.outerPaddingPx;
        float slotWidth = available / 10f;
        int keyWidth = Math.max(1,
                Math.round(span * slotWidth) - currentStyle.spacingPx);
        int maxTextWidth = Math.max(1, keyWidth - dp(4));
        fitPaint.set(basePaint);
        fitPaint.setTextSize(preferredPx);
        float measured = fitPaint.measureText(label, 0, label.length());
        if (measured <= maxTextWidth) {
            return preferredPx;
        }
        return Math.max(dp(10),
                (int) (preferredPx * maxTextWidth / measured));
    }

    private void applyModeUi() {
        boolean random = currentMode == KeyboardMode.RANDOM;
        boolean english = currentMode == KeyboardMode.ENGLISH;
        boolean pinyin = currentMode == KeyboardMode.PINYIN;
        if (randomKeyboardView != null && englishKeyboardView != null
                && pinyinKeyboardView != null) {
            randomKeyboardView.getView().setVisibility(random ? View.VISIBLE : View.GONE);
            englishKeyboardView.getView().setVisibility(english ? View.VISIBLE : View.GONE);
            pinyinKeyboardView.getView().setVisibility(pinyin ? View.VISIBLE : View.GONE);
        }
        // 数字界面自带返回/回车键，隐藏共用底部功能行；英文/拼音界面显示它。
        if (bottomBar != null) {
            bottomBar.setVisibility(random ? View.GONE : View.VISIBLE);
        }
        if (englishKeyboardView != null) {
            englishKeyboardView.setSymbolsShown(english && symbolsShown);
        }
        if (pinyinKeyboardView != null) {
            pinyinKeyboardView.setSymbolsShown(pinyin && symbolsShown);
        }
        styleBottomButtons();
    }

    /**
     * 切换模式。showSymbols 仅在切到英文模式时有意义：true 进符号页，false 进字母页。
     * 只要模式或符号页状态变化就重新准备输入，保证大小写/退格状态干净。
     */
    private void setMode(KeyboardMode mode, boolean showSymbols) {
        if (mode == null) {
            return;
        }
        boolean modeChanged = mode != currentMode;
        boolean changed = modeChanged || showSymbols != symbolsShown;
        // 离开拼音模式时，把尚未确认的拼音原样提交，避免已输入内容丢失。
        if (mode != KeyboardMode.PINYIN && currentMode == KeyboardMode.PINYIN) {
            flushPinyinBufferAsText();
        }
        currentMode = mode;
        if (prefs != null && mode != KeyboardMode.RANDOM
                && (modeChanged || !prefs.contains(KeyboardPrefs.KEY_LAST_TEXT_MODE))) {
            // 只记录中/英文字模式；数字盘是临时输入，不覆盖文字模式。
            // 用 commit() 保证输入法进程被回收前已完成落盘。
            prefs.edit()
                    .putInt(KeyboardPrefs.KEY_LAST_MODE, mode.code())
                    .putInt(KeyboardPrefs.KEY_LAST_TEXT_MODE, mode.code())
                    .commit();
        }
        symbolsShown = (mode == KeyboardMode.ENGLISH || mode == KeyboardMode.PINYIN)
                && showSymbols;
        if (!changed) {
            return;
        }
        // 仅真正切换模式时重置大小写；同一模式内切字母页/符号页保留 Shift/Caps。
        if (modeChanged && mode == KeyboardMode.ENGLISH && englishKeyboardView != null) {
            englishKeyboardView.prepareForInput();
        }
        if (mode == KeyboardMode.PINYIN) {
            ensurePinyinEngine();
            updatePinyinCandidates();
        }
        applyModeUi();
    }

    private void tapFeedback() {
        if (currentStyle != null && currentStyle.vibrateEnglish) {
            root.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
        }
    }

    private void stopKeyboardRepeats() {
        if (randomKeyboardView != null) {
            randomKeyboardView.stopRepeat();
        }
        if (englishKeyboardView != null) {
            englishKeyboardView.stopRepeat();
        }
        if (pinyinKeyboardView != null) {
            pinyinKeyboardView.stopRepeat();
        }
        if (topBar != null) {
            topBar.stopRepeat();
        }
    }

    /** 词库是否已在后台加载完成；不在此同步加载。 */
    private boolean ensurePinyinEngine() {
        return pinyinEngine != null;
    }

    private void appendPinyin(char letter) {
        if (currentMode != KeyboardMode.PINYIN) {
            return;
        }
        if (letter == '\'') {
            // 分词键：在音节之间插入分隔符；不允许开头或连续的分词符。
            boolean leftOk = pinyinCursor > 0
                    && pinyinBuffer.charAt(pinyinCursor - 1) != '\'';
            boolean rightOk = pinyinCursor >= pinyinBuffer.length()
                    || pinyinBuffer.charAt(pinyinCursor) != '\'';
            if (!leftOk || !rightOk) {
                return;
            }
        } else if (letter < 'a' || letter > 'z') {
            return;
        }
        if (pinyinBuffer.length() >= MAX_PINYIN_LENGTH) {
            return;
        }
        if (pinyinBuffer.length() == 0) {
            if (editorSelectionStart >= 0) {
                pinyinComposingStart = editorSelectionStart;
            }
        } else if (pinyinComposingStart < 0 && editorSelectionStart >= 0) {
            int derived = editorSelectionStart - pinyinCursor;
            if (derived >= 0) {
                pinyinComposingStart = derived;
            }
        }
        int insertAt = Math.max(0, Math.min(pinyinCursor, pinyinBuffer.length()));
        pinyinBuffer.insert(insertAt, letter);
        pinyinCursor = insertAt + 1;
        setPinyinComposing();
        updatePinyinCandidates();
    }

    private void setPinyinComposing() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) {
            return;
        }
        int length = pinyinBuffer.length();
        if (length == 0) {
            if (pinyinComposingStart >= 0) {
                editorSelectionStart = pinyinComposingStart;
            }
            pinyinComposingStart = -1;
            ic.setComposingText("", 1);
            return;
        }
        int cursor = Math.max(0, Math.min(pinyinCursor, length));
        ic.beginBatchEdit();
        try {
            // setComposingText 的 newCursorPosition 只能在末尾（1）；中间位置随后用绝对位置定位。
            ic.setComposingText(pinyinBuffer.toString(), 1);
            if (cursor < length && pinyinComposingStart >= 0) {
                int absolute = pinyinComposingStart + cursor;
                ic.setSelection(absolute, absolute);
            }
        } finally {
            ic.endBatchEdit();
        }
        if (pinyinComposingStart >= 0) {
            editorSelectionStart = pinyinComposingStart + cursor;
        }
    }

    private boolean deletePinyinOrText() {
        if (currentMode == KeyboardMode.PINYIN && pinyinBuffer.length() > 0) {
            if (pinyinCursor > 0) {
                int deleteAt = Math.min(pinyinCursor, pinyinBuffer.length()) - 1;
                pinyinBuffer.deleteCharAt(deleteAt);
                pinyinCursor = deleteAt;
                setPinyinComposing();
                updatePinyinCandidates();
                return true;
            }
            // 光标在组合串最前面时，退格删除组合串之前的正文，未确认拼音保留。
            boolean deleted = deleteBackward();
            if (deleted) {
                if (pinyinComposingStart > 0) {
                    pinyinComposingStart--;
                }
                if (pinyinComposingStart >= 0) {
                    editorSelectionStart = pinyinComposingStart;
                }
            }
            return deleted;
        }
        return deleteBackward();
    }

    /** 在组合串内左右移动光标，返回是否真的移动（长按连移在边界处停止）。 */
    private boolean movePinyinCursor(int delta) {
        if (currentMode != KeyboardMode.PINYIN
                || pinyinBuffer.length() == 0 || delta == 0) {
            return false;
        }
        int next = pinyinCursor + delta;
        if (next < 0 || next > pinyinBuffer.length()) {
            return false;
        }
        if (pinyinComposingStart < 0 && editorSelectionStart >= 0) {
            int derived = editorSelectionStart - pinyinCursor;
            if (derived >= 0) {
                pinyinComposingStart = derived;
            }
        }
        if (pinyinComposingStart < 0) {
            return false;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) {
            return false;
        }
        int absolute = pinyinComposingStart + next;
        if (!ic.setSelection(absolute, absolute)) {
            return false;
        }
        pinyinCursor = next;
        editorSelectionStart = absolute;
        if (topBar != null) {
            topBar.setComposingCursor(pinyinCursor, pinyinBuffer.length());
        }
        return true;
    }

    private void updatePinyinCandidates() {
        String raw = pinyinBuffer.toString();
        if (pinyinCursor > pinyinBuffer.length()) {
            pinyinCursor = pinyinBuffer.length();
        }
        if (!ensurePinyinEngine()) {
            // 词库仍在后台加载：先清空候选，加载完成回调会再刷新。
            currentCandidates = Collections.emptyList();
        } else {
            currentCandidates = pinyinEngine.getCandidates(raw);
        }
        if (topBar != null) {
            topBar.setCandidates(currentCandidates, raw.length() > 0);
            topBar.setComposingCursor(pinyinCursor, pinyinBuffer.length());
        }
    }

    /**
     * 选中候选：提交候选文字替换当前组合串；若候选只消耗了前缀，
     * 剩余拼音继续作为组合输入，并立即刷新后续候选。
     */
    private void selectCandidate(Candidate candidate) {
        if (candidate == null) {
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) {
            return;
        }
        int bufferLength = pinyinBuffer.length();
        int consumed = Math.min(candidate.consumedLength, bufferLength);
        int oldCursor = Math.max(0, Math.min(pinyinCursor, bufferLength));
        String remaining = pinyinBuffer.substring(consumed);
        boolean strippedQuote = false;
        if (remaining.startsWith("'")) {
            remaining = remaining.substring(1);
            strippedQuote = true;
        }
        int nextCursor = 0;
        if (oldCursor > consumed) {
            nextCursor = oldCursor - consumed - (strippedQuote ? 1 : 0);
        }
        nextCursor = Math.max(0, Math.min(nextCursor, remaining.length()));
        int newComposingStart = pinyinComposingStart >= 0
                ? pinyinComposingStart + candidate.text.length() : -1;
        ic.beginBatchEdit();
        try {
            ic.commitText(candidate.text, 1);
            pinyinBuffer.setLength(0);
            pinyinCursor = 0;
            pinyinComposingStart = -1;
            if (!remaining.isEmpty()) {
                pinyinBuffer.append(remaining);
                pinyinCursor = nextCursor;
                pinyinComposingStart = newComposingStart;
                setPinyinComposing();
            } else if (newComposingStart >= 0) {
                editorSelectionStart = newComposingStart;
            }
        } finally {
            ic.endBatchEdit();
        }
        updatePinyinCandidates();
    }

    /** 把未确认拼音原样提交为文本（离开拼音模式/收起键盘时用）。 */
    private void flushPinyinBufferAsText() {
        if (pinyinBuffer.length() == 0) {
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        String raw = pinyinBuffer.toString();
        int oldComposingStart = pinyinComposingStart;
        pinyinBuffer.setLength(0);
        pinyinCursor = 0;
        pinyinComposingStart = -1;
        if (ic != null) {
            ic.commitText(raw, 1);
        }
        if (oldComposingStart >= 0) {
            editorSelectionStart = oldComposingStart + raw.length();
        }
        currentCandidates = Collections.emptyList();
        if (topBar != null) {
            topBar.setCandidates(currentCandidates, false);
            topBar.setComposingCursor(0, 0);
        }
    }

    private void resetPinyinState() {
        boolean hadState = pinyinBuffer.length() > 0 || !currentCandidates.isEmpty()
                || pinyinCursor != 0 || pinyinComposingStart != -1;
        pinyinBuffer.setLength(0);
        pinyinCursor = 0;
        pinyinComposingStart = -1;
        currentCandidates = Collections.emptyList();
        if (hadState && topBar != null) {
            topBar.setCandidates(currentCandidates, false);
            topBar.setComposingCursor(0, 0);
        }
    }

    /** 拼音模式下按空格/标点：已有组合串时先选第一候选，确认后再输入符号。 */
    private void commitPunctuation(String text) {
        if (currentMode == KeyboardMode.PINYIN && pinyinBuffer.length() > 0) {
            if (!currentCandidates.isEmpty()) {
                selectCandidate(currentCandidates.get(0));
            }
            // 选完第一候选后若仍有未确认拼音，先原样提交，再输入符号，避免符号被吞。
            flushPinyinBufferAsText();
            commitText(text);
            return;
        }
        commitText(text);
    }

    /**
     * 空格：拼音组合中只确认第一候选，不再额外插入空格；
     * 若首候选只消耗前缀，剩余拼音继续留在组合串中。没有候选时才原样提交并补空格。
     */
    private void handleSpace() {
        if (currentMode == KeyboardMode.PINYIN && pinyinBuffer.length() > 0) {
            if (!currentCandidates.isEmpty()) {
                selectCandidate(currentCandidates.get(0));
                return;
            }
            flushPinyinBufferAsText();
        }
        commitText(" ");
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd,
            int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                candidatesStart, candidatesEnd);
        if (newSelStart >= 0) {
            editorSelectionStart = newSelStart;
        }
        // 光标离开当前组合串（或组合串被系统清除）时丢弃本地拼音状态，避免串字。
        if (pinyinBuffer.length() == 0) {
            return;
        }
        if (candidatesStart < 0
                || newSelStart < candidatesStart || newSelStart > candidatesEnd
                || newSelEnd < candidatesStart || newSelEnd > candidatesEnd) {
            resetPinyinState();
            return;
        }
        pinyinComposingStart = candidatesStart;
        // 在输入框里点选组合串内的位置时，同步到本地光标。
        if (newSelStart == newSelEnd
                && candidatesEnd - candidatesStart == pinyinBuffer.length()) {
            int cursor = Math.max(0, Math.min(
                    newSelStart - candidatesStart, pinyinBuffer.length()));
            if (cursor != pinyinCursor) {
                pinyinCursor = cursor;
                if (topBar != null) {
                    topBar.setComposingCursor(
                            pinyinCursor, pinyinBuffer.length());
                }
            }
        }
    }

    /** 顶部工具栏下拉：先把未确认拼音原样上屏，再收起键盘。 */
    private void handleToolbarPullDown() {
        if (pinyinBuffer.length() > 0) {
            flushPinyinBufferAsText();
        }
        requestHideSelf(0);
    }

    private void handleDone() {
        if (currentMode == KeyboardMode.PINYIN && pinyinBuffer.length() > 0) {
            if (!currentCandidates.isEmpty()) {
                selectCandidate(currentCandidates.get(0));
            }
            flushPinyinBufferAsText();
        }
        submitEditorAction();
    }

    /**
     * 根据当前屏幕自动计算全部按键尺寸，不依赖任何用户设置。
     * 这是系统输入法的通行做法：把自适应内置成算法，而不是暴露一堆滑块。
     *
     * 派生链严格单向无环：
     *   屏幕高度 → 基准键高 → 间距 → 最终键高 → 圆角 / 字号 / 外边距
     * 每一级只依赖前一级，杜绝「间距依赖键高、键高又依赖间距」这类循环。
     */
    private void applyAutoMetrics(KeyboardStyle style) {
        float density = getResources().getDisplayMetrics().density;
        int screenHeightDp = Math.round(
                getResources().getDisplayMetrics().heightPixels / density);

        // ① 目标行高 = 屏幕高度 × 占比 / 4，夹在 [40, 52]dp。
        //    先确定行高，再由行高派生间距，避免用未截断的超大基准值算出过宽间距。
        int keyHeightDp = KeyboardPrefs.clamp(
                Math.round(screenHeightDp * MAX_KEYBOARD_SCREEN_FRACTION / 4f),
                MIN_KEY_HEIGHT_DP, MAX_KEY_HEIGHT_DP);
        style.keyHeightPx = dp(keyHeightDp);

        // ② 间距 = 最终键高 × 7%，夹在 [2, 4]dp。
        int spacingDp = KeyboardPrefs.clamp(
                Math.round(keyHeightDp * SPACING_TO_KEY_HEIGHT_RATIO),
                MIN_SPACING_DP, MAX_SPACING_DP);
        style.spacingPx = dp(spacingDp);

        // ③ 外边距 = 间距一半 + 2dp。
        int outerPaddingPx = style.spacingPx / 2 + dp(2);

        // ④ 圆角、字号、外边距全部从最终键高派生，天然随屏幕缩放。
        style.cornerPx = Math.min(
                Math.round(style.keyHeightPx * CORNER_TO_KEY_HEIGHT_RATIO), dp(MAX_CORNER_DP));
        style.digitTextPx = Math.round(style.keyHeightPx * 0.42f);
        style.letterTextPx = Math.round(style.keyHeightPx * 0.42f);
        style.actionTextPx = Math.round(style.keyHeightPx * 0.44f);
        style.iconTextPx = Math.round(style.keyHeightPx * 0.52f);
        style.enterTextPx = Math.round(style.keyHeightPx * 0.70f);
        style.labelTextPx = Math.round(style.keyHeightPx * 0.36f);
        style.hintTextPx = Math.round(style.keyHeightPx * 0.24f);
        style.outerPaddingPx = outerPaddingPx;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void setViewWidth(View view, int width) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp != null) {
            lp.width = width;
            view.setLayoutParams(lp);
        }
    }

    private boolean resolveDarkTheme() {
        int theme = prefs.getInt(KeyboardPrefs.KEY_THEME, KeyboardPrefs.DEFAULT_THEME);
        if (theme == KeyboardPrefs.THEME_DARK) {
            return true;
        }
        if (theme == KeyboardPrefs.THEME_LIGHT) {
            return false;
        }
        int uiMode = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyEditorAction(EditorInfo info) {
        int labelRes = R.string.action_done;
        if (info != null
                && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            switch (info.imeOptions & EditorInfo.IME_MASK_ACTION) {
                case EditorInfo.IME_ACTION_GO:
                    labelRes = R.string.action_go;
                    break;
                case EditorInfo.IME_ACTION_SEARCH:
                    labelRes = R.string.action_search;
                    break;
                case EditorInfo.IME_ACTION_NEXT:
                    labelRes = R.string.action_next;
                    break;
                case EditorInfo.IME_ACTION_SEND:
                    labelRes = R.string.action_send;
                    break;
                case EditorInfo.IME_ACTION_PREVIOUS:
                    labelRes = R.string.action_previous;
                    break;
                default:
                    labelRes = R.string.action_done;
                    break;
            }
        }
        // 默认完成/回车动作与参考图一致显示回车符号；搜索/发送等动作仍显示文案。
        CharSequence label = labelRes == R.string.action_done
                ? getString(R.string.key_enter) : getString(labelRes);
        if (doneButton != null
                && (lastDoneLabel == null || !label.equals(lastDoneLabel))) {
            lastDoneLabel = label;
            doneButton.setText(label);
            doneButton.setContentDescription(label);
            if (currentStyle != null) {
                styleDoneKey(doneButton, 1.5f);
            }
        }
    }

    @Override
    public void commitText(String text) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            ic.commitText(text, 1);
        }
    }

    @Override
    public void switchToLastTextMode() {
        setMode(lastTextMode(), false);
    }

    @Override
    public void showLettersPage() {
        if (symbolsShown) {
            symbolsShown = false;
            applyModeUi();
        }
    }

    @Override
    public void submitEditorAction() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info != null
                && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
            // 框架会执行 DONE / GO / SEARCH / NEXT / SEND / PREVIOUS 对应的编辑器动作。
            if (action != EditorInfo.IME_ACTION_NONE
                    && action != EditorInfo.IME_ACTION_UNSPECIFIED
                    && sendDefaultEditorAction(true)) {
                return;
            }
        }
        // 没有指定动作、要求不执行 action 或连接不可用时，回退为回车键。
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
    }

    /**
     * 优先删除光标前一个字符；连接不支持时退回 KEYCODE_DEL，
     * 并兼容存在选中文本或特殊输入框的情况。
     */
    @Override
    public boolean deleteBackward() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) {
            return false;
        }
        try {
            CharSequence selected = ic.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
                return true;
            }
            if (!ic.deleteSurroundingText(1, 0)) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
            }
            return true;
        } catch (RuntimeException e) {
            try {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
                return true;
            } catch (RuntimeException ignored) {
                // 输入连接已失效，忽略本次退格。
                return false;
            }
        }
    }
}
