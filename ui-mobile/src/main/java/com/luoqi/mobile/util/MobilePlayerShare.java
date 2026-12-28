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
        currentHeaders = headers;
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

    /** 彻底释放共享播放器（离开影片 / 离开直播页时调用）。 */
    public static void release() {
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
