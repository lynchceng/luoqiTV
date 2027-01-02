package com.luoqi.mobile.util;

import android.app.Activity;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.bean.Subtitle;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.PlayerHelper;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.ChipAdapter;
import com.luoqi.mobile.adapter.SeriesAdapter;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import master.flame.danmaku.ui.widget.DanmakuView;
import xyz.doikki.videoplayer.player.AbstractPlayer;
import xyz.doikki.videoplayer.player.VideoView;

/**
 * 点播单 Activity 内全屏控制层：复用 activity_mobile_play.xml 与手机端已有弹层组件，
 * 由 MobileFullscreenHost 在同一 Activity 内展示，不启动独立全屏 Activity。
 * 手势、定时关闭、音轨、字幕、清晰度、投屏等能力对齐原 MobilePlayActivity。仅用于 ui-mobile。
 */
public final class MobilePlayOverlay {
    public interface Host {
        VodInfo vodInfo();
        String sourceKey();
        MyVideoView videoView();
        DanmakuView danmuView();
        MobileDanmuController danmuController();
        String currentPlayUrl();
        HashMap<String, String> currentHeaders();
        void togglePlay();
        void selectSeries(int position);
        void switchFlag(int position);
        void cyclePlayer();
        void applyPlayerOption(int option);
        void syncPlayerCfg();
        void showDanmuOptions();
        void onExitFullscreen();
        /** 切换内核/卡死自愈：重建全新共享播放器并返回新实例。 */
        MyVideoView rebuildPlayer();
        /** 设置面板「解析」：对当前地址重新走网页嗅探/解析。 */
        void reparseCurrent();
        /** 重播前清理当前集进度缓存，确保从头开始而不是跳回旧进度。 */
        void clearCurrentProgress();
    }

    private static final long CONTROLS_HIDE_DELAY = 3500L;
    private static final long TICK_INTERVAL = 250L;

    private final Activity activity;
    private final MobileFullscreenHost host;
    private final Host api;
    private final View root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MobilePlayerGestures gestures;
    private MobilePlayerSideMenu sideMenu;

    private View playerTop;
    private View playerBottomBar;
    private View playerBottom;
    private View playerFunctions;
    private View playerSideLeft;
    private View playerSideRight;
    private View playerCenter;
    private ImageView ivPlayPause;
    private ImageView ivBottomPlay;
    private ImageView ivDanmu;
    private ImageView ivLock;
    private ImageView ivFullscreen;
    private ImageView ivPlayerTimer;
    private ImageView ivPlayerAudio;
    private TextView tvTitle;
    private TextView tvCurTime;
    private TextView tvTotalTime;
    private TextView tvClock;
    private TextView tvResolution;
    private TextView tvPlayerTimer;
    private TextView tvGestureTip;
    private TextView tvTip;
    private TextView tvBtnPlayer;
    private SeekBar sbProgress;

    private View panelEpisodes;
    private View panelScrim;
    private RecyclerView rvFlags;
    private RecyclerView rvSeries;
    private ChipAdapter flagAdapter;
    private SeriesAdapter seriesAdapter;
    private String lastDrawerFlag = "";
    private int lastDrawerIndex = -1;

    private boolean controlsVisible = true;
    private boolean controlsLocked = false;
    private boolean seeking = false;
    private boolean episodesShowing = false;
    private boolean dialogShowing = false;
    private boolean hideScheduled = false;
    private long sleepRemainMs = 0L;
    /** 播放完成/出错后重播时，等播放器就绪再执行的跳转位置（-1 表示无）。 */
    private long pendingSeekMs = -1L;
    private String lastTitleKey = "";

    /** 刷新/切换内核时先释放旧解码器与 Surface，延迟一拍再 setUrl/start，避免有声无画或长时间黑屏。 */
    private MyVideoView pendingRestartView;
    private String pendingRestartUrl;
    private HashMap<String, String> pendingRestartHeaders;
    /** 重播（从头播放）时在启动前清理进度缓存。 */
    private boolean pendingRestartFromStart = false;
    /** 卡死看门狗：长时间停在 PREPARING/BUFFERING 且无时长（连进度都拿不到）时自动重建播放器。 */
    private static final long STALL_TIMEOUT_MS = 5000L;
    private static final long REBUILD_COOLDOWN_MS = 5000L;
    private static final int MAX_AUTO_REBUILD = 2;
    private long stallSinceMs = 0L;
    private long lastRestartAtMs = 0L;
    private int autoRebuildCount = 0;
    /** 切线路/换集期间：旧播放器立即释放，新地址返回后直接启动，不再等待旧请求或 260ms 冷却。 */
    private boolean switching = false;
    private long switchingSinceMs = 0L;
    private long loadingSinceMs = 0L;
    private long loadTimeoutReportedAtMs = 0L;
    private MyVideoView switchedFreshView = null;
    /** 加载/缓冲期间居中展示实时网速，播放顺畅后自动隐藏。 */
    private TextView tvNetSpeed;
    private long lastNetBytes = 0L;
    private long lastNetTime = 0L;
    private final Runnable netSpeedRunnable = new Runnable() {
        @Override
        public void run() {
            updateNetSpeed();
            handler.postDelayed(this, 1000L);
        }
    };
    private final Runnable delayedRestart = new Runnable() {
        @Override
        public void run() {
            MyVideoView v = pendingRestartView;
            String url = pendingRestartUrl;
            HashMap<String, String> headers = pendingRestartHeaders;
            boolean fromStart = pendingRestartFromStart;
            pendingRestartView = null;
            pendingRestartUrl = null;
            pendingRestartHeaders = null;
            pendingRestartFromStart = false;
            if (v == null || api.videoView() != v || TextUtils.isEmpty(url)) return;
            try {
                if (fromStart) {
                    // 旧播放器释放时可能又写回了旧进度，这里在启动前统一清零
                    api.clearCurrentProgress();
                }
                // IjkPlayer.setDataSource 会修改传入的 headers（移除 User-Agent 等），
                // 必须传副本，否则同一份 headers 在多次重建后丢失 UA 导致直播源/视频源无法播放
                if (headers != null && !headers.isEmpty()) v.setUrl(url, new HashMap<String, String>(headers));
                else v.setUrl(url);
                v.start();
                switching = false;
                lastRestartAtMs = SystemClock.uptimeMillis();
                stallSinceMs = 0L;
            } catch (Throwable ignored) {
                switching = false;
                MobileUi.toast(activity, "刷新失败");
            }
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            updateClock();
            applyPendingSeek();
            checkPlaybackStall();
            updateLoadingFeedback();
            ensureHideScheduled();
            handler.postDelayed(this, TICK_INTERVAL);
        }
    };
    private final Runnable hideControls = new Runnable() {
        @Override
        public void run() {
            hideScheduled = false;
            if (controlsVisible && !controlsLocked) setControlsVisible(false);
        }
    };
    private final Runnable sleepTicker = new Runnable() {
        @Override
        public void run() {
            sleepRemainMs -= 1000L;
            if (sleepRemainMs <= 0L) {
                sleepRemainMs = 0L;
                updateSleepTimerText();
                MyVideoView v = api.videoView();
                if (v != null && v.isPlaying()) v.pause();
                updatePlayIcon();
                MobileUi.toast(activity, "定时关闭已到，已暂停播放");
                return;
            }
            updateSleepTimerText();
            handler.postDelayed(this, 1000L);
        }
    };
    private final Runnable hideTipRunnable = new Runnable() {
        @Override
        public void run() {
            if (tvTip != null) tvTip.setVisibility(View.GONE);
        }
    };

    public MobilePlayOverlay(Activity activity, MobileFullscreenHost host, Host api) {
        this.activity = activity;
        this.host = host;
        this.api = api;
        this.root = android.view.LayoutInflater.from(activity)
                .inflate(R.layout.activity_mobile_play, null, false);
        host.addUiLayer(root);
        bindViews();
        bindActions();
        sideMenu = new MobilePlayerSideMenu(activity, root, new Runnable() {
            @Override
            public void run() {
                onPanelClosed();
            }
        });
        initEpisodeDrawer();
        panelScrim = find(R.id.panel_scrim);
        if (panelScrim != null) {
            // 统一关闭右侧功能抽屉与选集抽屉（选集抽屉自带的遮罩复用同一个 panel_scrim）
            panelScrim.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (sideMenu != null) sideMenu.hide();
                    hideEpisodeDrawer();
                }
            });
        }
        applyControlsVisibility();
        updateDanmuIcon();
        refreshTitle();
        applyCutoutSafeArea(null);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.KITKAT_WATCH) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    applyCutoutSafeArea(insets);
                    return insets;
                }
            });
        }
        handler.post(tick);
        handler.postDelayed(netSpeedRunnable, 1000L);
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    /** 展开动画结束后调用，把共享播放器与弹幕并入全屏布局中。 */
    public void onEntered() {
        ViewGroup container = root.findViewById(R.id.player_container);
        host.attachPlayerTo(container);
        try {
            MyVideoView v = api.videoView();
            if (v != null) v.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(
                    MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0)));
        } catch (Throwable ignored) {
        }
        bindFullscreenGestures();
        applyCutoutSafeArea(null);
        refreshTitle();
        updateProgress();
        updateDanmuIcon();
        ensureHideScheduled();
    }

    /** 右侧抽屉/选集面板关闭后的统一收尾：恢复控制栏并按需重新计时隐藏。 */
    private void onPanelClosed() {
        if (episodesShowing || dialogShowing) return;
        if (sideMenu != null && sideMenu.isShowing()) return;
        if (!controlsVisible) {
            setControlsVisible(true);
        } else {
            scheduleHideControls(CONTROLS_HIDE_DELAY);
        }
    }

    /** 把统一手势控制器绑定到当前共享播放器（内核重建后需重新绑定到新实例）。 */
    private void bindFullscreenGestures() {
        if (gestures != null) {
            gestures.detach();
            gestures = null;
        }
        MyVideoView v = api.videoView();
        if (v == null) return;
        gestures = new MobilePlayerGestures(activity, v, tvGestureTip, true,
                new MobilePlayerGestures.Listener() {
                    @Override
                    public void onSingleTap() {
                        if (controlsLocked) return;
                        setControlsVisible(!controlsVisible);
                    }

                    @Override
                    public void onDoubleTap() {
                        if (controlsLocked) return;
                        api.togglePlay();
                        updatePlayIcon();
                        scheduleHideControls(CONTROLS_HIDE_DELAY);
                    }

                    @Override
                    public boolean blocked() {
                        return controlsLocked || dialogShowing || episodesShowing
                                || (sideMenu != null && sideMenu.isShowing());
                    }

                    @Override
                    public long durationMs() {
                        return 0L;
                    }

                    @Override
                    public void onSeekFinished(long targetMs) {
                        MobilePlayProgressSync.clearSuppression();
                    }
                });
        gestures.attach();
    }

    /** 系统锁屏解锁 / 窗口回焦后恢复控制栏、安全边距与全屏手势。 */
    public void restoreAfterResume() {
        pendingSeekMs = -1L;
        hideEpisodeDrawer();
        if (sideMenu != null) sideMenu.hide();
        controlsLocked = false;
        setControlsVisible(true);
        applyCutoutSafeArea(null);
        if (gestures != null) gestures.attach();
        updateProgress();
        updateDanmuIcon();
        updatePlayerLabel();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    public void destroy() {
        dialogShowing = false;
        pendingSeekMs = -1L;
        hideEpisodeDrawer();
        if (sideMenu != null) {
            sideMenu.hide();
            sideMenu = null;
        }
        handler.removeCallbacks(delayedRestart);
        pendingRestartView = null;
        pendingRestartUrl = null;
        pendingRestartHeaders = null;
        handler.removeCallbacks(tick);
        handler.removeCallbacks(netSpeedRunnable);
        switching = false;
        switchedFreshView = null;
        cancelHideControls();
        handler.removeCallbacks(sleepTicker);
        handler.removeCallbacks(hideTipRunnable);
        if (gestures != null) {
            gestures.detach();
            gestures = null;
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.KITKAT_WATCH) {
            root.setOnApplyWindowInsetsListener(null);
        }
        root.setOnClickListener(null);
    }

    private void applyCutoutSafeArea(WindowInsets insets) {
        // 安全边距左右对称应用，顶部/底栏/两侧按钮处在同一条安全边界内
        if (insets == null) {
            host.applySafePadding(playerTop, playerSideLeft, playerSideRight, playerBottomBar);
        } else {
            host.applySafePadding(insets, playerTop, playerSideLeft, playerSideRight, playerBottomBar);
        }
    }

    private void bindViews() {
        playerTop = find(R.id.player_top);
        playerBottomBar = find(R.id.player_bottom_bar);
        playerBottom = find(R.id.player_bottom);
        playerFunctions = find(R.id.player_functions);
        playerSideLeft = find(R.id.player_side_left);
        playerSideRight = find(R.id.player_side_right);
        playerCenter = find(R.id.player_center);
        ivPlayPause = find(R.id.iv_play_pause);
        ivBottomPlay = find(R.id.iv_bottom_play);
        ivDanmu = find(R.id.iv_player_danmu);
        ivLock = find(R.id.iv_player_lock);
        ivFullscreen = find(R.id.iv_fullscreen);
        ivPlayerTimer = find(R.id.iv_player_timer);
        ivPlayerAudio = find(R.id.iv_player_audio);
        tvTitle = find(R.id.tv_player_title);
        tvCurTime = find(R.id.tv_cur_time);
        tvTotalTime = find(R.id.tv_total_time);
        tvClock = find(R.id.tv_player_clock);
        tvResolution = find(R.id.tv_player_resolution);
        tvPlayerTimer = find(R.id.tv_player_timer);
        tvGestureTip = find(R.id.tv_gesture_tip);
        tvTip = find(R.id.tv_player_tip);
        tvNetSpeed = find(R.id.tv_net_speed);
        tvBtnPlayer = find(R.id.btn_player);
        sbProgress = find(R.id.sb_progress);
        // 与 updateProgress() 统一使用 0..1000 归一化刻度，SeekBar 默认 max=100 会导致进度错位
        if (sbProgress != null) sbProgress.setMax(1000);
        root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        ViewGroup playerContainer = find(R.id.player_container);
        if (playerContainer != null) playerContainer.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        MobilePlayerAnim.attachPressScale(ivPlayPause, ivBottomPlay, ivDanmu, ivLock,
                ivFullscreen, ivPlayerTimer, ivPlayerAudio, find(R.id.iv_player_cast),
                find(R.id.iv_player_scale));
        updateSleepTimerText();
    }

    private <T extends View> T find(int id) {
        return root.findViewById(id);
    }

    private void bindActions() {
        // 单击显隐 / 双击播放 / 长按三倍速 / 滑动进度与亮度音量统一由 MobilePlayerGestures 接管，
        // 直接绑定在共享播放器上，避免预览态监听或父容器点击拦截导致控制栏无法唤出。
        if (ivPlayPause != null) ivPlayPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                api.togglePlay();
                updatePlayIcon();
                scheduleHideControls(CONTROLS_HIDE_DELAY);
            }
        });
        if (ivBottomPlay != null) ivBottomPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                api.togglePlay();
                updatePlayIcon();
                scheduleHideControls(CONTROLS_HIDE_DELAY);
            }
        });
        bindClick(R.id.iv_prev, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shiftSeries(-1);
            }
        });
        bindClick(R.id.iv_next, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shiftSeries(1);
            }
        });
        bindClick(R.id.btn_episodes, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showEpisodePicker();
            }
        });
        bindClick(R.id.btn_settings, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSettings();
            }
        });
        bindClick(R.id.btn_speed, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSpeedPicker();
            }
        });
        bindClick(R.id.btn_player, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                api.cyclePlayer();
                scheduleHideControls(CONTROLS_HIDE_DELAY);
            }
        });
        bindClick(R.id.btn_refresh, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restartPlayback();
            }
        });
        bindClick(R.id.btn_replay, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                seekRelative(0L, true);
            }
        });
        bindClick(R.id.btn_intro, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                seekRelative(0L, true);
            }
        });
        bindClick(R.id.btn_outro, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MyVideoView vv = api.videoView();
                long dur = vv == null ? 0L : Math.max(0L, vv.getDuration());
                seekRelative(Math.max(0L, dur - 120000L), true);
            }
        });
        bindClick(R.id.btn_subtitle, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSubtitleMenu();
            }
        });
        bindClick(R.id.iv_player_timer, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSleepTimerMenu();
            }
        });
        bindClick(R.id.iv_player_audio, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTrackMenu();
            }
        });
        bindClick(R.id.iv_player_scale, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showScalePicker();
            }
        });
        bindClick(R.id.iv_player_cast, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCast();
            }
        });
        if (ivDanmu != null) {
            ivDanmu.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleDanmu();
                }
            });
            ivDanmu.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    api.showDanmuOptions();
                    return true;
                }
            });
        }
        if (ivLock != null) ivLock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                controlsLocked = !controlsLocked;
                if (controlsLocked) {
                    setControlsVisible(true);
                } else {
                    applyControlsVisibility();
                    scheduleHideControls(CONTROLS_HIDE_DELAY);
                }
            }
        });
        View exit = ivFullscreen != null ? ivFullscreen : find(R.id.iv_back);
        if (exit != null) exit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitFullscreen();
            }
        });
        bindClick(R.id.iv_back, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitFullscreen();
            }
        });
        if (sbProgress != null) {
            sbProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    MyVideoView v = api.videoView();
                    if (v != null && v.getDuration() > 0) {
                        long target = (long) (v.getDuration() * (progress / 1000f));
                        if (tvCurTime != null) tvCurTime.setText(MobileUi.formatTime(target));
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                    seeking = true;
                    scheduleHideControls(CONTROLS_HIDE_DELAY);
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    seeking = false;
                    MyVideoView v = api.videoView();
                    if (v != null && v.getDuration() > 0) {
                        long target = (long) (v.getDuration() * (seekBar.getProgress() / 1000f));
                        v.seekTo(target);
                        MobilePlayProgressSync.clearSuppression();
                    }
                    scheduleHideControls(CONTROLS_HIDE_DELAY);
                }
            });
        }
    }

    private void bindClick(int id, View.OnClickListener listener) {
        View v = find(id);
        if (v != null) v.setOnClickListener(listener);
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        applyControlsVisibility();
        if (visible) {
            scheduleHideControls(CONTROLS_HIDE_DELAY);
        } else {
            cancelHideControls();
        }
    }

    /** 按容器内容控制显隐：左侧比例/投屏锁定时隐藏，右侧弹幕/锁屏容器常驻，弹幕单独隐藏。 */
    private void applyControlsVisibility() {
        boolean showAll = controlsVisible && !controlsLocked;
        MobilePlayerAnim.setControlsVisible(playerTop, showAll, true);
        MobilePlayerAnim.setControlsVisible(playerBottomBar, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerBottom, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerFunctions, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerSideLeft, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerSideRight, controlsVisible, false);
        MobilePlayerAnim.setControlsVisible(ivDanmu, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerCenter, showAll, false);
        if (ivLock != null) {
            ivLock.setImageResource(controlsLocked ? R.drawable.ic_mobile_lock : R.drawable.ic_mobile_unlock);
        }
        MobilePlayerAnim.setControlsVisible(ivLock, controlsVisible, false);
        updatePlayIcon();
    }

    private void scheduleHideControls(long delay) {
        cancelHideControls();
        if (canAutoHideControls()) {
            hideScheduled = true;
            handler.postDelayed(hideControls, delay);
        }
    }

    /** 播放真正开始/恢复后补挂自动隐藏计时，避免切集或刷新后控制栏一直不消失。 */
    private void ensureHideScheduled() {
        if (hideScheduled) return;
        if (canAutoHideControls()) {
            hideScheduled = true;
            handler.postDelayed(hideControls, CONTROLS_HIDE_DELAY);
        }
    }

    private boolean canAutoHideControls() {
        MyVideoView v = api.videoView();
        return controlsVisible && !controlsLocked
                && !dialogShowing && !episodesShowing
                && (sideMenu == null || !sideMenu.isShowing())
                && v != null && v.isPlaying();
    }

    private void cancelHideControls() {
        handler.removeCallbacks(hideControls);
        hideScheduled = false;
    }

    private void updatePlayIcon() {
        MyVideoView v = api.videoView();
        boolean playing = v != null && v.isPlaying();
        int res = playing ? R.drawable.ic_mobile_pause : R.drawable.ic_mobile_play;
        if (ivPlayPause != null) ivPlayPause.setImageResource(res);
        if (ivBottomPlay != null) ivBottomPlay.setImageResource(res);
    }

    private void updateDanmuIcon() {
        if (ivDanmu == null) return;
        ivDanmu.setImageResource(DanmuHelper.isOpen() ? R.drawable.ic_mobile_danmu : R.drawable.ic_mobile_danmu_off);
    }

    private void toggleDanmu() {
        boolean next = !DanmuHelper.isOpen();
        DanmuHelper.setOpen(next);
        MobileDanmuController c = api.danmuController();
        if (c != null) {
            if (next) {
                c.applySettings(true);
                c.startIfReady();
            } else {
                c.toggle();
            }
        }
        MobilePlayerShare.setDanmuVisible(next);
        updateDanmuIcon();
        MobileUi.toast(activity, next ? "弹幕已开启" : "弹幕已关闭");
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void refreshTitle() {
        VodInfo vod = api.vodInfo();
        lastTitleKey = titleKeyOf(vod);
        if (tvTitle != null && vod != null) {
            // 第一行「名称 · 集数」，第二行（tv_player_resolution）仅显示分辨率
            String name = vod.name == null ? "" : vod.name.trim();
            String title = MobileUi.titleLine(name, episodeLabel(vod));
            if (!title.equals(tvTitle.getText().toString())) tvTitle.setText(title);
        }
        if (tvClock != null) {
            tvClock.setText(new java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                    .format(new java.util.Date()));
        }
        updatePlayerLabel();
        updateResolution();
    }

    private static String titleKeyOf(VodInfo vod) {
        if (vod == null) return "";
        return (vod.name == null ? "" : vod.name) + "|"
                + (vod.playFlag == null ? "" : vod.playFlag) + "|" + vod.playIndex;
    }

    /** 当前播放集数名称（第X集 / EP01 / 正片等），无则返回空串。 */
    private static String episodeLabel(VodInfo vod) {
        try {
            List<VodInfo.VodSeries> series = vod == null || vod.seriesMap == null
                    || TextUtils.isEmpty(vod.playFlag) ? null : vod.seriesMap.get(vod.playFlag);
            if (series != null && vod.playIndex >= 0 && vod.playIndex < series.size()) {
                VodInfo.VodSeries vs = series.get(vod.playIndex);
                if (vs != null && vs.name != null) return vs.name.trim();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private void updateClock() {
        if (tvClock != null) {
            tvClock.setText(new java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                    .format(new java.util.Date()));
        }
    }

    private void updatePlayerLabel() {
        if (tvBtnPlayer == null) return;
        String label = MobilePlayerSettingsSheet.getPlayerLabel();
        if (!label.equals(tvBtnPlayer.getText().toString())) tvBtnPlayer.setText(label);
    }

    /** 点播全屏左上角第二行：当前播放集数 + 与详情页预览一致的 [宽X高] 分辨率。 */
    private void updateResolution() {
        if (tvResolution == null) return;
        MyVideoView v = api.videoView();
        int[] size = v == null ? null : v.getVideoSize();
        String res = "";
        if (size != null && size.length >= 2 && size[0] > 0 && size[1] > 0) {
            res = "[" + size[0] + "X" + size[1] + "]";
        }
        if (!res.equals(tvResolution.getText().toString())) tvResolution.setText(res);
    }

    private void updateProgress() {
        MyVideoView v = api.videoView();
        if (v == null) return;
        long position = Math.max(0L, v.getCurrentPosition());
        long duration = Math.max(0L, v.getDuration());
        if (!seeking && sbProgress != null) {
            sbProgress.setProgress(duration > 0 ? (int) Math.min(1000L, position * 1000L / duration) : 0);
        }
        if (tvCurTime != null) tvCurTime.setText(MobileUi.formatTime(position));
        if (tvTotalTime != null) tvTotalTime.setText(duration > 0 ? MobileUi.formatTime(duration) : "--:--");
        VodInfo vod = api.vodInfo();
        // 集数/线路切换后同步刷新左上角标题（影片名 + 当前集数）
        if (vod != null && !titleKeyOf(vod).equals(lastTitleKey)) {
            refreshTitle();
        }
        updateResolution();
        updatePlayerLabel();
        if (episodesShowing && vod != null) {
            String flag = vod.playFlag == null ? "" : vod.playFlag;
            if (!flag.equals(lastDrawerFlag) || vod.playIndex != lastDrawerIndex) {
                refreshEpisodeDrawer();
            }
        }
        updatePlayIcon();
        updateDanmuIcon();
    }

    /* ==================== 定时关闭 ==================== */

    private void showSleepTimerMenu() {
        List<String> options = new ArrayList<String>();
        options.add("关闭定时");
        options.add("15 分钟");
        options.add("30 分钟");
        options.add("60 分钟");
        options.add("90 分钟");
        sideMenu.show("定时关闭", options, sleepOptionIndex(),
                new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        int minutes;
                        switch (which) {
                            case 1: minutes = 15; break;
                            case 2: minutes = 30; break;
                            case 3: minutes = 60; break;
                            case 4: minutes = 90; break;
                            default: minutes = 0; break;
                        }
                        setSleepTimer(minutes * 60L * 1000L);
                        MobileUi.toast(activity, minutes <= 0 ? "已关闭定时"
                                : ("将在 " + minutes + " 分钟后暂停播放"));
                    }
                });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private int sleepOptionIndex() {
        long minutes = sleepRemainMs / 60000L;
        if (minutes <= 0) return 0;
        if (minutes <= 15) return 1;
        if (minutes <= 30) return 2;
        if (minutes <= 60) return 3;
        return 4;
    }

    private void setSleepTimer(long ms) {
        handler.removeCallbacks(sleepTicker);
        sleepRemainMs = Math.max(0L, ms);
        updateSleepTimerText();
        if (sleepRemainMs > 0L) handler.postDelayed(sleepTicker, 1000L);
    }

    private void updateSleepTimerText() {
        if (tvPlayerTimer == null) return;
        if (sleepRemainMs <= 0L) {
            tvPlayerTimer.setText("00:00");
            return;
        }
        long totalSec = (sleepRemainMs + 999L) / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) {
            tvPlayerTimer.setText(String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s));
        } else {
            tvPlayerTimer.setText(String.format(Locale.getDefault(), "%02d:%02d", m, s));
        }
    }

    /* ==================== 选集 / 清晰度 / 播放控制 ==================== */

    private void shiftSeries(int delta) {
        VodInfo vod = api.vodInfo();
        if (vod == null || vod.seriesMap == null || TextUtils.isEmpty(vod.playFlag)) return;
        List<VodInfo.VodSeries> list = vod.seriesMap.get(vod.playFlag);
        if (list == null || list.isEmpty()) return;
        int next = vod.playIndex + delta;
        if (next < 0 || next >= list.size()) {
            MobileUi.toast(activity, delta < 0 ? "已经是第一集" : "已经是最后一集");
            return;
        }
        api.selectSeries(next);
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    /** 右侧选集抽屉：横向线路标签 + 自适应剧集网格，与原 MobilePlayActivity.panel_episodes 一致。 */
    private void initEpisodeDrawer() {
        panelEpisodes = find(R.id.panel_episodes);
        rvFlags = find(R.id.rv_flags);
        rvSeries = find(R.id.rv_series);
        if (panelEpisodes != null && panelEpisodes.getLayoutParams() != null) {
            int longSide = Math.max(activity.getResources().getDisplayMetrics().widthPixels,
                    activity.getResources().getDisplayMetrics().heightPixels);
            panelEpisodes.getLayoutParams().width =
                    Math.min(MobileUi.dp(activity, 340), (int) (longSide * 0.42f));
        }
        bindClick(R.id.iv_episodes_close, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideEpisodeDrawer();
            }
        });
        if (rvFlags == null || rvSeries == null) return;
        flagAdapter = new ChipAdapter(ChipAdapter.STYLE_PLAYER_CHIP);
        rvFlags.setLayoutManager(new LinearLayoutManager(activity, RecyclerView.HORIZONTAL, false));
        rvFlags.setAdapter(flagAdapter);
        flagAdapter.setOnItemClickListener(new ChipAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                api.switchFlag(position);
                refreshEpisodeDrawer();
            }
        });
        seriesAdapter = new SeriesAdapter(true, 12f);
        MobileSeriesLayout.bind(rvSeries, seriesAdapter, 12f);
        seriesAdapter.setOnItemClickListener(new SeriesAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                hideEpisodeDrawer();
                api.selectSeries(position);
            }
        });
    }

    private void refreshEpisodeDrawer() {
        final VodInfo vod = api.vodInfo();
        if (vod == null || flagAdapter == null || seriesAdapter == null) return;
        List<String> names = new ArrayList<String>();
        int selected = 0;
        if (vod.seriesFlags != null) {
            for (int i = 0; i < vod.seriesFlags.size(); i++) {
                VodInfo.VodSeriesFlag f = vod.seriesFlags.get(i);
                names.add(f.name);
                boolean sel = f.name != null && f.name.equals(vod.playFlag);
                f.selected = sel;
                if (sel) selected = i;
            }
        }
        if (names.isEmpty() && vod.seriesMap != null) {
            int i = 0;
            for (String key : vod.seriesMap.keySet()) {
                names.add(key);
                if (key.equals(vod.playFlag)) selected = i;
                i++;
            }
        }
        flagAdapter.setData(names);
        flagAdapter.setSelectedIndex(selected);
        List<VodInfo.VodSeries> series = vod.seriesMap == null || TextUtils.isEmpty(vod.playFlag)
                ? null : vod.seriesMap.get(vod.playFlag);
        if (series == null) series = new ArrayList<VodInfo.VodSeries>();
        for (int i = 0; i < series.size(); i++) {
            if (series.get(i) != null) series.get(i).selected = i == vod.playIndex;
        }
        seriesAdapter.setData(series, vod.playIndex);
        MobileSeriesLayout.invalidate(rvSeries);
        TextView tvCount = find(R.id.tv_episode_count);
        if (tvCount != null) tvCount.setText("共 " + series.size() + " 集");
        lastDrawerFlag = vod.playFlag == null ? "" : vod.playFlag;
        lastDrawerIndex = vod.playIndex;
    }

    private void showEpisodePicker() {
        final VodInfo vod = api.vodInfo();
        if (vod == null || vod.seriesMap == null || vod.seriesMap.isEmpty()) {
            MobileUi.toast(activity, "暂无选集");
            return;
        }
        if (sideMenu != null) sideMenu.hide();
        if (panelEpisodes == null) {
            // 兼容布局缺失：仍以右侧抽屉兜底
            List<String> flags = new ArrayList<String>();
            if (vod.seriesFlags != null) {
                for (VodInfo.VodSeriesFlag f : vod.seriesFlags) flags.add(f.name);
            }
            if (flags.isEmpty()) flags.addAll(vod.seriesMap.keySet());
            sideMenu.show("选择线路", flags, Math.max(0, flags.indexOf(vod.playFlag)),
                    new MobileUi.OnChoice() {
                        @Override
                        public void onChoice(int which) {
                            if (which >= 0 && which < flags.size()) api.switchFlag(which);
                        }
                    });
            return;
        }
        refreshEpisodeDrawer();
        if (panelScrim != null) panelScrim.setVisibility(View.VISIBLE);
        panelEpisodes.setVisibility(View.VISIBLE);
        episodesShowing = true;
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void hideEpisodeDrawer() {
        episodesShowing = false;
        if (panelEpisodes != null) panelEpisodes.setVisibility(View.GONE);
        if (panelScrim != null) panelScrim.setVisibility(View.GONE);
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void seekRelative(long positionMs, boolean resume) {
        MyVideoView v = api.videoView();
        if (v == null || positionMs < 0L) return;
        int state = v.getCurrentPlayState();
        if (state == VideoView.STATE_PLAYBACK_COMPLETED
                || state == VideoView.STATE_ERROR
                || state == VideoView.STATE_IDLE) {
            // 播放完成/出错后 seekTo()/start() 均不生效：重建播放器从头（或指定位置）重新加载
            pendingSeekMs = positionMs > 0L ? positionMs : -1L;
            restartPlaybackWithRebuild("正在重新播放…", positionMs <= 0L);
            return;
        }
        v.seekTo(positionMs);
        if (resume) {
            if (state == VideoView.STATE_PAUSED) {
                v.resume();
            } else {
                v.start();
            }
        }
        MobilePlayProgressSync.clearSuppression();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    /** 刷新 / 切换内核统一走整实例重建，避免旧解码器异步释放与新实例竞争。 */
    public void restartPlayback() {
        restartPlaybackWithRebuild("正在重新加载…", false);
    }

    /**
     * 切换播放内核 / 卡死自愈：不再原地 release 复用旧 VideoView（IjkPlayer.release 为异步释放，
     * 会与新解码器/Surface 竞争导致永久卡住），改为重建全新播放器实例并重新挂载到全屏容器。
     */
    public void restartPlaybackWithRebuild() {
        restartPlaybackWithRebuild("正在重新加载…", false);
    }

    /** 全屏内切换剧集/线路后调用：切线路时已重建好空闲播放器，新地址一到立即启动、不再等待冷却。 */
    public void playSwitchedEpisode() {
        String url = api.currentPlayUrl();
        if (TextUtils.isEmpty(url)) url = MobilePlayerShare.getCurrentUrl();
        MyVideoView fresh = switchedFreshView;
        switchedFreshView = null;
        if (fresh != null && api.videoView() == fresh && !TextUtils.isEmpty(url)) {
            handler.removeCallbacks(delayedRestart);
            pendingRestartView = null;
            pendingRestartUrl = null;
            pendingRestartHeaders = null;
            HashMap<String, String> headers = currentSafeHeaders();
            if (startFreshUrl(fresh, url, headers, false)) {
                MobilePlayerShare.setCurrentMedia(url, headers);
                showTipTimed("正在加载…", 60000L);
                updateDanmuIcon();
                updateProgress();
                updatePlayIcon();
                return;
            }
        }
        restartPlaybackWithRebuild("正在加载…", false);
    }

    private HashMap<String, String> currentSafeHeaders() {
        HashMap<String, String> headers = MobilePlayerShare.getCurrentHeaders();
        if (headers == null || headers.isEmpty()) headers = api.currentHeaders();
        // IjkPlayer.setDataSource 会原地移除 User-Agent/Format，必须传副本
        return (headers == null || headers.isEmpty()) ? null : new HashMap<String, String>(headers);
    }

    private boolean startFreshUrl(MyVideoView v, String url, HashMap<String, String> headers, boolean fromStart) {
        try {
            if (fromStart) api.clearCurrentProgress();
            if (headers != null && !headers.isEmpty()) v.setUrl(url, new HashMap<String, String>(headers));
            else v.setUrl(url);
            v.start();
            switching = false;
            lastRestartAtMs = SystemClock.uptimeMillis();
            stallSinceMs = 0L;
            return true;
        } catch (Throwable ignored) {
            switching = false;
            MobileUi.toast(activity, "播放失败，请切换线路重试");
            return false;
        }
    }

    private void restartPlaybackWithRebuild(String tip, boolean fromStart) {
        String url = api.currentPlayUrl();
        if (TextUtils.isEmpty(url)) url = MobilePlayerShare.getCurrentUrl();
        // 优先取 MobilePlayerShare 里保存的完整请求头副本（未被 IJK 消费改动过）
        HashMap<String, String> headers = MobilePlayerShare.getCurrentHeaders();
        if (headers == null || headers.isEmpty()) headers = api.currentHeaders();
        // 复制一份请求头：IjkPlayer.setDataSource 会原地移除 User-Agent/Format，
        // 直接复用同一 HashMap 会让下一次重建拿到不完整 headers 而卡在 PREPARING
        HashMap<String, String> safeHeaders = (headers == null || headers.isEmpty())
                ? null : new HashMap<String, String>(headers);
        if (TextUtils.isEmpty(url)) {
            MobileUi.toast(activity, "暂无可刷新的播放地址");
            return;
        }
        handler.removeCallbacks(delayedRestart);
        pendingRestartView = null;
        pendingRestartUrl = null;
        pendingRestartHeaders = null;
        pendingRestartFromStart = fromStart;
        switchedFreshView = null;
        if (gestures != null) {
            gestures.detach();
            gestures = null;
        }
        MyVideoView fresh = api.rebuildPlayer();
        if (fresh == null) {
            MobileUi.toast(activity, "播放器重建失败");
            return;
        }
        host.replacePlayer(fresh, api.danmuView());
        bindFullscreenGestures();
        try {
            fresh.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(
                    MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0)));
            fresh.setSpeed(MobilePlayerSettingsSheet.getSpeed());
        } catch (Throwable ignored) {
        }
        applyCutoutSafeArea(null);
        pendingRestartView = fresh;
        pendingRestartUrl = url;
        pendingRestartHeaders = safeHeaders;
        MobilePlayerShare.setCurrentMedia(url, safeHeaders);
        showTipTimed(TextUtils.isEmpty(tip) ? "正在重新加载…" : tip, 60000L);
        lastRestartAtMs = SystemClock.uptimeMillis();
        stallSinceMs = 0L;
        loadingSinceMs = 0L;
        loadTimeoutReportedAtMs = 0L;
        // IjkPlayer.release() 在后台线程异步释放旧解码器，90ms 内立刻重建易与旧实例
        // 竞争解码器/Surface 导致永久卡在 PREPARING；放宽到 260ms 给旧实例释放留足时间
        handler.removeCallbacks(delayedRestart);
        handler.postDelayed(delayedRestart, 260L);
        updateDanmuIcon();
        updateProgress();
        updatePlayIcon();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    /** 重播/片尾跳转在播放器重建后就绪时执行一次 pendingSeek。 */
    private void applyPendingSeek() {
        if (pendingSeekMs < 0L) return;
        MyVideoView v = api.videoView();
        if (v == null) {
            pendingSeekMs = -1L;
            return;
        }
        int state = v.getCurrentPlayState();
        if (state == VideoView.STATE_PREPARED
                || state == VideoView.STATE_PLAYING
                || state == VideoView.STATE_PAUSED) {
            long dur = v.getDuration();
            long target = dur > 0L ? Math.min(pendingSeekMs, dur) : pendingSeekMs;
            pendingSeekMs = -1L;
            try {
                v.seekTo(target);
            } catch (Throwable ignored) {
            }
            MobilePlayProgressSync.clearSuppression();
        }
    }

    /** 看门狗：长时间无时长（PREPARING/BUFFERING 卡死）时自动重建播放器自愈。 */
    private void checkPlaybackStall() {
        MyVideoView v = api.videoView();
        if (v == null || pendingRestartView != null || pendingSeekMs >= 0L) {
            stallSinceMs = 0L;
            return;
        }
        long now = SystemClock.uptimeMillis();
        int state = v.getCurrentPlayState();
        boolean waiting = (state == VideoView.STATE_PREPARING || state == VideoView.STATE_BUFFERING)
                && v.getDuration() <= 0L && !v.isPlaying();
        if (!waiting) {
            stallSinceMs = 0L;
            if (v.isPlaying() && v.getDuration() > 0L) autoRebuildCount = 0;
            return;
        }
        if (stallSinceMs == 0L) {
            stallSinceMs = now;
            return;
        }
        if (now - stallSinceMs < STALL_TIMEOUT_MS) return;
        if (now - lastRestartAtMs < REBUILD_COOLDOWN_MS) return;
        if (autoRebuildCount >= MAX_AUTO_REBUILD) {
            stallSinceMs = now;
            return;
        }
        autoRebuildCount++;
        stallSinceMs = 0L;
        lastRestartAtMs = now;
        restartPlaybackWithRebuild();
    }

    /**
     * 播放未顺畅时（切线路等待地址、重新缓冲、加载失败）显示实时网速与等待时长；
     * 一旦 isPlaying 且拿到时长，立即隐藏网速与加载提示。
     */
    private void updateLoadingFeedback() {
        MyVideoView v = api.videoView();
        int state = v == null ? VideoView.STATE_IDLE : v.getCurrentPlayState();
        boolean smooth = !switching && pendingRestartView == null
                && v != null && v.isPlaying() && v.getDuration() > 0L
                && state != VideoView.STATE_ERROR;
        boolean loading = switching || pendingRestartView != null
                || state == VideoView.STATE_PREPARING || state == VideoView.STATE_BUFFERING
                || (v != null && v.getDuration() <= 0L && state != VideoView.STATE_PAUSED
                    && state != VideoView.STATE_PLAYBACK_COMPLETED && state != VideoView.STATE_IDLE
                    && state != VideoView.STATE_ERROR);
        long now = SystemClock.uptimeMillis();
        if (smooth || !loading) {
            switchingSinceMs = 0L;
            loadingSinceMs = 0L;
            loadTimeoutReportedAtMs = 0L;
            if (tvNetSpeed != null) tvNetSpeed.setVisibility(View.GONE);
            if (smooth) hideTip();
            return;
        }
        if (loadingSinceMs == 0L) loadingSinceMs = now;
        // 总超时：长时间拿不到画面时明确提示失败，避免一直停在「正在加载…」且无任何反馈
        if (now - loadingSinceMs >= 18000L) {
            switching = false;
            switchingSinceMs = 0L;
            loadTimeoutReportedAtMs = now;
            if (tvNetSpeed != null) tvNetSpeed.setVisibility(View.GONE);
            showTipTimed("该线路加载超时，请切换线路或点击刷新", 15000L);
            return;
        }
        if (loadTimeoutReportedAtMs > 0L) return;
        if (tvNetSpeed != null && tvNetSpeed.getVisibility() != View.VISIBLE) {
            tvNetSpeed.setVisibility(View.VISIBLE);
            lastNetBytes = 0L;
            lastNetTime = 0L;
            updateNetSpeed();
        }
        if (switching || pendingRestartView != null) {
            if (switchingSinceMs == 0L) switchingSinceMs = now;
            long waited = (now - switchingSinceMs) / 1000L;
            if (tvTip != null) {
                tvTip.setText(waited >= 3 ? "正在加载… " + waited + "s" : "正在加载…");
                tvTip.setVisibility(View.VISIBLE);
            }
        }
    }

    /** 每秒按系统累计接收流量差值换算实时网速（与直播全屏一致）。 */
    private void updateNetSpeed() {
        if (tvNetSpeed == null || tvNetSpeed.getVisibility() != View.VISIBLE) return;
        try {
            long bytes = android.net.TrafficStats.getTotalRxBytes();
            long now = System.currentTimeMillis();
            if (lastNetTime > 0L && now > lastNetTime && bytes >= lastNetBytes) {
                double kbPerSec = (bytes - lastNetBytes) * 1000.0 / (now - lastNetTime) / 1024.0;
                tvNetSpeed.setText("当前网速 " + (kbPerSec >= 1024.0
                        ? String.format(java.util.Locale.getDefault(), "%.1fM/s", kbPerSec / 1024.0)
                        : String.format(java.util.Locale.getDefault(), "%.0fK/s", kbPerSec)));
            } else {
                tvNetSpeed.setText("当前网速 --K/s");
            }
            lastNetBytes = bytes;
            lastNetTime = now;
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 全屏内换集 / 播完续播 ==================== */

    /**
     * 全屏内切换剧集/线路：立即取消旧请求遗留的重启计划并释放旧解码器，
     * 当场重建一个空闲播放器；新地址到达后直接 setUrl/start，不再等待前面的线路或固定冷却。
     */
    public void onSwitchingEpisode() {
        handler.removeCallbacks(delayedRestart);
        pendingRestartView = null;
        pendingRestartUrl = null;
        pendingRestartHeaders = null;
        pendingRestartFromStart = false;
        switchedFreshView = null;
        pendingSeekMs = -1L;
        stallSinceMs = 0L;
        autoRebuildCount = 0;
        switching = true;
        switchingSinceMs = SystemClock.uptimeMillis();
        loadingSinceMs = 0L;
        loadTimeoutReportedAtMs = 0L;
        if (gestures != null) {
            gestures.detach();
            gestures = null;
        }
        MyVideoView fresh = api.rebuildPlayer();
        if (fresh != null) {
            host.replacePlayer(fresh, api.danmuView());
            switchedFreshView = fresh;
            bindFullscreenGestures();
            try {
                fresh.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(
                        MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0)));
                fresh.setSpeed(MobilePlayerSettingsSheet.getSpeed());
            } catch (Throwable ignored) {
            }
            applyCutoutSafeArea(null);
        }
        controlsLocked = false;
        setControlsVisible(true);
        refreshTitle();
        showTipTimed("正在加载…", 60000L);
        updateLoadingFeedback();
        updatePlayIcon();
    }

    /** 全屏播放完成：有下一集自动续播；最后一集提示并保留控制栏方便重播。 */
    public void onPlaybackCompleted() {
        if (pendingRestartView != null) return;
        VodInfo vod = api.vodInfo();
        boolean hasNext = false;
        if (vod != null && vod.seriesMap != null && !TextUtils.isEmpty(vod.playFlag)) {
            List<VodInfo.VodSeries> list = vod.seriesMap.get(vod.playFlag);
            hasNext = list != null && vod.playIndex + 1 >= 0 && vod.playIndex + 1 < list.size();
        }
        if (hasNext) {
            controlsLocked = false;
            setControlsVisible(true);
            showTipTimed("正在播放下一集…", 8000L);
            shiftSeries(1);
            return;
        }
        controlsLocked = false;
        setControlsVisible(true);
        updatePlayIcon();
        updateProgress();
        MobileUi.toast(activity, "播放结束");
    }

    public void onPlaybackError() {
        switching = false;
        switchedFreshView = null;
        updatePlayIcon();
        controlsLocked = false;
        setControlsVisible(true);
        showTipTimed("播放失败，请切换线路或点击刷新", 15000L);
        updateLoadingFeedback();
    }

    public void onPlaybackStarted() {
        switching = false;
        switchedFreshView = null;
        stallSinceMs = 0L;
        loadingSinceMs = 0L;
        loadTimeoutReportedAtMs = 0L;
        autoRebuildCount = 0;
        hideTip();
        if (tvNetSpeed != null) tvNetSpeed.setVisibility(View.GONE);
        ensureHideScheduled();
    }

    public void onEpisodeNeedsParse() {
        controlsLocked = false;
        setControlsVisible(true);
        showTipTimed("该线路需要解析，请在设置中点击「解析」", 6000L);
    }

    public void showParseTip() {
        showTipTimed("正在解析播放地址…", 15000L);
    }

    public void hideParseTip() {
        hideTip();
    }

    private void openExternalPlayer() {
        String url = api.currentPlayUrl();
        if (TextUtils.isEmpty(url)) {
            MobileUi.toast(activity, "当前没有播放地址");
            return;
        }
        try {
            VodInfo vod = api.vodInfo();
            boolean ok = PlayerHelper.runExternalPlayer(MobilePrefs.getInt(HawkConfig.PLAY_TYPE, 2),
                    activity, url, vod == null ? "" : vod.name, "", api.currentHeaders(),
                    api.videoView() == null ? 0L : api.videoView().getCurrentPosition());
            if (!ok) MobileUi.toast(activity, "未安装对应的外部播放器");
        } catch (Throwable ignored) {
            MobileUi.toast(activity, "无法调用外部播放器");
        }
    }

    /* ==================== 音轨 ==================== */

    private void showTrackMenu() {
        MyVideoView v = api.videoView();
        if (v == null) return;
        final AbstractPlayer player = v.getMediaPlayer();
        if (player == null) {
            MobileUi.toast(activity, "播放器尚未就绪");
            return;
        }
        final com.github.tvbox.osc.player.TrackInfo info;
        if (player instanceof com.github.tvbox.osc.player.IjkMediaPlayer) {
            info = ((com.github.tvbox.osc.player.IjkMediaPlayer) player).getTrackInfo();
        } else if (player instanceof com.github.tvbox.osc.player.ExoPlayer) {
            info = ((com.github.tvbox.osc.player.ExoPlayer) player).getTrackInfo();
        } else {
            info = null;
        }
        if (info == null || info.getAudio() == null || info.getAudio().isEmpty()) {
            MobileUi.toast(activity, "当前视频没有可切换的音轨");
            return;
        }
        final List<com.github.tvbox.osc.player.TrackInfoBean> audios = info.getAudio();
        List<String> names = new ArrayList<String>();
        int checked = 0;
        for (int i = 0; i < audios.size(); i++) {
            com.github.tvbox.osc.player.TrackInfoBean bean = audios.get(i);
            String label = TextUtils.isEmpty(bean.name) ? ("音轨 " + (i + 1)) : bean.name;
            if (!TextUtils.isEmpty(bean.language)) label += " (" + bean.language + ")";
            names.add(label);
            if (bean.selected) checked = i;
        }
        final String cacheKey = subtitleCacheKey();
        sideMenu.show("选择音轨", names, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which < 0 || which >= audios.size()) return;
                try {
                    com.github.tvbox.osc.player.TrackInfoBean bean = audios.get(which);
                    if (player instanceof com.github.tvbox.osc.player.IjkMediaPlayer) {
                        ((com.github.tvbox.osc.player.IjkMediaPlayer) player).setTrack(bean.trackId, cacheKey);
                    } else if (player instanceof com.github.tvbox.osc.player.ExoPlayer) {
                        ((com.github.tvbox.osc.player.ExoPlayer) player).setTrack(bean, cacheKey);
                    }
                    MobileUi.toast(activity, "音轨已切换");
                } catch (Throwable ignored) {
                    MobileUi.toast(activity, "音轨切换失败");
                }
            }
        });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    /* ==================== 设置弹层 ==================== */

    private void showSettings() {
        cancelHideControls();
        AlertDialog dialog = MobilePlayerSettingsSheet.showSide(activity, new MobilePlayerSettingsSheet.Listener() {
            @Override
            public void onPlayerChanged(int option) {
                api.applyPlayerOption(option);
            }

            @Override
            public void onScaleChanged(int scale) {
                MyVideoView v = api.videoView();
                if (v != null) v.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(scale));
                api.syncPlayerCfg();
            }

            @Override
            public void onSpeedChanged(float speed) {
                MyVideoView v = api.videoView();
                if (v != null) v.setSpeed(speed);
            }

            @Override
            public void onAction(int action) {
                switch (action) {
                    case MobilePlayerSettingsSheet.ACTION_INTRO:
                        seekRelative(0L, true);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_OUTRO:
                        MyVideoView v = api.videoView();
                        long dur = v == null ? 0L : Math.max(0L, v.getDuration());
                        seekRelative(Math.max(0L, dur - 120000L), true);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_REPLAY:
                        seekRelative(0L, true);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_REFRESH:
                        restartPlayback();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_DANMU:
                        api.showDanmuOptions();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_SUBTITLE:
                        showSubtitleMenu();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_TRACK:
                        showTrackMenu();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_PARSE:
                        api.reparseCurrent();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_CAST:
                        showCast();
                        break;
                    default:
                        break;
                }
            }
        });
        if (dialog != null) {
            dialogShowing = true;
            dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override
                public void onDismiss(DialogInterface d) {
                    dialogShowing = false;
                    onPanelClosed();
                }
            });
        } else {
            dialogShowing = false;
        }
    }

    private void showSpeedPicker() {
        final float[] values = MobilePlayerSettingsSheet.getSpeedValues();
        List<String> labels = new ArrayList<String>();
        for (String label : MobilePlayerSettingsSheet.getSpeedLabels()) labels.add(label);
        MyVideoView v = api.videoView();
        float current = v == null ? 1f : v.getSpeed();
        int checked = 0;
        for (int i = 0; i < values.length; i++) {
            if (Math.abs(values[i] - current) < 0.01f) checked = i;
        }
        sideMenu.show("播放倍速", labels, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which >= 0 && which < values.length && api.videoView() != null) {
                    api.videoView().setSpeed(values[which]);
                    MobilePlayerSettingsSheet.setSpeed(values[which]);
                }
            }
        });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void showScalePicker() {
        final String[] labels = {"默认", "16:9", "4:3", "填充", "裁剪"};
        int saved = MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0);
        sideMenu.show("画面比例", Arrays.asList(labels),
                Math.max(0, Math.min(labels.length - 1, saved)), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.PLAY_SCALE, which);
                        MyVideoView v = api.videoView();
                        if (v != null) v.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(which));
                        api.syncPlayerCfg();
                    }
                });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void showCast() {
        MyVideoView v = api.videoView();
        long pos = v == null ? 0 : Math.max(0L, v.getCurrentPosition());
        String title = api.vodInfo() == null ? "" : api.vodInfo().name;
        MobileCastSheet.show(activity, title, api.currentPlayUrl(), api.currentHeaders(), pos,
                new MobileCastSheet.OnReturnPosition() {
                    @Override
                    public void onReturnPosition(long positionMs) {
                        MyVideoView vv = api.videoView();
                        if (vv != null && positionMs > 0) vv.seekTo(positionMs);
                    }
                });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    /* ==================== 字幕 ==================== */

    private String subtitleCacheKey() {
        VodInfo vod = api.vodInfo();
        return api.sourceKey() + "_" + (vod == null ? "" : vod.id);
    }

    private com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView subtitleView() {
        View v = root.findViewById(R.id.subtitle_view);
        return v instanceof com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView
                ? (com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView) v : null;
    }

    private void showSubtitleMenu() {
        List<String> options = new ArrayList<String>();
        options.add("搜索在线字幕");
        options.add("导入本地字幕");
        options.add("关闭字幕");
        sideMenu.show("字幕设置", options, 0, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which == 0) searchSubtitle();
                else if (which == 1) pickLocalSubtitle();
                else closeSubtitle();
            }
        });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void pickLocalSubtitle() {
        // 应用内紧凑文件浏览器：从内部存储开始手动选择字幕文件，
        // 不再限制固定目录，也不调起横屏下显示过大的系统文件选择页
        MobileSubtitleLocalPicker.show(activity, new MobileSubtitleLocalPicker.OnPickListener() {
            @Override
            public void onPick(String path) {
                loadLocalSubtitle(path);
            }
        });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void loadLocalSubtitle(final String path) {
        MobileSubtitleHelper.load(path, subtitleCacheKey(), subtitleView(),
                new MobileSubtitleHelper.Callback<String>() {
                    @Override
                    public void onResult(String value) {
                        MobileUi.toast(activity,
                                TextUtils.isEmpty(value) ? "字幕加载失败" : "字幕已加载");
                        setControlsVisible(true);
                    }
                });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void closeSubtitle() {
        com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView view = subtitleView();
        if (view == null) return;
        view.setVisibility(View.GONE);
        view.reset();
        view.clearSubtitleCache();
        MobileUi.toast(activity, "字幕已关闭");
    }

    private void showTipTimed(String text, long delayMillis) {
        if (tvTip == null) return;
        tvTip.setText(text);
        tvTip.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideTipRunnable);
        handler.postDelayed(hideTipRunnable, delayMillis);
    }

    private void hideTip() {
        handler.removeCallbacks(hideTipRunnable);
        if (tvTip != null) tvTip.setVisibility(View.GONE);
    }

    private void searchSubtitle() {
        final VodInfo vod = api.vodInfo();
        String name = vod == null ? "" : vod.name;
        if (TextUtils.isEmpty(name)) {
            MobileUi.toast(activity, "暂无片名，可手动输入关键字搜索");
        }
        // 参考 TV 端 SearchSubtitleDialog：支持手动输入/修改关键字并展示结果列表
        MobileSubtitleSearchDialog.show(activity, name, new MobileSubtitleSearchDialog.OnPickListener() {
            @Override
            public void onPick(Subtitle subtitle) {
                loadSubtitleItem(subtitle);
            }
        });
    }

    private void loadSubtitleItem(final Subtitle subtitle) {
        MobileSubtitleHelper.listFiles(subtitle, new MobileSubtitleHelper.Callback<List<Subtitle>>() {
            @Override
            public void onResult(final List<Subtitle> files) {
                if (files == null || files.isEmpty()) {
                    MobileUi.toast(activity, "该字幕无可用文件");
                    return;
                }
                if (files.size() == 1) {
                    resolveAndLoad(files.get(0));
                    return;
                }
                List<String> names = new ArrayList<String>();
                for (Subtitle f : files) names.add(f.getName());
                sideMenu.show("选择字幕文件", names, 0, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        if (which >= 0 && which < files.size()) resolveAndLoad(files.get(which));
                    }
                });
            }
        });
    }

    private void resolveAndLoad(final Subtitle subtitle) {
        MobileSubtitleHelper.resolveUrl(subtitle, new MobileSubtitleHelper.Callback<String>() {
            @Override
            public void onResult(String url) {
                if (TextUtils.isEmpty(url)) {
                    MobileUi.toast(activity, "字幕地址解析失败");
                    return;
                }
                MobileSubtitleHelper.load(url, subtitleCacheKey(), subtitleView(),
                        new MobileSubtitleHelper.Callback<String>() {
                            @Override
                            public void onResult(String path) {
                                MobileUi.toast(activity,
                                        TextUtils.isEmpty(path) ? "字幕加载失败" : "字幕已加载");
                            }
                        });
            }
        });
    }

    /** 供详情页弹幕设置中的「手动搜索弹幕源」复用右侧抽屉。 */
    public MobilePlayerSideMenu sideMenu() {
        return sideMenu;
    }

    /** 返回键优先关闭右侧抽屉与选集面板。 */
    public boolean onBackPressed() {
        if (episodesShowing) {
            hideEpisodeDrawer();
            return true;
        }
        if (sideMenu != null && sideMenu.isShowing()) {
            sideMenu.hide();
            return true;
        }
        return false;
    }

    public void exitFullscreen() {
        api.onExitFullscreen();
        host.exit(null);
    }
}
