package com.luoqi.mobile.util;

import android.app.Activity;
import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import com.github.tvbox.osc.player.MyVideoView;

/**
 * 手机端单 Activity 全屏播放器统一手势控制器（点播与直播共用，仅用于 ui-mobile）。
 * 直接绑定到共享的 MyVideoView 上，避免预览态触摸监听或父容器点击拦截导致控制栏无法显隐。
 * 点播：单击切换控件、双击暂停/播放、长按 3 倍速、左右滑拖动进度、左半屏亮度/右半屏音量；
 * 直播：单击切换控件、双击暂停/播放、左半屏亮度/右半屏音量。
 */
public final class MobilePlayerGestures {
    public interface Listener {
        void onSingleTap();

        void onDoubleTap();

        /** 控制栏锁定或弹层打开时返回 true，暂停所有画面手势。 */
        boolean blocked();

        /** 点播当前时长（毫秒），<=0 时从播放器读取。 */
        long durationMs();

        /** 手势拖动 seek 完成后回调，供宿主同步进度/弹幕。 */
        void onSeekFinished(long targetMs);
    }

    private static final long LONG_PRESS_SPEED_DELAY = 350L;
    private static final float FAST_SPEED = 3.0f;
    private static final int SWIPE_SLOP_DP = 12;
    /** 横向滑过整个画面宽度对应的进度跨度占当前影片时长的比例（按实际时长自适应，滑动更丝滑）。 */
    private static final float SWIPE_FULL_WIDTH_RATIO = 0.4f;
    private static final long SWIPE_FULL_WIDTH_MIN_MS = 45000L;
    private static final long SWIPE_FULL_WIDTH_MAX_MS = 900000L;
    private static final long LIVE_SEEK_INTERVAL_MS = 180L;

    private final Activity activity;
    private final MyVideoView videoView;
    private final TextView tipView;
    private final boolean vodMode;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MobileDoubleTapHelper doubleTapHelper;

    private float startX;
    private float startY;
    private boolean longPressStarted;
    private boolean swiping;
    private boolean vertical;
    private boolean suppressTap;
    private float speedBeforeLongPress = 1.0f;
    private long seekBasePos;
    private long seekTarget;
    private long lastLiveSeekTime;
    private long lastLiveSeekTarget = -1L;
    private boolean seekMoved;
    private boolean brightnessGesture;
    private float startBrightness;
    private int startVolume;
    private AudioManager audioManager;
    private boolean attached;

    private final Runnable hideTip = new Runnable() {
        @Override
        public void run() {
            if (tipView != null) tipView.setVisibility(View.GONE);
        }
    };

    private final Runnable longPressSpeed = new Runnable() {
        @Override
        public void run() {
            if (!attached || videoView == null || !videoView.isPlaying()) return;
            if (listener != null && listener.blocked()) return;
            longPressStarted = true;
            suppressTap = true;
            try {
                speedBeforeLongPress = videoView.getSpeed();
                videoView.setSpeed(FAST_SPEED);
            } catch (Throwable ignored) {
            }
            showLongPressTip();
            handler.removeCallbacks(longPressTip);
            handler.postDelayed(longPressTip, 400L);
        }
    };

    private final Runnable longPressTip = new Runnable() {
        @Override
        public void run() {
            if (!attached || !longPressStarted) return;
            showLongPressTip();
            handler.postDelayed(this, 400L);
        }
    };

    public MobilePlayerGestures(Activity activity, MyVideoView videoView, TextView tipView,
                                boolean vodMode, Listener listener) {
        this.activity = activity;
        this.videoView = videoView;
        this.tipView = tipView;
        this.vodMode = vodMode;
        this.listener = listener;
        this.doubleTapHelper = new MobileDoubleTapHelper(activity, new MobileDoubleTapHelper.Listener() {
            @Override
            public void onSingleTap() {
                if (listener != null) listener.onSingleTap();
            }

            @Override
            public void onDoubleTap() {
                if (listener != null) listener.onDoubleTap();
            }
        });
    }

    public void attach() {
        if (videoView == null) return;
        // 即使已处于 attached 状态也要重新挂上监听：宿主在 onResume / 弹窗关闭后
        // 可能把播放器的 OnTouchListener 清空（如详情页全屏恢复时清除预览手势），
        // 若此处因 attached=true 直接返回，全屏单击/双击/滑动会永久失效。
        attached = true;
        videoView.setOnTouchListener(touchListener);
    }

    public void detach() {
        attached = false;
        restoreSpeedAfterLongPress();
        doubleTapHelper.cancelPending();
        handler.removeCallbacks(longPressSpeed);
        handler.removeCallbacks(longPressTip);
        handler.removeCallbacks(hideTip);
        if (videoView != null) videoView.setOnTouchListener(null);
        if (tipView != null) tipView.setVisibility(View.GONE);
    }

    private final View.OnTouchListener touchListener = new View.OnTouchListener() {
        @Override
        public boolean onTouch(View v, MotionEvent ev) {
            if (!attached || videoView == null) return false;
            if (listener != null && listener.blocked()) {
                doubleTapHelper.cancelPending();
                return false;
            }
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = ev.getX();
                    startY = ev.getY();
                    longPressStarted = false;
                    swiping = false;
                    vertical = false;
                    suppressTap = false;
                    seekMoved = false;
                    doubleTapHelper.onDown(ev, true);
                    handler.removeCallbacks(longPressSpeed);
                    handler.removeCallbacks(longPressTip);
                    handler.removeCallbacks(hideTip);
                    if (vodMode && videoView.isPlaying()) {
                        handler.postDelayed(longPressSpeed, LONG_PRESS_SPEED_DELAY);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    doubleTapHelper.onMove(ev);
                    float dx = ev.getX() - startX;
                    float dy = ev.getY() - startY;
                    int slop = MobileUi.dp(activity, SWIPE_SLOP_DP);
                    if (!swiping && !vertical) {
                        if (vodMode && Math.abs(dx) > slop && Math.abs(dx) >= Math.abs(dy)) {
                            cancelLongPress();
                            swiping = true;
                            suppressTap = true;
                            seekBasePos = videoView.getCurrentPosition();
                            seekTarget = seekBasePos;
                            lastLiveSeekTarget = -1L;
                            lastLiveSeekTime = 0L;
                            seekMoved = false;
                        } else if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                            cancelLongPress();
                            vertical = true;
                            suppressTap = true;
                            int w = widthOrDefault();
                            brightnessGesture = ev.getX() < w / 2f;
                            if (brightnessGesture) {
                                startBrightness = currentWindowBrightness();
                            } else {
                                audioManager = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
                                startVolume = audioManager != null
                                        ? audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
                            }
                        }
                    }
                    if (swiping) {
                        long dur = durationMs();
                        if (dur > 0) {
                            float ratio = dx / (float) widthOrDefault();
                            long span = Math.max(Math.min(dur, SWIPE_FULL_WIDTH_MIN_MS),
                                    Math.min(SWIPE_FULL_WIDTH_MAX_MS, (long) (dur * SWIPE_FULL_WIDTH_RATIO)));
                            long target = Math.max(0, Math.min(
                                    seekBasePos + (long) (ratio * span), dur));
                            if (target != seekTarget) {
                                seekTarget = target;
                                seekMoved = true;
                                // 拖动过程中按节奏实时预览画面，松手再精确 seek 一次，手感更顺滑
                                long now = System.currentTimeMillis();
                                if (now - lastLiveSeekTime >= LIVE_SEEK_INTERVAL_MS
                                        && (lastLiveSeekTarget < 0 || Math.abs(target - lastLiveSeekTarget) >= 1500L)) {
                                    try {
                                        videoView.seekTo(target);
                                        lastLiveSeekTime = now;
                                        lastLiveSeekTarget = target;
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                            showSeekTip(target, dur);
                        }
                        return true;
                    }
                    if (vertical) {
                        float ratio = -dy / (float) heightOrDefault();
                        if (brightnessGesture) {
                            float value = Math.max(0.01f, Math.min(1f, startBrightness + ratio));
                            setWindowBrightness(value);
                            showLevelTip(true, Math.round(value * 100));
                        } else if (audioManager != null) {
                            int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                            int value = Math.max(0, Math.min(max, Math.round(startVolume + ratio * max)));
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
                            showLevelTip(false, max > 0 ? Math.round(value * 100f / max) : 0);
                        }
                        return true;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    handler.removeCallbacks(longPressSpeed);
                    handler.removeCallbacks(longPressTip);
                    if (longPressStarted || swiping || vertical || suppressTap) {
                        doubleTapHelper.cancelPending();
                    } else {
                        doubleTapHelper.onUp(ev, true);
                    }
                    if (longPressStarted) restoreSpeedAfterLongPress();
                    if (swiping) {
                        swiping = false;
                        if (seekMoved) {
                            videoView.seekTo(seekTarget);
                            if (listener != null) listener.onSeekFinished(seekTarget);
                            long dur = durationMs();
                            showSeekTip(seekTarget, dur > 0 ? dur : videoView.getDuration());
                            handler.postDelayed(hideTip, 600L);
                            suppressTap = true;
                            return true;
                        }
                    }
                    vertical = false;
                    if (tipView != null) tipView.setVisibility(View.GONE);
                    return suppressTap;
                case MotionEvent.ACTION_CANCEL:
                    doubleTapHelper.cancelPending();
                    cancelLongPress();
                    swiping = false;
                    vertical = false;
                    seekMoved = false;
                    if (tipView != null) tipView.setVisibility(View.GONE);
                    return true;
                default:
                    return false;
            }
        }
    };

    private long durationMs() {
        long d = listener == null ? 0L : listener.durationMs();
        if (d <= 0L && videoView != null) d = videoView.getDuration();
        return Math.max(0L, d);
    }

    private int widthOrDefault() {
        int w = videoView != null ? videoView.getWidth() : 0;
        if (w <= 0) w = activity.getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, w);
    }

    private int heightOrDefault() {
        int h = videoView != null ? videoView.getHeight() : 0;
        if (h <= 0) h = activity.getResources().getDisplayMetrics().heightPixels;
        return Math.max(1, h);
    }

    private float currentWindowBrightness() {
        try {
            WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
            float b = lp.screenBrightness;
            if (b > 0f) return Math.min(1f, b);
            int sys = 128;
            try {
                sys = android.provider.Settings.System.getInt(activity.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS);
            } catch (Throwable ignored) {
            }
            return Math.max(0.05f, Math.min(1f, sys / 255f));
        } catch (Throwable ignored) {
            return 0.5f;
        }
    }

    private void setWindowBrightness(float value) {
        try {
            WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
            lp.screenBrightness = Math.max(0.01f, Math.min(1f, value));
            activity.getWindow().setAttributes(lp);
        } catch (Throwable ignored) {
        }
    }

    private void cancelLongPress() {
        handler.removeCallbacks(longPressSpeed);
        if (longPressStarted) restoreSpeedAfterLongPress();
    }

    private void restoreSpeedAfterLongPress() {
        longPressStarted = false;
        handler.removeCallbacks(longPressTip);
        if (!vodMode || videoView == null) return;
        try {
            videoView.setSpeed(speedBeforeLongPress);
        } catch (Throwable ignored) {
        }
    }

    private void showLongPressTip() {
        if (tipView == null || videoView == null) return;
        long pos = Math.max(0L, videoView.getCurrentPosition());
        long dur = durationMs();
        String text = "当前3倍速播放中 " + MobileUi.formatTime(pos) + "/" + MobileUi.formatTime(dur);
        tipView.setText(text);
        tipView.setVisibility(View.VISIBLE);
    }

    private void showSeekTip(long target, long dur) {
        if (tipView == null) return;
        long delta = target - seekBasePos;
        StringBuilder sb = new StringBuilder();
        if (delta != 0L) {
            sb.append(delta > 0 ? "快进 " : "快退 ")
                    .append(MobileUi.formatTime(Math.abs(delta)))
                    .append("  ");
        }
        sb.append(MobileUi.formatTime(target)).append("/").append(MobileUi.formatTime(dur));
        tipView.setText(sb.toString());
        tipView.setVisibility(View.VISIBLE);
    }

    private void showLevelTip(boolean brightness, int percent) {
        if (tipView == null) return;
        tipView.setText((brightness ? "亮度 " : "音量 ") + Math.max(0, Math.min(100, percent)) + "%");
        tipView.setVisibility(View.VISIBLE);
    }
}
