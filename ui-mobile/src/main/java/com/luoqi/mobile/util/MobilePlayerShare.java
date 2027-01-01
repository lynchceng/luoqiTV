package com.luoqi.mobile.util;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.HawkConfig;

import java.util.HashMap;

import master.flame.danmaku.ui.widget.DanmakuView;
import xyz.doikki.videoplayer.player.VideoView;

/**
 * 手机端跨页面共享播放器：全屏 / 退出全屏时把同一个播放器实例在页面之间移动，
 * 不重建播放器、不重新解析地址、不重新缓冲，保证画面连续（点播预览↔全屏、直播预览↔全屏）。
 *
 * 仅在 TextureView 渲染（默认）下启用：TextureView 在窗口切换时保留 SurfaceTexture，
 * 重新 attach 后可继续渲染；SurfaceView 渲染仍走各页面独立播放器，避免黑屏。
 */
public final class MobilePlayerShare {
    public static final String OWNER_NONE = "";
    public static final String OWNER_DETAIL = "detail";
    public static final String OWNER_PLAY = "play";
    public static final String OWNER_LIVE = "live";
    public static final String OWNER_LIVE_PLAY = "live_play";

    private static MyVideoView player;
    private static String contentKey = "";
    private static String owner = OWNER_NONE;
    /** 移交中：原页面 onPause 不暂停、不释放播放器，等新页面接管。 */
    private static boolean handingOff = false;
    /** 播放意图：true=进入下一页应继续播放，false=保持暂停（全屏/退出全屏都不改变用户暂停状态）。 */
    private static boolean playWhenReady = true;
    private static String currentUrl = "";
    private static HashMap<String, String> currentHeaders;
    /** 当前剧集已命中的弹幕源（详情页预览 ↔ 全屏页共享，避免每次切换页面都重新搜索弹幕）。 */
    private static String danmuSource = "";
    /**
     * 共享弹幕视图与控制器：与播放器一样在全屏/退出全屏时整体搬到新页面，
     * 弹幕不重建、不重新解析、不重新搜索，切全屏/退全屏对弹幕完全无感。
     */
    private static DanmakuView danmuView;
    private static MobileDanmuController danmuController;
    private static boolean danmuHiddenByPage = false;

    private MobilePlayerShare() {
    }

    /** 当前渲染方式是否为 TextureView（默认 0），只有该方式下跨页面移动播放器才连续。 */
    public static boolean isTextureRender() {
        try {
            return MobilePrefs.getInt(HawkConfig.PLAY_RENDER, 0) == 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static MyVideoView getOrCreate(Context context) {
        if (player == null) {
            Context ctx = context;
            if (ctx == null) ctx = App.getInstance();
            player = new MyVideoView(ctx);
            player.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return player;
    }

    public static MyVideoView peek() {
        return player;
    }

    /**
     * 内核切换 / 播放器卡死自愈：彻底丢弃当前共享播放器实例并创建全新实例。
     * 旧的 IjkPlayer.release() 是异步释放，原地 release 后立刻复用同一 VideoView 容易与新解码器/Surface
     * 竞争导致永久卡在 PREPARING（无时长、刷新/切换内核都无效），因此改为整实例重建。
     * 弹幕视图与弹幕控制器继续复用，仅把控制器重新绑定到新播放器。
     */
    public static MyVideoView recreate(Context context) {
        MyVideoView old = player;
        detachDanmu();
        if (old != null) {
            detach(old);
            try {
                // 先解除旧播放器对共享弹幕视图的持有，避免 release 时把共享弹幕一起释放
                old.setDanmuView(null);
                old.setDanmuSeekListener(null);
                old.release();
            } catch (Throwable ignored) {
            }
        }
        Context ctx = context != null ? context : App.getInstance();
        player = new MyVideoView(ctx);
        player.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (danmuController != null) {
            try {
                danmuController.rebindPlayer(player);
            } catch (Throwable ignored) {
            }
        }
        return player;
    }

    /** 把共享播放器挂到指定容器最底层（不销毁原播放器），并在原父容器中先移除。 */
    public static void attach(ViewGroup container, MyVideoView view) {
        if (container == null || view == null) return;
        ViewParent parent = view.getParent();
        if (parent instanceof ViewGroup && parent != container) {
            try {
                ((ViewGroup) parent).removeView(view);
            } catch (Throwable ignored) {
            }
        }
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp == null) {
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        } else {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
        }
        view.setLayoutParams(lp);
        if (view.getParent() == null) {
            try {
                container.addView(view, 0);
            } catch (Throwable ignored) {
            }
        }
        view.setVisibility(View.VISIBLE);
    }

    /** 仅从容器移除播放器（不释放），便于交接到另一页面。 */
    public static void detach(MyVideoView view) {
        if (view == null) return;
        ViewParent parent = view.getParent();
        if (parent instanceof ViewGroup) {
            try {
                ((ViewGroup) parent).removeView(view);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 共享弹幕视图（首次调用时创建，与播放器同生命周期）。 */
    public static DanmakuView getOrCreateDanmuView(Context context) {
        if (danmuView == null) {
            Context ctx = context != null ? context : App.getInstance();
            try {
                danmuView = new DanmakuView(ctx);
            } catch (Throwable t) {
                return null;
            }
            danmuView.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return danmuView;
    }

    public static DanmakuView peekDanmuView() {
        return danmuView;
    }

    /** 共享弹幕控制器（首次调用时创建）：与播放器、共享弹幕视图一一对应。 */
    public static MobileDanmuController getDanmuController(Context context) {
        MyVideoView p = getOrCreate(context);
        DanmakuView dv = getOrCreateDanmuView(context);
        if (p == null || dv == null) return null;
        if (danmuController == null || danmuController.isDestroyed()) {
            try {
                danmuController = new MobileDanmuController(p, dv);
            } catch (Throwable t) {
                return null;
            }
        }
        return danmuController;
    }

    public static MobileDanmuController peekDanmuController() {
        return danmuController;
    }

    /**
     * 把共享弹幕视图挂到容器内播放器之上（紧跟播放器层级），跨页面移动不重建、不重载弹幕。
     * 弹幕层始终位于播放器之上、字幕与控件之下，避免被视频画面遮挡。
     */
    public static void attachDanmu(ViewGroup container) {
        if (container == null || danmuView == null) return;
        ViewParent parent = danmuView.getParent();
        if (parent instanceof ViewGroup && parent != container) {
            try {
                ((ViewGroup) parent).removeView(danmuView);
            } catch (Throwable ignored) {
            }
        }
        if (danmuView.getParent() == null) {
            int index = 0;
            if (player != null && player.getParent() == container) {
                index = Math.min(container.indexOfChild(player) + 1, container.getChildCount());
            }
            try {
                container.addView(danmuView, index);
            } catch (Throwable ignored) {
            }
        }
        if (!danmuHiddenByPage) {
            // 交给控制器按"开关 + 是否已有弹幕源"决定可见性，避免空弹幕时遮住封面
            if (danmuController != null) {
                danmuController.setPageHidden(false);
            } else {
                danmuView.setVisibility(View.VISIBLE);
            }
        }
    }

    /** 当前页面是否允许显示弹幕（详情页展示封面占位时为 false）。 */
    public static boolean isDanmuPageVisible() {
        return !danmuHiddenByPage;
    }

    /** 页面级隐藏/显示共享弹幕（例如详情页展示封面图时隐藏），不改变弹幕加载状态。 */
    public static void setDanmuVisible(boolean visible) {
        danmuHiddenByPage = !visible;
        MobileDanmuController c = danmuController;
        if (c != null) {
            c.setPageHidden(!visible);
        } else if (danmuView != null) {
            danmuView.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    /** 仅从容器移除共享弹幕视图（不释放），用于页面销毁时清理。 */
    public static void detachDanmu() {
        if (danmuView == null) return;
        ViewParent parent = danmuView.getParent();
        if (parent instanceof ViewGroup) {
            try {
                ((ViewGroup) parent).removeView(danmuView);
            } catch (Throwable ignored) {
            }
        }
    }

    public static String getContentKey() {
        return contentKey;
    }

    public static void setContentKey(String key) {
        contentKey = key == null ? "" : key;
    }

    public static String getOwner() {
        return owner;
    }

    public static void setOwner(String value) {
        owner = value == null ? OWNER_NONE : value;
    }

    public static boolean isHandingOff() {
        return handingOff;
    }

    public static void setHandingOff(boolean value) {
        handingOff = value;
    }

    public static boolean isPlayWhenReady() {
        return playWhenReady;
    }

    public static void setPlayWhenReady(boolean value) {
        playWhenReady = value;
    }

    public static String getCurrentUrl() {
        return currentUrl;
    }

    public static HashMap<String, String> getCurrentHeaders() {
        return currentHeaders;
    }

    public static void setCurrentMedia(String url, HashMap<String, String> headers) {
        currentUrl = url == null ? "" : url;
        // 保存副本：IjkPlayer.setDataSource 会原地移除 headers 中的部分键（User-Agent 等），
        // 保留完整副本供重建播放器 / 内核切换时复用
        currentHeaders = headers == null ? null : new HashMap<String, String>(headers);
    }

    public static String getDanmuSource() {
        return danmuSource == null ? "" : danmuSource;
    }

    public static void setDanmuSource(String source) {
        danmuSource = source == null ? "" : source;
    }

    /** 共享播放器是否已加载同一内容且处于可用状态（非空闲、非错误）。 */
    public static boolean isUsableFor(String key) {
        if (player == null || key == null || key.length() == 0 || !key.equals(contentKey)) return false;
        int state = player.getCurrentPlayState();
        return state != VideoView.STATE_IDLE && state != VideoView.STATE_ERROR;
    }

    /** 系统锁屏/熄屏时暂停共享播放器：全屏点播与直播全屏都通过同一个播放器播放，锁屏后必须停止。 */
    public static void pauseForScreenOff() {
        MyVideoView p = player;
        if (p == null) return;
        try {
            if (p.isPlaying()) p.pause();
        } catch (Throwable ignored) {
        }
    }

    /** 彻底释放共享播放器（离开影片 / 离开直播页时调用）。 */
    public static void release() {
        if (danmuController != null) {
            try {
                danmuController.destroy();
            } catch (Throwable ignored) {
            }
            danmuController = null;
        }
        if (danmuView != null) {
            detachDanmu();
            try {
                danmuView.release();
            } catch (Throwable ignored) {
            }
            danmuView = null;
        }
        danmuHiddenByPage = false;
        if (player != null) {
            try {
                player.release();
            } catch (Throwable ignored) {
            }
        }
        player = null;
        contentKey = "";
        owner = OWNER_NONE;
        handingOff = false;
        playWhenReady = true;
        currentUrl = "";
        currentHeaders = null;
        danmuSource = "";
    }
}
