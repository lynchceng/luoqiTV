package com.luoqi.mobile.util;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;

/**
 * 播放器画面轻点 / 双击识别器。
 * 与长按倍速、滑动进度、亮度音量等手势共存：只有未滑动、未长按、短按压才算一次轻点；
 * 双击命中时自动取消待执行的单击回调，避免单击与双击同时触发。
 */
public class MobileDoubleTapHelper {
    public interface Listener {
        void onSingleTap();

        void onDoubleTap();
    }

    private static final long DOUBLE_TAP_TIMEOUT_MS = 300L;
    private static final long MAX_TAP_DURATION_MS = 350L;
    private static final int MOVE_SLOP_DP = 8;
    private static final int DOUBLE_TAP_SLOP_DP = 48;

    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int moveSlopPx;
    private final int doubleTapSlopPx;

    private boolean downValid;
    private float downX;
    private float downY;
    private long downTime;
    private boolean movedTooFar;
    private boolean firstTapPending;
    private long firstTapTime;
    private float firstTapX;
    private float firstTapY;
    private Runnable pendingSingleTap;

    public MobileDoubleTapHelper(Context context, Listener listener) {
        this.listener = listener;
        this.moveSlopPx = MobileUi.dp(context, MOVE_SLOP_DP);
        this.doubleTapSlopPx = MobileUi.dp(context, DOUBLE_TAP_SLOP_DP);
    }

    public void onDown(MotionEvent ev, boolean enabled) {
        cancelPendingSingleTap();
        downValid = enabled;
        movedTooFar = false;
        downX = ev.getX();
        downY = ev.getY();
        downTime = System.currentTimeMillis();
    }

    public void onMove(MotionEvent ev) {
        if (!downValid) return;
        float dx = ev.getX() - downX;
        float dy = ev.getY() - downY;
        if (Math.abs(dx) > moveSlopPx || Math.abs(dy) > moveSlopPx) {
            movedTooFar = true;
            cancelPendingSingleTap();
        }
    }

    /** @return true 表示识别为双击，调用方可消费该事件 */
    public boolean onUp(MotionEvent ev, boolean allowTap) {
        if (!allowTap) {
            cancelPending();
            return false;
        }
        if (!downValid || movedTooFar) {
            downValid = false;
            return false;
        }
        downValid = false;
        long now = System.currentTimeMillis();
        if (now - downTime > MAX_TAP_DURATION_MS) {
            cancelPendingSingleTap();
            firstTapPending = false;
            return false;
        }
        float x = ev.getX();
        float y = ev.getY();
        if (firstTapPending && now - firstTapTime <= DOUBLE_TAP_TIMEOUT_MS
                && Math.abs(x - firstTapX) <= doubleTapSlopPx
                && Math.abs(y - firstTapY) <= doubleTapSlopPx) {
            cancelPendingSingleTap();
            firstTapPending = false;
            if (listener != null) listener.onDoubleTap();
            return true;
        }
        firstTapPending = true;
        firstTapTime = now;
        firstTapX = x;
        firstTapY = y;
        cancelPendingSingleTap();
        pendingSingleTap = new Runnable() {
            @Override
            public void run() {
                pendingSingleTap = null;
                firstTapPending = false;
                if (listener != null) listener.onSingleTap();
            }
        };
        handler.postDelayed(pendingSingleTap, DOUBLE_TAP_TIMEOUT_MS);
        return false;
    }

    /** 取消待判定的轻点/双击状态，用于 ACTION_CANCEL、手势被接管或页面销毁。 */
    public void cancelPending() {
        downValid = false;
        firstTapPending = false;
        cancelPendingSingleTap();
    }

    private void cancelPendingSingleTap() {
        if (pendingSingleTap != null) {
            handler.removeCallbacks(pendingSingleTap);
            pendingSingleTap = null;
        }
    }
}
