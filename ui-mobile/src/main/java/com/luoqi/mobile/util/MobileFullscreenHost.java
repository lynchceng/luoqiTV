package com.luoqi.mobile.util;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;

/**
 * 手机端「单 Activity 内全屏」宿主：参考 CatTV 的做法，在同一个页面内把共享播放器
 * 从预览位置连续展开到全屏并旋转方向，退出时反向缩回，不再跳转独立全屏 Activity。
 * 仅用于 ui-mobile，点播与直播共用。
 */
public final class MobileFullscreenHost {
    public interface Callback {
        /** 展开动画结束后调用，宿主可在此绑定全屏控制 UI。 */
        void onEntered(FrameLayout overlayRoot);
        /** 收起动画开始前调用，宿主可在此淡出全屏控制 UI。 */
        void onExitStart();
    }

    private static final long ENTER_DURATION_MS = 340L;
    private static final long EXIT_DURATION_MS = 300L;

    private static MobileFullscreenHost current;

    private final WeakReference<Activity> activityRef;
    private final FrameLayout overlayRoot;
    private final FrameLayout stageRoot;
    private boolean fullscreen;
    private boolean transitioning;

    /** 被搬运视图的原始父容器与索引，退出全屏时按原位恢复。 */
    private ViewGroup originalParent;
    private int playerIndex;
    private int danmuIndex;
    private ViewGroup.LayoutParams playerLp;
    private ViewGroup.LayoutParams danmuLp;
    private int originalSystemUi;
    private View playerView;
    private View danmuView;
    private View previewAnchor;

    private Callback callback;

    private MobileFullscreenHost(Activity activity) {
        this.activityRef = new WeakReference<Activity>(activity);
        this.overlayRoot = new FrameLayout(activity);
        this.overlayRoot.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        this.overlayRoot.setClickable(true);
        this.overlayRoot.setFocusable(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            this.overlayRoot.setElevation(1024f);
        }
        this.stageRoot = new FrameLayout(activity);
        this.stageRoot.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        this.overlayRoot.addView(stageRoot);
        this.overlayRoot.setVisibility(View.GONE);
        ViewGroup content = activity.findViewById(android.R.id.content);
        content.addView(overlayRoot);
    }

    public static MobileFullscreenHost install(Activity activity) {
        if (activity == null) return null;
        Activity bound = current == null ? null : current.activityRef.get();
        if (current != null && bound == activity) return current;
        if (current != null) current.abort();
        current = new MobileFullscreenHost(activity);
        return current;
    }

    public static MobileFullscreenHost peek(Activity activity) {
        if (current == null || activity == null || current.activityRef.get() != activity) return null;
        return current;
    }

    public static boolean isFullscreen(Activity activity) {
        MobileFullscreenHost host = peek(activity);
        return host != null && host.fullscreen;
    }

    public boolean isFullscreen() {
        return fullscreen;
    }

    public boolean isTransitioning() {
        return transitioning;
    }

    public FrameLayout getOverlayRoot() {
        return overlayRoot;
    }

    /** 全屏控制 UI 挂到覆盖层顶端，位于播放器与弹幕之上。 */
    public void addUiLayer(View ui) {
        if (ui == null || overlayRoot.indexOfChild(ui) >= 0) return;
        overlayRoot.addView(ui, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 展开动画结束后，把共享播放器与弹幕并入全屏布局的 player_container，保持原有层级。 */
    public void attachPlayerTo(ViewGroup container) {
        if (container == null) return;
        container.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        if (playerView != null && playerView.getParent() != container) {
            if (playerView.getParent() instanceof ViewGroup) {
                ((ViewGroup) playerView.getParent()).removeView(playerView);
            }
            container.addView(playerView, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (danmuView != null && danmuView.getParent() != container) {
            if (danmuView.getParent() instanceof ViewGroup) {
                ((ViewGroup) danmuView.getParent()).removeView(danmuView);
            }
            int index = playerView == null ? 0 : Math.min(1, container.getChildCount());
            container.addView(danmuView, index, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    /**
     * 从预览容器连续展开到全屏：搬运共享播放器与弹幕视图，坐标与尺寸逐帧插值，
     * 同时切换 Activity 方向，视觉上形成播放器横过来的连贯过程。
     */
    public void enter(View anchor, View player, View danmu, Callback callback) {
        Activity activity = activityRef.get();
        if (activity == null || transitioning || fullscreen || anchor == null || player == null) return;
        this.callback = callback;
        this.previewAnchor = anchor;
        this.playerView = player;
        this.danmuView = danmu;
        this.originalParent = player.getParent() instanceof ViewGroup ? (ViewGroup) player.getParent() : null;
        this.playerIndex = originalParent == null ? 0 : originalParent.indexOfChild(player);
        this.danmuIndex = danmu != null && danmu.getParent() == originalParent && originalParent != null
                ? originalParent.indexOfChild(danmu) : -1;
        this.playerLp = player.getLayoutParams();
        this.danmuLp = danmu == null ? null : danmu.getLayoutParams();
        this.originalSystemUi = activity.getWindow().getDecorView().getSystemUiVisibility();

        Rect start = screenRect(anchor);
        int screenW = Math.max(1, activity.getResources().getDisplayMetrics().widthPixels);
        int screenH = Math.max(1, activity.getResources().getDisplayMetrics().heightPixels);
        // 展开起点以预览矩形为准，终点为当前屏幕全屏（旋转后由系统布局重绘填满）
        Rect end = new Rect(0, 0, screenW, screenH);

        overlayRoot.setVisibility(View.VISIBLE);
        hideSystemUi(activity);
        moveIntoStage(player, danmu, start);
        transitioning = true;
        fullscreen = true;

        activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        animateBounds(player, danmu, start, end, ENTER_DURATION_MS, true, new Runnable() {
            @Override
            public void run() {
                transitioning = false;
                FrameLayout.LayoutParams fill = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                if (playerView != null) playerView.setLayoutParams(fill);
                if (danmuView != null) danmuView.setLayoutParams(fill);
                if (callback != null) callback.onEntered(overlayRoot);
            }
        });
    }

    /** 退出全屏：先淡出控制 UI，再反向缩回预览位置并恢复竖屏与系统栏。 */
    public void exit(final Runnable afterExit) {
        final Activity activity = activityRef.get();
        if (activity == null || transitioning || !fullscreen) {
            if (afterExit != null) afterExit.run();
            return;
        }
        transitioning = true;
        if (callback != null) callback.onExitStart();
        activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        // 等竖屏布局落定后重新测量预览锚点，避免用横屏坐标缩回导致位置错乱
        activity.getWindow().getDecorView().post(new Runnable() {
            @Override
            public void run() {
                Rect end = previewAnchor != null ? screenRect(previewAnchor)
                        : new Rect(0, 0, activity.getResources().getDisplayMetrics().widthPixels,
                        activity.getResources().getDisplayMetrics().heightPixels);
                int screenW = Math.max(1, activity.getResources().getDisplayMetrics().widthPixels);
                int screenH = Math.max(1, activity.getResources().getDisplayMetrics().heightPixels);
                Rect start = new Rect(0, 0, screenW, screenH);
                animateBounds(playerView, danmuView, start, end, EXIT_DURATION_MS, false, new Runnable() {
                    @Override
                    public void run() {
                        finishExit(activity, afterExit);
                    }
                });
            }
        });
    }

    private void finishExit(Activity activity, Runnable afterExit) {
        if (originalParent != null) {
            if (playerView != null) {
                try {
                    if (playerView.getParent() instanceof ViewGroup) {
                        ((ViewGroup) playerView.getParent()).removeView(playerView);
                    }
                    int idx = Math.min(Math.max(0, playerIndex), originalParent.getChildCount());
                    originalParent.addView(playerView, idx, playerLp != null ? playerLp
                            : new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                } catch (Throwable ignored) {
                }
            }
            if (danmuView != null) {
                try {
                    if (danmuView.getParent() instanceof ViewGroup) {
                        ((ViewGroup) danmuView.getParent()).removeView(danmuView);
                    }
                    int idx = danmuIndex >= 0 ? Math.min(danmuIndex, originalParent.getChildCount())
                            : Math.min(originalParent.getChildCount(), playerIndex + 1);
                    originalParent.addView(danmuView, idx, danmuLp != null ? danmuLp
                            : new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                } catch (Throwable ignored) {
                }
            }
        }
        overlayRoot.removeAllViews();
        overlayRoot.addView(stageRoot);
        overlayRoot.setVisibility(View.GONE);
        restoreSystemUi(activity);
        fullscreen = false;
        transitioning = false;
        if (afterExit != null) afterExit.run();
    }

    /** 页面返回键：全屏时优先收起全屏，不结束宿主 Activity。 */
    public boolean onBackPressed(Runnable afterExit) {
        if (!fullscreen) return false;
        exit(afterExit);
        return true;
    }

    public void abort() {
        Activity activity = activityRef.get();
        if (activity != null) {
            try {
                ViewGroup content = activity.findViewById(android.R.id.content);
                if (content != null && overlayRoot.getParent() == content) content.removeView(overlayRoot);
            } catch (Throwable ignored) {
            }
        }
        overlayRoot.removeAllViews();
        fullscreen = false;
        transitioning = false;
        callback = null;
        if (current == this) current = null;
    }

    private void moveIntoStage(View player, View danmu, Rect start) {
        stageRoot.removeAllViews();
        FrameLayout.LayoutParams lp = boundsParams(start);
        if (player.getParent() instanceof ViewGroup) ((ViewGroup) player.getParent()).removeView(player);
        stageRoot.addView(player, lp);
        if (danmu != null) {
            if (danmu.getParent() instanceof ViewGroup) ((ViewGroup) danmu.getParent()).removeView(danmu);
            stageRoot.addView(danmu, boundsParams(start));
        }
    }

    private void animateBounds(final View player, final View danmu, Rect from, Rect to,
                               long duration, boolean entering, final Runnable end) {
        final float l0 = from.left, t0 = from.top, w0 = Math.max(1, from.width()), h0 = Math.max(1, from.height());
        final float l1 = to.left, t1 = to.top, w1 = Math.max(1, to.width()), h1 = Math.max(1, to.height());
        final float r0 = entering ? -1.5f : 0f;
        final float r1 = entering ? 0f : 1.5f;
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(duration);
        anim.setInterpolator(entering ? new DecelerateInterpolator() : new AccelerateInterpolator());
        anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(android.animation.ValueAnimator animation) {
                float f = animation.getAnimatedFraction();
                Rect rect = new Rect(Math.round(lerp(l0, l1, f)), Math.round(lerp(t0, t1, f)),
                        Math.round(lerp(l0 + w0, l1 + w1, f)), Math.round(lerp(t0 + h0, t1 + h1, f)));
                float rotation = lerp(r0, r1, f);
                if (player != null) {
                    player.setLayoutParams(boundsParams(rect));
                    player.setRotation(rotation);
                }
                if (danmu != null) {
                    danmu.setLayoutParams(boundsParams(rect));
                    danmu.setRotation(rotation);
                }
            }
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (player != null) player.setRotation(0f);
                if (danmu != null) danmu.setRotation(0f);
                if (end != null) end.run();
            }

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                if (player != null) player.setRotation(0f);
                if (danmu != null) danmu.setRotation(0f);
            }
        });
        anim.start();
    }

    private static FrameLayout.LayoutParams boundsParams(Rect rect) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.max(1, rect.width()), Math.max(1, rect.height()));
        lp.leftMargin = rect.left;
        lp.topMargin = rect.top;
        return lp;
    }

    private static float lerp(float a, float b, float f) {
        return a + (b - a) * f;
    }

    private static Rect screenRect(View view) {
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        return new Rect(loc[0], loc[1], loc[0] + Math.max(1, view.getWidth()),
                loc[1] + Math.max(1, view.getHeight()));
    }

    private static void hideSystemUi(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void restoreSystemUi(Activity activity) {
        activity.getWindow().getDecorView().setSystemUiVisibility(originalSystemUi);
    }
}
