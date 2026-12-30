package com.example.randkb;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * 统一的行布局器：把一行等分为固定数量的「槽位」（slot），
 * 每个子 View 通过 {@link LayoutParams#span} 声明占几个槽。
 *
 * 度量规则全键盘唯一：
 *   槽宽 slotWidth = 可用宽度 / slotCount
 *   子 View 宽   = round(span * slotWidth) - gap
 *   子 View 左边 = paddingLeft + startSlot * slotWidth + gap / 2
 *
 * 因为间距 gap 恒定、与 span 无关，彻底消除了
 * 「LinearLayout weight + 每键 margin」造成的行间列漂移。
 * 字母行、符号行、底部功能行都用它，保证列网格完全对齐。
 */
final class KeyboardRowLayout extends ViewGroup {

    /** 每个子 View 声明占几个槽；支持小数槽（如 0.5、1.5）实现缩进与加宽键。 */
    static final class LayoutParams extends ViewGroup.LayoutParams {
        final float span;
        int startSlotX2; // 起始槽位 ×2，支持 0.5 槽精度，避免浮点误差

        LayoutParams(float span) {
            super(0, 0);
            this.span = span;
        }
    }

    private int slotCount;
    private int gapPx;
    private int rowHeightPx;
    private View gapTouchTarget;

    KeyboardRowLayout(Context context, int slotCount) {
        super(context);
        this.slotCount = slotCount;
    }

    /** 由外观刷新时注入统一度量：槽数、间距、行高。 */
    void configure(int slotCount, int gapPx, int rowHeightPx) {
        this.slotCount = slotCount;
        this.gapPx = gapPx;
        this.rowHeightPx = rowHeightPx;
        requestLayout();
    }

    /** 按添加顺序累加 span 得到起始槽，调用方只需按从左到右顺序 addView。 */
    void addSlot(View child, float span) {
        LayoutParams lp = new LayoutParams(span);
        int usedX2 = 0;
        for (int i = 0; i < getChildCount(); i++) {
            LayoutParams p = (LayoutParams) getChildAt(i).getLayoutParams();
            usedX2 += Math.round(p.span * 2f);
        }
        lp.startSlotX2 = usedX2;
        addView(child, lp);
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(1f);
    }

    @Override
    protected boolean checkLayoutParams(ViewGroup.LayoutParams p) {
        return p instanceof LayoutParams;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        // UNSPECIFIED 时 getSize 返回 0，用屏幕宽度作为后备，避免子键被压成 1px。
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            width = Math.max(getResources().getDisplayMetrics().widthPixels,
                    getSuggestedMinimumWidth());
        }
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        int height = rowHeightPx + getPaddingTop() + getPaddingBottom();

        float slotWidth = slotCount > 0 ? available / (float) slotCount : 0f;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            LayoutParams lp = (LayoutParams) child.getLayoutParams();
            int childWidth = Math.max(1, Math.round(lp.span * slotWidth) - gapPx);
            int childHeight = Math.max(1, rowHeightPx - gapPx);
            child.measure(
                    MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(width, resolveHeight(height, heightMeasureSpec));
    }

    private int resolveHeight(int desired, int heightMeasureSpec) {
        int mode = MeasureSpec.getMode(heightMeasureSpec);
        if (mode == MeasureSpec.EXACTLY) {
            return MeasureSpec.getSize(heightMeasureSpec);
        }
        if (mode == MeasureSpec.AT_MOST) {
            return Math.min(desired, MeasureSpec.getSize(heightMeasureSpec));
        }
        return desired;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int available = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        float slotWidth = slotCount > 0 ? available / (float) slotCount : 0f;
        float halfGap = gapPx / 2f;

        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            LayoutParams lp = (LayoutParams) child.getLayoutParams();
            float startSlot = lp.startSlotX2 / 2f;
            int x = getPaddingLeft() + Math.round(startSlot * slotWidth + halfGap);
            int y = getPaddingTop() + Math.round(halfGap);
            int w = child.getMeasuredWidth();
            int h = child.getMeasuredHeight();
            child.layout(x, y, x + w, y + h);
        }
    }

    /**
     * 按键之间的缝隙不属于任何子 View，原本落在缝隙里的触摸会被丢弃。
     * 这里把落在缝隙的 DOWN 分发给同一行里最近的可见按键，并让后续
     * MOVE/UP 继续发给该按键，使缝隙点击与正常按键点击行为一致。
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            gapTouchTarget = null;
            if (!isPointOnChild(event.getX(), event.getY())) {
                View nearest = findNearestVisibleChild(event.getX(), event.getY());
                if (nearest != null && dispatchToChild(nearest, event, true)) {
                    gapTouchTarget = nearest;
                    return true;
                }
            }
        } else if (gapTouchTarget != null) {
            View target = gapTouchTarget;
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                gapTouchTarget = null;
            }
            return dispatchToChild(target, event, false);
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean isPointOnChild(float x, float y) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != VISIBLE) {
                continue;
            }
            if (x >= child.getLeft() && x < child.getRight()
                    && y >= child.getTop() && y < child.getBottom()) {
                return true;
            }
        }
        return false;
    }

    /** 把事件坐标转到子 View 坐标系；DOWN 时把触点夹到子 View 内部，避免落在边界外。 */
    private boolean dispatchToChild(View child, MotionEvent event, boolean clampInside) {
        float x = event.getX();
        float y = event.getY();
        if (clampInside) {
            x = Math.max(child.getLeft() + 1, Math.min(x, child.getRight() - 1));
            y = Math.max(child.getTop() + 1, Math.min(y, child.getBottom() - 1));
        }
        MotionEvent ev = MotionEvent.obtain(event);
        ev.setLocation(x - child.getLeft(), y - child.getTop());
        boolean handled = child.dispatchTouchEvent(ev);
        ev.recycle();
        return handled;
    }

    /** 遍历可见子 View，按中心点距离取最近者。 */
    private View findNearestVisibleChild(float x, float y) {
        View best = null;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != VISIBLE) {
                continue;
            }
            float dx = x - (child.getLeft() + child.getWidth() / 2f);
            float dy = y - (child.getTop() + child.getHeight() / 2f);
            float dist = dx * dx + dy * dy;
            if (dist < bestDist) {
                bestDist = dist;
                best = child;
            }
        }
        return best;
    }
}
