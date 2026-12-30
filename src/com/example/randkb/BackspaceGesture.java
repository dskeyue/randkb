package com.example.randkb;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * 退格按钮的触摸处理：点按删除一次，按住超过系统长按阈值后每 70ms 删除一次，
 * 松手或移出按钮后停止，长按不再补发一次普通点击。
 */
final class BackspaceGesture implements View.OnTouchListener {
    private static final long REPEAT_DELAY_MS = 70L;
    /** 长按连删时震动的最小间隔，避免每 70ms 连震。 */
    private static final long VIBRATE_INTERVAL_MS = 150L;

    interface Callback {
        boolean deleteOnce();

        boolean shouldVibrate();
    }

    private final View view;
    private final Callback callback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int longPressTimeout;

    private boolean repeating;
    private boolean longPressTriggered;
    private boolean cancelled;
    private long lastVibrateUptime;

    private final Runnable repeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (!repeating) {
                return;
            }
            if (!performDelete()) {
                repeating = false;
                return;
            }
            handler.postDelayed(this, REPEAT_DELAY_MS);
        }
    };

    private final Runnable longPressStarter = new Runnable() {
        @Override
        public void run() {
            if (cancelled) {
                return;
            }
            longPressTriggered = true;
            repeating = true;
            if (performDelete()) {
                handler.postDelayed(repeatRunnable, REPEAT_DELAY_MS);
            } else {
                repeating = false;
            }
        }
    };

    BackspaceGesture(View view, Callback callback) {
        this.view = view;
        this.callback = callback;
        this.longPressTimeout = ViewConfiguration.get(view.getContext()).getLongPressTimeout();
    }

    @Override
    public boolean onTouch(View v, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancel();
                cancelled = false;
                longPressTriggered = false;
                lastVibrateUptime = 0L;
                v.setPressed(true);
                handler.postDelayed(longPressStarter, longPressTimeout);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!cancelled) {
                    float slop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
                    float x = event.getX();
                    float y = event.getY();
                    if (x < -slop || x > v.getWidth() + slop
                            || y < -slop || y > v.getHeight() + slop) {
                        cancelled = true;
                        cancel();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                boolean wasLongPress = longPressTriggered;
                boolean wasCancelled = cancelled;
                cancel();
                if (!wasLongPress && !wasCancelled) {
                    v.performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancel();
                return true;
            default:
                return true;
        }
    }

    void cancel() {
        handler.removeCallbacks(longPressStarter);
        handler.removeCallbacks(repeatRunnable);
        repeating = false;
        view.setPressed(false);
    }

    private boolean performDelete() {
        long now = SystemClock.uptimeMillis();
        if (callback.shouldVibrate()
                && now - lastVibrateUptime >= VIBRATE_INTERVAL_MS) {
            lastVibrateUptime = now;
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        view.playSoundEffect(SoundEffectConstants.CLICK);
        return callback.deleteOnce();
    }
}
