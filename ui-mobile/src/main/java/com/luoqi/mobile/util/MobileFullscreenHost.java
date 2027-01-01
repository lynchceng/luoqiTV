package com.luoqi.mobile.util;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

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
        /** 播放器已归还预览容器后调用，宿主可在此恢复预览态手势。 */
        void onRestored();
        /** 系统锁屏解锁 / 窗口焦点恢复后调用，宿主控制层需恢复全屏 UI 与安全区。 */
        void onRestoreState();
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
    private int originalWindowFlags;
    private int originalCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
    private View playerView;
    private View danmuView;
    private View previewAnchor;
    private ViewGroup attachedContainer;
    private final WeakHashMap<View, int[]> originalPaddings = new WeakHashMap<View, int[]>();
    private int[] safeInsets = new int[4];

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

    /**
     * 刘海 / 水滴 / 挖孔安全区：全屏窗口延伸到屏幕边缘后，顶部栏与两侧按钮需要避开挖孔，
     * 否则横屏时按钮会被刘海遮挡。传入 WindowInsets Listener 给出的实时边距。
     */
    public void applySafePadding(WindowInsets insets, View... views) {
        applyPaddingInsets(currentCutoutInsets(insets), views);
    }

    /** 未拿到 WindowInsets 时，从 DecorView 读取当前挖孔安全区并应用到控制栏。 */
    public void applySafePadding(View... views) {
        applyPaddingInsets(currentCutoutInsets(currentRootInsets()), views);
    }

    private WindowInsets currentRootInsets() {
        WindowInsets insets = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Activity activity = activityRef.get();
            if (activity != null) {
                try {
                    insets = activity.getWindow().getDecorView().getRootWindowInsets();
                } catch (Throwable ignored) {
                }
            }
            if (insets == null) {
                try {
                    insets = overlayRoot.getRootWindowInsets();
                } catch (Throwable ignored) {
                }
            }
        }
        return insets;
    }

    public int[] getSafeInsets() {
        return safeInsets.clone();
    }

    private int[] currentCutoutInsets(WindowInsets insets) {
        int[] out = new int[4];
        if (insets == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return out;
        try {
            DisplayCutout cutout = insets.getDisplayCutout();
            if (cutout != null) {
                // 横屏挖孔通常只在一侧：左右对称保留安全值，避免左右不协调；
                // 但限制额外内缩上限为 20dp，避免两侧按钮被推得太靠里、留下大片空白。
                int horizontal = Math.max(Math.max(0, cutout.getSafeInsetLeft()),
                        Math.max(0, cutout.getSafeInsetRight()));
                Context ctx = activityRef.get();
                if (ctx != null) horizontal = Math.min(horizontal, MobileUi.dp(ctx, 20));
                out[0] = horizontal;
                out[1] = Math.max(0, cutout.getSafeInsetTop());
                out[2] = horizontal;
                out[3] = Math.max(0, cutout.getSafeInsetBottom());
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private void applyPaddingInsets(int[] insets, View... views) {
        safeInsets = insets;
        if (views == null) return;
        for (View view : views) {
            if (view == null) continue;
            int[] base = originalPaddings.get(view);
            if (base == null) {
                base = new int[]{view.getPaddingLeft(), view.getPaddingTop(),
                        view.getPaddingRight(), view.getPaddingBottom()};
                originalPaddings.put(view, base);
            }
            view.setPadding(base[0] + insets[0], base[1] + insets[1],
                    base[2] + insets[2], base[3] + insets[3]);
        }
    }

    /** 展开动画结束后，把共享播放器与弹幕并入全屏布局的 player_container，保持原有层级。 */
    public void attachPlayerTo(ViewGroup container) {
        if (container == null) return;
        attachedContainer = container;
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

    /**
     * 内核切换/卡死自愈时替换为全新的共享播放器与弹幕视图：
     * 只移除旧的 MyVideoView / DanmakuView，保留字幕、提示与功能栏等其它层级。
     */
    public void replacePlayer(View newPlayer, View newDanmu) {
        if (newPlayer == null) return;
        playerView = newPlayer;
        danmuView = newDanmu;
        ViewGroup container = attachedContainer;
        if (container == null) return;
        for (int i = container.getChildCount() - 1; i >= 0; i--) {
            View child = container.getChildAt(i);
            if (child instanceof com.github.tvbox.osc.player.MyVideoView
                    || child instanceof master.flame.danmaku.ui.widget.DanmakuView) {
                container.removeView(child);
            }
        }
        FrameLayout.LayoutParams fill = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        container.addView(newPlayer, 0, fill);
        if (newDanmu != null) container.addView(newDanmu, 1, fill);
    }

    /**
     * 系统锁屏解锁或窗口重新获得焦点后的全屏恢复：
     * 重新应用全屏窗口 flags、刘海模式、沉浸式系统栏与播放器布局，并清除预览态手势残留，
     * 再通知控制层恢复按钮显隐与安全边距，避免画面比例/样式/功能按钮消失。
     * 注意：仅用于真正的 onResume（锁屏/切后台返回），不能用于普通弹窗关闭导致的回焦，
     * 否则会把刚打开的右侧菜单/选集抽屉立刻关掉。
     */
    public void restoreAfterResume(Activity activity) {
        if (!restoreWindow(activity, true)) return;
        if (callback != null) callback.onRestoreState();
    }

    /**
     * 仅恢复窗口层面的沉浸全屏与播放器布局（不重置控制层、不关闭任何菜单）。
     * 用于窗口重新获得焦点（例如设置弹窗关闭、通知栏收起）后的兜底，避免误伤已打开的抽屉。
     */
    public void restoreAfterFocus(Activity activity) {
        restoreWindow(activity, false);
    }

    private boolean restoreWindow(Activity activity, boolean resetGestureLayer) {
        if (!fullscreen || activity == null || activity.isFinishing()) return false;
        Activity bound = activityRef.get();
        if (bound == null || bound != activity) return false;
        if (overlayRoot.getParent() == null) {
            try {
                ViewGroup content = activity.findViewById(android.R.id.content);
                if (content != null) content.addView(overlayRoot);
            } catch (Throwable ignored) {
            }
        }
        overlayRoot.setVisibility(View.VISIBLE);
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        MobileUi.applyFullscreenCutout(activity);
        hideSystemUi(activity);
        if (playerView != null) {
            if (resetGestureLayer) {
                // 预览态点击/双击手势不能带进全屏；全屏手势会在 onRestoreState 中重新绑定
                playerView.setClickable(false);
                playerView.setOnTouchListener(null);
            }
            playerView.setRotation(0f);
            playerView.setScaleX(1f);
            playerView.setScaleY(1f);
            if (playerView.getParent() == stageRoot || playerView.getParent() == attachedContainer) {
                playerView.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }
        if (danmuView != null) {
            danmuView.setRotation(0f);
            danmuView.setScaleX(1f);
            danmuView.setScaleY(1f);
            if (danmuView.getParent() == stageRoot || danmuView.getParent() == attachedContainer) {
                danmuView.setLayoutParams(new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }
        final Activity target = activity;
        // 部分机型在解锁动画/旋转动画结束后才恢复系统栏，延迟再兜底隐藏一次
        overlayRoot.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!fullscreen || target.isFinishing()) return;
                target.getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
                MobileUi.applyFullscreenCutout(target);
                hideSystemUi(target);
            }
        }, 180L);
        overlayRoot.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!fullscreen || target.isFinishing()) return;
                hideSystemUi(target);
            }
        }, 500L);
        return true;
    }

    /** 由 BaseMobileActivity.onWindowFocusChanged 转发：解锁回焦后恢复沉浸全屏（不干扰已打开的菜单/弹窗）。 */
    public static void onActivityWindowFocusChanged(Activity activity, boolean hasFocus) {
        if (!hasFocus || activity == null) return;
        MobileFullscreenHost host = peek(activity);
        if (host != null) host.restoreAfterFocus(activity);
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
        this.originalWindowFlags = activity.getWindow().getAttributes().flags;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                this.originalCutoutMode = activity.getWindow().getAttributes().layoutInDisplayCutoutMode;
            } catch (Throwable ignored) {
            }
        }
        // 预览态的点击/双击手势不能带进全屏，否则会拦截全屏控制栏的单击显隐；
        // 退出全屏后由宿主回调恢复预览态手势。
        player.setClickable(false);
        player.setOnTouchListener(null);

        Rect start = screenRect(anchor);
        int screenW = Math.max(1, activity.getResources().getDisplayMetrics().widthPixels);
        int screenH = Math.max(1, activity.getResources().getDisplayMetrics().heightPixels);
        // 展开起点以预览矩形为准，终点为当前屏幕全屏（旋转后由系统布局重绘填满）
        Rect end = new Rect(0, 0, screenW, screenH);

        overlayRoot.setVisibility(View.VISIBLE);
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        MobileUi.applyFullscreenCutout(activity);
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
        attachedContainer = null;
        overlayRoot.removeAllViews();
        overlayRoot.addView(stageRoot);
        overlayRoot.setVisibility(View.GONE);
        restoreSystemUi(activity);
        fullscreen = false;
        transitioning = false;
        if (callback != null) callback.onRestored();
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
        attachedContainer = null;
        overlayRoot.removeAllViews();
        if (activity != null) restoreSystemUi(activity);
        fullscreen = false;
        transitioning = false;
        callback = null;
        if (current == this) current = null;
    }

    private void moveIntoStage(View player, View danmu, Rect start) {
        attachedContainer = null;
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
        try {
            activity.getWindow().getDecorView().setSystemUiVisibility(originalSystemUi);
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
            if ((originalWindowFlags & WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN) != 0) {
                activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
                lp.layoutInDisplayCutoutMode = originalCutoutMode;
                activity.getWindow().setAttributes(lp);
            }
        } catch (Throwable ignored) {
        }
        MobileUi.resetWindowTransform(activity);
        originalPaddings.clear();
    }
}
