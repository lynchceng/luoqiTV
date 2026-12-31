package com.luoqi.mobile.util;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.TranslateAnimation;

import com.luoqi.mobile.R;

import java.util.WeakHashMap;

/**
 * 手机端播放器动效：参考 CatTV 的 120ms 控件淡入淡出/滑入滑出、0.9f 按压缩放，
 * 以及横竖屏切换时的轻微缩放旋转过渡，缓解全屏进出的生硬感。仅用于 ui-mobile。
 */
public final class MobilePlayerAnim {
    private static final long CONTROLS_ANIM_MS = 120L;
    private static final float PRESS_SCALE = 0.9f;
    private static final WeakHashMap<View, Runnable> PENDING_HIDE = new WeakHashMap<View, Runnable>();

    private MobilePlayerAnim() {
    }

    /** 进入/退出全屏 Activity 时调用，提供横竖转动的连续过渡。 */
    public static void applyFullscreenTransition(Activity activity) {
        if (activity == null) return;
        activity.overridePendingTransition(R.anim.mobile_fullscreen_enter, R.anim.mobile_fullscreen_exit);
    }

    /** 控制栏显隐：120ms 淡入淡出 + 8dp 轻微上下滑入滑出。 */
    public static void setControlsVisible(final View view, boolean show, boolean fromTop) {
        if (view == null) return;
        view.clearAnimation();
        Runnable pending = PENDING_HIDE.remove(view);
        if (pending != null) view.removeCallbacks(pending);
        float slide = MobileUi.dp(view.getContext(), 8);
        float delta = fromTop ? -slide : slide;
        AnimationSet set = new AnimationSet(true);
        if (show) {
            view.setVisibility(View.VISIBLE);
            AlphaAnimation alpha = new AlphaAnimation(0f, 1f);
            TranslateAnimation trans = new TranslateAnimation(0, 0, delta, 0);
            set.addAnimation(alpha);
            set.addAnimation(trans);
            set.setInterpolator(new DecelerateInterpolator());
            set.setDuration(CONTROLS_ANIM_MS);
            view.startAnimation(set);
        } else {
            AlphaAnimation alpha = new AlphaAnimation(1f, 0f);
            TranslateAnimation trans = new TranslateAnimation(0, 0, 0, delta);
            set.addAnimation(alpha);
            set.addAnimation(trans);
            set.setInterpolator(new AccelerateInterpolator());
            set.setDuration(CONTROLS_ANIM_MS);
            final Runnable hide = new Runnable() {
                @Override
                public void run() {
                    view.setVisibility(View.GONE);
                    PENDING_HIDE.remove(view);
                }
            };
            PENDING_HIDE.put(view, hide);
            view.postDelayed(hide, CONTROLS_ANIM_MS + 20L);
            view.startAnimation(set);
        }
    }

    /** 给播放器操作按钮附加按压缩放反馈，不影响原有 OnClickListener / 双击手势。 */
    public static void attachPressScale(View... views) {
        if (views == null) return;
        for (View view : views) {
            if (view == null) continue;
            view.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        v.animate().cancel();
                        v.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE).setDuration(90L).start();
                    } else if (action == MotionEvent.ACTION_UP
                            || action == MotionEvent.ACTION_CANCEL) {
                        v.animate().cancel();
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start();
                    }
                    return false;
                }
            });
        }
    }
}
