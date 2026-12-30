package com.example.randkb;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 带右上角上标的按键。
 *
 * 主文字与上标分别用两个普通 TextView 叠放：上标是真正参与测量的子视图，
 * 不依赖自定义 onDraw 或 ReplacementSpan 在行盒里硬算位置，确保各 ROM 上都能显示。
 * 主文字为光学居中的标点/符号时，仍由 ReplacementSpan 按字形墨迹包围盒居中。
 */
final class HintKeyView extends FrameLayout {

    private final TextView labelView;
    private final TextView hintView;
    private String labelText = "";
    private boolean opticalCenter;
    private boolean hintEnabled;
    private final int swipeThresholdPx;
    private final int longPressTimeout;
    private float touchDownX;
    private float touchDownY;
    private boolean swipeUpTriggered;

    HintKeyView(Context context) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
        int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        swipeThresholdPx = Math.max(touchSlop, dp(10));
        longPressTimeout = ViewConfiguration.get(context).getLongPressTimeout();

        labelView = new TextView(context);
        labelView.setGravity(Gravity.CENTER);
        labelView.setIncludeFontPadding(false);
        labelView.setSingleLine(true);
        labelView.setPadding(0, 0, 0, 0);
        labelView.setClickable(false);
        labelView.setFocusable(false);
        labelView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(labelView, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        hintView = new TextView(context);
        hintView.setIncludeFontPadding(false);
        hintView.setSingleLine(true);
        hintView.setGravity(Gravity.TOP | Gravity.START);
        hintView.setPadding(0, 0, 0, 0);
        hintView.setClickable(false);
        hintView.setFocusable(false);
        hintView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hintView.setVisibility(GONE);
        LayoutParams hintParams = new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        hintParams.gravity = Gravity.TOP | Gravity.END;
        hintParams.rightMargin = dp(2);
        hintParams.topMargin = dp(1);
        addView(hintView, hintParams);
    }

    /** 设置主文字。 */
    void setText(CharSequence text) {
        labelText = text == null ? "" : text.toString();
        refreshLabel();
    }

    CharSequence getText() {
        return labelText;
    }

    void setTextColor(int color) {
        labelView.setTextColor(color);
    }

    void setTextSize(int unit, float size) {
        labelView.setTextSize(unit, size);
    }

    float getTextSize() {
        return labelView.getTextSize();
    }

    TextPaint getPaint() {
        return labelView.getPaint();
    }

    /** 设置上标字符；传 null 表示不显示。 */
    void setHint(String hint, int color, int textSizePx) {
        hintEnabled = hint != null && !hint.isEmpty();
        if (!hintEnabled) {
            hintView.setText("");
            hintView.setVisibility(GONE);
            return;
        }
        hintView.setText(hint);
        hintView.setTextColor(color);
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx);
        hintView.setVisibility(VISIBLE);
        hintView.bringToFront();
    }

    /**
     * 带右上角上标的按键支持从键面向上滑直接输入上标字符：
     * 手指上移超过阈值时立即触发长按动作（各视图已把上标输入接在长按上），
     * 并取消本次长按与点击，避免重复输入。长按输入本身保持不变。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (swipeUpTriggered) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                swipeUpTriggered = false;
            }
            return true;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDownX = event.getX();
                touchDownY = event.getY();
                return super.onTouchEvent(event);
            case MotionEvent.ACTION_MOVE:
                if (hintEnabled) {
                    float dx = Math.abs(event.getX() - touchDownX);
                    float dy = touchDownY - event.getY();
                    if (dy > swipeThresholdPx && dy > dx
                            && event.getEventTime() - event.getDownTime() < longPressTimeout) {
                        swipeUpTriggered = true;
                        cancelLongPress();
                        setPressed(false);
                        performLongClick();
                        return true;
                    }
                }
                return super.onTouchEvent(event);
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                return super.onTouchEvent(event);
            default:
                return super.onTouchEvent(event);
        }
    }

    /**
     * 开启后主文字按实际字形边界居中绘制，而不是按字体 em 框居中。
     * 用于「.」/「。」这类半角与全角字形位置不同的标点键，切换中英时视觉中心不变。
     */
    void setOpticalCenter(boolean enabled) {
        opticalCenter = enabled;
        refreshLabel();
        invalidate();
    }

    boolean isOpticalCenter() {
        return opticalCenter;
    }

    void setOpticalText(String text, int color, float textSizePx) {
        labelText = text == null ? "" : text;
        labelView.setTextColor(color);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx);
        refreshLabel();
        invalidate();
    }

    private void refreshLabel() {
        if (labelText.isEmpty()) {
            labelView.setText("");
            return;
        }
        if (!opticalCenter) {
            labelView.setText(labelText);
            return;
        }
        SpannableStringBuilder builder = new SpannableStringBuilder(labelText);
        builder.setSpan(new KeySpan(labelText), 0, builder.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        labelView.setText(builder);
    }

    /** 光学居中时使用：按字形墨迹包围盒参与排版并居中。 */
    private final class KeySpan extends ReplacementSpan {
        private final String text;
        private final Rect bounds = new Rect();

        KeySpan(String text) {
            this.text = text;
        }

        private void measureInk(Paint paint) {
            bounds.setEmpty();
            paint.getTextBounds(text, 0, text.length(), bounds);
            if (bounds.width() <= 0 || bounds.height() <= 0) {
                int width = Math.max(1, Math.round(paint.measureText(text)));
                int top = bounds.top;
                int bottom = bounds.bottom;
                if (bottom <= top) {
                    top = -Math.max(1, Math.round(paint.getTextSize() * 0.8f));
                    bottom = 0;
                }
                bounds.set(0, top, width, bottom);
            }
        }

        @Override
        public int getSize(Paint paint, CharSequence source, int start, int end,
                           Paint.FontMetricsInt fm) {
            measureInk(paint);
            if (fm != null) {
                int height = Math.max(1, bounds.height());
                int ascent = -((height + 1) / 2);
                int descent = height + ascent;
                fm.ascent = ascent;
                fm.descent = descent;
                fm.top = ascent;
                fm.bottom = descent;
                fm.leading = 0;
            }
            return Math.max(1, bounds.width());
        }

        @Override
        public void draw(android.graphics.Canvas canvas, CharSequence source,
                         int start, int end, float x, int top, int y, int bottom,
                         Paint paint) {
            Paint.Align oldAlign = paint.getTextAlign();
            paint.setTextAlign(Paint.Align.LEFT);
            measureInk(paint);
            float drawY = (top + bottom) / 2f
                    - (bounds.top + bounds.bottom) / 2f;
            canvas.drawText(text, x - bounds.left, drawY, paint);
            paint.setTextAlign(oldAlign);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
