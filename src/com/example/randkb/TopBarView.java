package com.example.randkb;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 键盘顶部全局栏：既是拼音候选栏，也是工具栏。
 * 拼音有组合输入时显示候选词；没有输入时显示工具（当前为下拉收起键盘提示）。
 * 整栏支持向下滑动收起键盘，同时保留候选词点击与横向滑动。
 */
final class TopBarView extends FrameLayout {

    interface Listener {
        void onCandidateSelected(Candidate candidate);

        boolean onCursorMove(int delta);

        void onPullDown();
    }

    private static final int MAX_CANDIDATE_BUTTONS = 40;

    private final Context context;
    private final Listener listener;
    private final LinearLayout bar;
    private final FrameLayout candidateFrame;
    private final HorizontalScrollView candidateScroll;
    private final LinearLayout candidateRow;
    private final TextView hintView;
    private final Button cursorLeftButton;
    private final Button cursorRightButton;
    private final List<Button> candidateButtons = new ArrayList<>();
    private final List<BackspaceGesture> cursorGestures = new ArrayList<>();

    private List<Candidate> candidates = Collections.emptyList();
    private boolean hasInput;
    private KeyboardStyle style;

    private final int touchSlop;
    private final int pullThresholdPx;
    private float downX;
    private float downY;
    private boolean pulling;

    TopBarView(Context context, Listener listener) {
        super(context);
        this.context = context;
        this.listener = listener;
        // 工具状态没有子 View 消费触摸，整栏可点击才能持续收到 MOVE/UP。
        setClickable(true);
        setFocusable(false);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        pullThresholdPx = Math.max(touchSlop * 2, dp(24));

        bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        addView(bar, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        candidateFrame = new FrameLayout(context);
        candidateScroll = new HorizontalScrollView(context);
        candidateScroll.setHorizontalScrollBarEnabled(false);
        candidateScroll.setFillViewport(true);
        candidateRow = new LinearLayout(context);
        candidateRow.setOrientation(LinearLayout.HORIZONTAL);
        candidateRow.setGravity(Gravity.CENTER_VERTICAL);
        candidateScroll.addView(candidateRow, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        candidateFrame.addView(candidateScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        hintView = new TextView(context);
        hintView.setGravity(Gravity.CENTER);
        hintView.setSingleLine(true);
        hintView.setVisibility(VISIBLE);
        candidateFrame.addView(hintView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        cursorLeftButton = createCursorButton("◀",
                R.string.pinyin_cursor_left, -1);
        cursorRightButton = createCursorButton("▶",
                R.string.pinyin_cursor_right, 1);
        bar.addView(cursorLeftButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT));
        bar.addView(candidateFrame, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        bar.addView(cursorRightButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT));

        rebuildCandidates();
    }

    /**
     * 竖向拖拽由整栏接管；候选点击与横向滑动仍交给子 View。
     * 向下拖动超过阈值后松手触发收起键盘。
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            pulling = false;
            return super.dispatchTouchEvent(event);
        }
        if (!pulling && action == MotionEvent.ACTION_MOVE) {
            float dy = event.getY() - downY;
            float dx = event.getX() - downX;
            if (dy > touchSlop && Math.abs(dy) > Math.abs(dx)) {
                pulling = true;
                // 取消子 View 的按下/点击，避免下拉时误选候选。
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                setAlpha(0.7f);
            }
        }
        if (pulling) {
            if (action == MotionEvent.ACTION_UP) {
                float dy = event.getY() - downY;
                pulling = false;
                setAlpha(1f);
                if (dy >= pullThresholdPx) {
                    listener.onPullDown();
                }
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                pulling = false;
                setAlpha(1f);
                return true;
            }
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    void applyAppearance(KeyboardStyle newStyle) {
        style = newStyle;
        int height = Math.round(style.keyHeightPx * 0.9f);
        ViewGroup.LayoutParams params = getLayoutParams();
        if (params == null) {
            params = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, height);
        } else {
            params.height = height;
        }
        setLayoutParams(params);

        int cursorWidth = Math.max(Math.round(style.keyHeightPx * 0.9f), dp(36));
        for (Button button : new Button[]{cursorLeftButton, cursorRightButton}) {
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) button.getLayoutParams();
            lp.width = cursorWidth;
            lp.height = LinearLayout.LayoutParams.MATCH_PARENT;
            button.setLayoutParams(lp);
        }
        candidateRow.setPadding(style.outerPaddingPx, 0, style.outerPaddingPx, 0);
        hintView.setTextColor(style.hintText);
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_PX, style.labelTextPx);
        styleCandidateButtons();
        styleCursorButtons();
    }

    void setCandidates(List<Candidate> newCandidates, boolean inputActive) {
        // 引擎返回的候选列表（可能来自缓存）只读共享，这里不复制。
        candidates = newCandidates == null
                ? Collections.<Candidate>emptyList() : newCandidates;
        hasInput = inputActive;
        // 新候选列表重新从第一个候选开始展示。
        candidateScroll.scrollTo(0, 0);
        rebuildCandidates();
    }

    /**
     * 更新组合串光标位置；短拼音不显示定位按钮以腾出候选词空间，
     * 组合串达到 3 个字符或光标不在末尾（用户主动定位到中间）时才显示。
     */
    void setComposingCursor(int cursor, int length) {
        boolean cursorMoved = cursor >= 0 && cursor < length;
        boolean show = length >= 3 || (length > 0 && cursorMoved);
        int visibility = show ? View.VISIBLE : View.GONE;
        cursorLeftButton.setVisibility(visibility);
        cursorRightButton.setVisibility(visibility);
        if (!show) {
            return;
        }
        boolean canLeft = cursor > 0;
        boolean canRight = cursor < length;
        cursorLeftButton.setAlpha(canLeft ? 1f : 0.3f);
        cursorRightButton.setAlpha(canRight ? 1f : 0.3f);
    }

    private void rebuildCandidates() {
        int count = Math.min(candidates.size(), MAX_CANDIDATE_BUTTONS);

        if (count == 0) {
            for (Button button : candidateButtons) {
                button.setVisibility(View.GONE);
            }
            // 没有输入时这一栏是工具栏，显示当前唯一工具（下拉收起键盘）。
            hintView.setText(hasInput
                    ? context.getString(R.string.pinyin_no_candidate)
                    : context.getString(R.string.toolbar_pull_hint));
            hintView.setVisibility(View.VISIBLE);
            candidateScroll.setVisibility(View.GONE);
            return;
        }

        hintView.setVisibility(View.GONE);
        candidateScroll.setVisibility(View.VISIBLE);
        boolean created = false;
        for (int i = 0; i < count; i++) {
            Candidate candidate = candidates.get(i);
            Button button;
            if (i < candidateButtons.size()) {
                // 复用候选按钮，避免每次按键都 removeAllViews + new Button。
                button = candidateButtons.get(i);
            } else {
                button = createCandidateButton();
                candidateButtons.add(button);
                candidateRow.addView(button);
                created = true;
            }
            button.setTag(candidate);
            button.setText(candidate.text);
            button.setContentDescription(candidate.text);
            if (style != null) {
                button.setTextColor(i == 0 ? style.accent : style.keyText);
            }
            button.setVisibility(View.VISIBLE);
        }
        for (int i = count; i < candidateButtons.size(); i++) {
            candidateButtons.get(i).setVisibility(View.GONE);
        }
        if (created) {
            styleCandidateButtons();
        }
    }

    private Button createCandidateButton() {
        Button button = KeyButtonFactory.create(context);
        button.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT));
        button.setOnClickListener(v -> {
            Candidate candidate = (Candidate) v.getTag();
            if (candidate == null) {
                return;
            }
            if (style != null && style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            listener.onCandidateSelected(candidate);
        });
        return button;
    }

    private Button createCursorButton(String glyph, int descRes, final int delta) {
        final Button button = KeyButtonFactory.createGlyphButton(context);
        button.setText(glyph);
        button.setContentDescription(context.getString(descRes));
        button.setVisibility(View.GONE);
        button.setLongClickable(false);
        button.setOnClickListener(v -> {
            if (style != null && style.vibrateEnglish) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
            listener.onCursorMove(delta);
        });
        BackspaceGesture gesture = new BackspaceGesture(button,
                new BackspaceGesture.Callback() {
                    @Override
                    public boolean deleteOnce() {
                        return listener.onCursorMove(delta);
                    }

                    @Override
                    public boolean shouldVibrate() {
                        return style != null && style.vibrateEnglish;
                    }
                });
        button.setOnTouchListener(gesture);
        cursorGestures.add(gesture);
        return button;
    }

    private void styleCandidateButtons() {
        if (style == null) {
            return;
        }
        for (int i = 0; i < candidateButtons.size(); i++) {
            Button button = candidateButtons.get(i);
            button.setTextColor(i == 0 ? style.accent : style.keyText);
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    style.letterTextPx);
            button.setBackground(KeyboardStyle.roundedBackground(
                    android.graphics.Color.TRANSPARENT, style.keyPressed,
                    style.cornerPx));
            button.setSoundEffectsEnabled(style.soundEnabled);
            button.setPadding(dp(8), 0, dp(8), 0);
        }
    }

    private void styleCursorButtons() {
        if (style == null) {
            return;
        }
        for (Button button : new Button[]{cursorLeftButton, cursorRightButton}) {
            KeyButtonFactory.applyBase(button, style,
                    android.graphics.Color.TRANSPARENT, style.keyPressed,
                    style.accent, style.iconTextPx);
        }
    }

    void stopRepeat() {
        for (BackspaceGesture gesture : cursorGestures) {
            gesture.cancel();
        }
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
