package com.example.randkb;

import android.content.Context;
import android.graphics.Rect;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.widget.Button;

/**
 * 支持光学居中的按键（↻ / ⌫ / ↵ / ⇧ / ⇪ 等符号键）。
 * 主文字通过 TextView 的文本绘制链路输出，ReplacementSpan 负责按字形墨迹包围盒居中。
 */
final class HintKeyButton extends Button {

    private String label = "";
    private boolean opticalCenter;

    HintKeyButton(Context context) {
        super(context);
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        label = text == null ? "" : text.toString();
        super.setText(buildKeyText(), BufferType.SPANNABLE);
    }

    private CharSequence buildKeyText() {
        if (label.isEmpty() || !opticalCenter) {
            return label;
        }
        SpannableStringBuilder builder = new SpannableStringBuilder(label);
        builder.setSpan(new KeySpan(label), 0, builder.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return builder;
    }

    private void refreshText() {
        super.setText(buildKeyText(), BufferType.SPANNABLE);
    }

    /**
     * 开启后主文字按实际字形边界居中绘制，而不是按字体 em 框居中。
     * 用于「.」/「。」这类半角与全角字形位置不同的标点键，切换中英时视觉中心不变。
     */
    void setOpticalCenter(boolean enabled) {
        opticalCenter = enabled;
        if (getPaddingLeft() != 0 || getPaddingTop() != 0
                || getPaddingRight() != 0 || getPaddingBottom() != 0) {
            setPadding(0, 0, 0, 0);
        }
        refreshText();
        invalidate();
    }

    boolean isOpticalCenter() {
        return opticalCenter;
    }

    /**
     * 设置光学居中模式下的主文字。
     */
    void setOpticalText(String text, int color, float textSizePx) {
        setTextColor(color);
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx);
        if (getPaddingLeft() != 0 || getPaddingTop() != 0
                || getPaddingRight() != 0 || getPaddingBottom() != 0) {
            setPadding(0, 0, 0, 0);
        }
        setText(text == null ? "" : text);
        invalidate();
    }

    /** 主文字由 TextView 文本链路绘制（光学居中或普通绘制）。 */
    private final class KeySpan extends ReplacementSpan {
        private final String label;
        private final Rect bounds = new Rect();

        KeySpan(String label) {
            this.label = label;
        }

        private void measureInk(android.graphics.Paint paint) {
            bounds.setEmpty();
            paint.getTextBounds(label, 0, label.length(), bounds);
            if (bounds.width() <= 0 || bounds.height() <= 0) {
                // 零宽/空白字形退回到 advance 宽，保证仍有可绘制范围。
                int width = Math.max(1, Math.round(paint.measureText(label)));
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
        public int getSize(android.graphics.Paint paint, CharSequence text, int start, int end,
                           android.graphics.Paint.FontMetricsInt fm) {
            measureInk(paint);
            if (fm != null) {
                // 行高等于墨迹高度，TextView 再按重力把这一行垂直居中。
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
        public void draw(android.graphics.Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, android.graphics.Paint paint) {
            android.graphics.Paint.Align oldAlign = paint.getTextAlign();
            paint.setTextAlign(android.graphics.Paint.Align.LEFT);
            measureInk(paint);
            // 墨迹中心对齐行的垂直中心，不再依赖基线和字体行盒。
            float drawY = (top + bottom) / 2f
                    - (bounds.top + bounds.bottom) / 2f;
            canvas.drawText(label, x - bounds.left, drawY, paint);
            paint.setTextAlign(oldAlign);
        }
    }
}
