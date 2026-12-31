package com.luoqi.mobile.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.bean.ParseBean;
import com.github.tvbox.osc.bean.Subtitle;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.dlna.CastDevice;
import com.github.tvbox.osc.dlna.CastVideo;
import com.github.tvbox.osc.dlna.DLNACastManager;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.MD5;
import com.github.tvbox.osc.util.PlayerHelper;
import com.github.tvbox.osc.util.SubtitleHelper;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.google.gson.JsonObject;
import com.luoqi.core.MediaInfoBridge;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.ChipAdapter;
import com.luoqi.mobile.adapter.SeriesAdapter;
import com.luoqi.mobile.util.MobileDanmuController;
import com.luoqi.mobile.util.MobileDanmuMatcher;
import com.luoqi.mobile.util.MobileDoubleTapHelper;
import com.luoqi.mobile.util.MobileParseHelper;
import com.luoqi.mobile.util.MobilePlayProgressSync;
import com.luoqi.mobile.util.MobilePlayerSettingsSheet;
import com.luoqi.mobile.util.MobilePlayerAnim;
import com.luoqi.mobile.util.MobilePlayerShare;
import com.luoqi.mobile.util.MobilePrefs;
import com.luoqi.mobile.util.MobileSeriesLayout;
import com.luoqi.mobile.util.MobileSubtitleHelper;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import master.flame.danmaku.ui.widget.DanmakuView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;

import xyz.doikki.videoplayer.player.ProgressManager;
import xyz.doikki.videoplayer.player.VideoView;

/**
 * 手机端播放页：竖屏时上视频下选集，横屏自动全屏；支持进度记忆、历史记录、倍速与自动下一集。
 */
public class MobilePlayActivity extends BaseMobileActivity {
    private static final String EXTRA_LANDSCAPE = "start_landscape";
    private static final String EXTRA_FROM_DETAIL = "from_detail";
    private MyVideoView videoView;
    private VideoView.SimpleOnStateChangeListener playStateListener;
    private boolean handedOff = false;
    private boolean handedToDetail = false;
    private FrameLayout playerContainer;
    private LinearLayout panelEpisodes;
    private LinearLayout playerTop;
    private LinearLayout playerBottom;
    private View playerBottomBar;
    private View playerSideRight;
    private View playerSideLeft;
    private ImageView ivPlayPause;
    private ImageView ivBottomPlay;
    private ImageView ivFullscreen;
    private ImageView ivPlayerScale;
    private ImageView ivPlayerCast;
    private ImageView ivPlayerTimer;
    private ImageView ivPlayerAudio;
    private ImageView ivPlayerDanmu;
    private View panelScrim;
    private View panelMenu;
    private TextView tvMenuTitle;
    private LinearLayout llMenuItems;
    private boolean controlsVisible = true;
    private static final long CONTROLS_HIDE_DELAY = 4000L;
    private TextView tvPlayerTimer;
    private TextView tvPlayerClock;
    private TextView btnPlayer;
    private TextView btnSpeed;
    private SeekBar sbProgress;
    private TextView tvCurTime;
    private TextView tvTotalTime;
    private TextView tvGestureTip;
    private TextView tvPlayerTitle;
    private TextView tvResolution;
    private TextView tvTip;
    private View playerFunctions;
    private ImageView ivPrev;
    private ImageView ivNext;
    private ImageView ivLock;
    private boolean controlsLocked = false;
    private RecyclerView rvFlags;
    private RecyclerView rvSeries;

    private SourceViewModel sourceViewModel;
    private ChipAdapter flagAdapter;
    private SeriesAdapter seriesAdapter;
    private VodInfo vodInfo;
    private String sourceKey;
    private String progressKey;
    private String inheritProgressKey = "";
    private long inheritProgress = 0;
    private MobilePlayProgressSync.Anchor inheritAnchor;
    private long lastAnchorSaveAt = 0L;
    private long durationMs = 0;
    private boolean userSeeking = false;
    private boolean released = false;
    private long sleepRemainMs = 0;
    private String currentPlayUrl = "";
    private HashMap<String, String> currentHeaders;
    private MediaInfoBridge.Provider mediaProvider;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable sleepTicker = new Runnable() {
        @Override
        public void run() {
            sleepRemainMs -= 1000L;
            if (sleepRemainMs <= 0) {
                sleepRemainMs = 0;
                updateSleepTimerText();
                if (videoView != null && videoView.isPlaying()) {
                    videoView.pause();
                }
                updatePlayIcon(false);
                MobileUi.toast(MobilePlayActivity.this, "定时关闭已到，已暂停播放");
                return;
            }
            updateSleepTimerText();
            handler.postDelayed(this, 1000);
        }
    };

    private final Runnable clockTicker = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 30000);
        }
    };

    // 扩展能力：弹幕 / 字幕 / 解析 / 投屏 / 清晰度 / 音轨
    private DanmakuView danmuView;
    private SimpleSubtitleView subtitleView;
    private MobileDanmuController danmuController;
    private MobileParseHelper parseHelper;
    private DLNACastManager castManager;
    private String currentSubtitleCacheKey;
    private String pendingDanmuName;
    private String pendingDanmuEpisode;
    private int retryCount = 0;
    private static final int MAX_RETRY = 8;
    private boolean autoSwitchLine;
    /** 本轮自动换线已尝试过的线路，避免来回切同一线路形成死循环。 */
    private final java.util.HashSet<String> triedLineFlags = new java.util.HashSet<>();
    /** 本轮是否已尝试切换播放器（IJK <-> EXO）兜底。 */
    private boolean autoRetryPlayerSwitched = false;
    /** 自动换线切播放器时临时覆盖 buildPlayerCfg 的 pl，不污染用户持久配置。 */
    private int retryPlayerOverride = -1;

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            updateProgressUi();
            // 播放中定期落盘统一锚点，保证随时切源/退出都能续播准确位置
            long now = SystemClock.uptimeMillis();
            if (!released && videoView != null && videoView.isPlaying()
                    && now - lastAnchorSaveAt >= 5000L) {
                lastAnchorSaveAt = now;
                long pos = videoView.getCurrentPosition();
                if (pos > 0) saveUnifiedAnchor(pos);
            }
            handler.postDelayed(this, 500);
        }
    };

    private final Runnable hideControlsRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isPanelShowing()) return;
            if (videoView != null && videoView.isPlaying()) {
                controlsVisible = false;
                applyControlsVisibility();
            }
        }
    };

    @Override
    protected boolean forceDefaultFontScale() {
        return true;
    }

    public static Intent createIntent(Context context) {
        return createIntent(context, false);
    }

    public static Intent createIntent(Context context, boolean landscape) {
        Intent intent = new Intent(context, MobilePlayActivity.class);
        if (landscape) intent.putExtra(EXTRA_LANDSCAPE, true);
        // 来自详情页：退出全屏时把播放器交还给详情页预览，避免重新解析/缓冲
        intent.putExtra(EXTRA_FROM_DETAIL, true);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!EventBus.getDefault().isRegistered(this)) EventBus.getDefault().register(this);
        // 播放页即全屏播放：使用 SENSOR_LANDSCAPE 跟随手机横屏左右翻转（正向/反向横屏）。
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        setContentView(R.layout.activity_mobile_play);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        MobileUi.applyFullscreenCutout(this);
        MobileUi.resetWindowTransform(this);

        vodInfo = App.getInstance().getVodInfo();
        if (vodInfo == null || vodInfo.seriesMap == null || vodInfo.seriesMap.isEmpty()) {
            MobileUi.toast(this, "播放信息已失效，请返回重新打开");
            finish();
            return;
        }
        sourceKey = TextUtils.isEmpty(vodInfo.sourceKey) ? "" : vodInfo.sourceKey;
        if (TextUtils.isEmpty(vodInfo.playFlag) || vodInfo.seriesMap.get(vodInfo.playFlag) == null) {
            vodInfo.playFlag = String.valueOf(vodInfo.seriesMap.keySet().toArray()[0]);
        }
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || series.isEmpty()) {
            MobileUi.toast(this, "该影片暂无可播放剧集");
            finish();
            return;
        }
        if (vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) {
            vodInfo.playIndex = 0;
        }

        initViews();
        initPlayer();
        initEpisodes();
        sourceViewModel = new ViewModelProvider(this).get(SourceViewModel.class);
        sourceViewModel.playResult.observe(this, new Observer<JSONObject>() {
            @Override
            public void onChanged(JSONObject info) {
                handlePlayResult(info);
            }
        });
        mediaProvider = new MediaInfoBridge.Provider() {
            @Override
            public JsonObject getMediaInfo() {
                return buildMediaInfo();
            }
        };
        MediaInfoBridge.setProvider(mediaProvider);
        applyFullscreenUi();
        String key = buildProgressKey();
        boolean fromDetail = getIntent() != null && getIntent().getBooleanExtra(EXTRA_FROM_DETAIL, false);
        boolean canReuse = fromDetail
                && usesTextureRender()
                && MobilePlayerShare.isHandingOff()
                && MobilePlayerShare.OWNER_PLAY.equals(MobilePlayerShare.getOwner())
                && MobilePlayerShare.peek() == videoView
                && MobilePlayerShare.isUsableFor(key);
        MobilePlayerShare.setHandingOff(false);
        MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_PLAY);
        if (canReuse) {
            // 直接复用详情页预览中的播放器：画面连续，无需重新解析与缓冲
            progressKey = key;
            reuseSharedPlayer();
        } else {
            playEpisode(vodInfo.playIndex);
        }
    }

    /** 全屏实际使用的渲染方式是否为 TextureView（跨页面移动播放器仅在纹理渲染下安全）。 */
    private boolean usesTextureRender() {
        try {
            JSONObject cfg = buildPlayerCfg();
            return cfg.optInt("pr", 0) == 0;
        } catch (Throwable ignored) {
            return MobilePlayerShare.isTextureRender();
        }
    }

    /** 与详情页预览一致的进度 key 规则。 */
    private String buildProgressKey() {
        if (vodInfo == null || vodInfo.seriesMap == null || TextUtils.isEmpty(vodInfo.playFlag)) return "";
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) return "";
        VodInfo.VodSeries vs = series.get(vodInfo.playIndex);
        return sourceKey + vodInfo.id + vodInfo.playFlag + vodInfo.playIndex + vs.name;
    }

    /** 复用详情页预览正在播放的播放器：只刷新界面与配置，不重新取流、不重新缓冲。 */
    private void reuseSharedPlayer() {
        if (videoView == null || vodInfo == null) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) return;
        VodInfo.VodSeries vs = series.get(vodInfo.playIndex);
        currentPlayUrl = MobilePlayerShare.getCurrentUrl();
        currentHeaders = MobilePlayerShare.getCurrentHeaders();
        String name = vodInfo.name == null ? "" : vodInfo.name;
        if (tvPlayerTitle != null) tvPlayerTitle.setText(buildEpisodeTitle(name, vs.name));
        refreshSeries();
        refreshFlags();
        try {
            PlayerHelper.updateCfg(videoView, buildPlayerCfg());
        } catch (Throwable ignored) {
        }
        try {
            videoView.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(
                    MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0)));
        } catch (Throwable ignored) {
        }
        videoView.setProgressKey(progressKey);
        videoView.clearArtwork();
        MobilePlayerShare.setContentKey(progressKey);
        if (danmuController != null) danmuController.bind();
        updateDanmuIcon();
        // 详情页预览的弹幕已经在滚动：直接沿用（不重置、不重新解析），只有尚未加载时才走搜索
        if (danmuController == null || !danmuController.hasDanmu()) {
            String sharedDanmu = MobilePlayerShare.getDanmuSource();
            updateDanmuSearchInfo(TextUtils.isEmpty(sharedDanmu) ? "" : sharedDanmu);
        } else {
            danmuController.startIfReady();
        }
        durationMs = videoView.getDuration();
        if (durationMs > 0 && tvTotalTime != null) {
            tvTotalTime.setText(MobileUi.formatTime(durationMs));
        }
        // 严格沿用预览页的播放/暂停状态：预览暂停时进入全屏保持暂停，不自动起播
        boolean playWhenReady = MobilePlayerShare.isPlayWhenReady();
        try {
            int state = videoView.getCurrentPlayState();
            if (playWhenReady) {
                if (state == VideoView.STATE_PAUSED) {
                    videoView.resume();
                } else if (state == VideoView.STATE_PREPARED || state == VideoView.STATE_BUFFERING
                        || state == VideoView.STATE_BUFFERED) {
                    videoView.start();
                }
            } else if (videoView.isPlaying()) {
                videoView.pause();
            }
        } catch (Throwable ignored) {
        }
        boolean playing = videoView.isPlaying();
        updatePlayIcon(playWhenReady);
        if (playing) {
            hideTip();
            try {
                videoView.setSpeed(MobilePlayerSettingsSheet.getSpeed());
            } catch (Throwable ignored) {
            }
        } else if (!playWhenReady) {
            hideTip();
        } else {
            showLoadingTip("开始缓存，请稍候…");
        }
        if (danmuController != null) danmuController.startIfReady();
        if (subtitleView != null) subtitleView.start();
        updateProgressUi();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
        // 兜底：个别机型跨页面移动 TextureView 后画面未继续推进时，自动重新起播（不常见）
        final long posAtReuse = videoView.getCurrentPosition();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (released || handedOff || videoView == null) return;
                try {
                    if (videoView.getCurrentPlayState() == VideoView.STATE_PLAYING
                            && videoView.getCurrentPosition() <= posAtReuse
                            && !TextUtils.isEmpty(currentPlayUrl)) {
                        startPlay(currentPlayUrl, currentHeaders);
                    }
                } catch (Throwable ignored) {
                }
            }
        }, 1500L);
    }

    private JsonObject buildMediaInfo() {
        JsonObject info = new JsonObject();
        if (videoView == null) return info;
        try {
            int playState = videoView.getCurrentPlayState();
            int state;
            if (videoView.isPlaying()) state = 3;
            else if (playState == VideoView.STATE_BUFFERING) state = 1;
            else if (playState == VideoView.STATE_PAUSED || playState == VideoView.STATE_PREPARED
                    || playState == VideoView.STATE_BUFFERED) state = 2;
            else state = -1;
            info.addProperty("state", state);
            info.addProperty("speed", videoView.getSpeed());
            info.addProperty("duration", videoView.getDuration());
            info.addProperty("position", videoView.getCurrentPosition());
            info.addProperty("url", currentPlayUrl == null ? "" : currentPlayUrl);
            String title = "";
            String artist = "";
            String artwork = "";
            if (vodInfo != null) {
                title = TextUtils.isEmpty(vodInfo.name) ? "" : vodInfo.name;
                if (!TextUtils.isEmpty(vodInfo.playFlag)) {
                    List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
                    if (series != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
                        artist = series.get(vodInfo.playIndex).name == null ? "" : series.get(vodInfo.playIndex).name;
                    }
                }
                artwork = TextUtils.isEmpty(vodInfo.pic) ? "" : vodInfo.pic;
            }
            info.addProperty("title", title);
            info.addProperty("artist", artist);
            info.addProperty("artwork", artwork);
        } catch (Throwable ignored) {
        }
        return info;
    }

    private void initViews() {
        playerContainer = findViewById(R.id.player_container);
        videoView = MobilePlayerShare.getOrCreate(this);
        MobilePlayerShare.attach(playerContainer, videoView);
        // 共享弹幕视图跟随播放器一起挂载：从详情页进入全屏时直接搬过来，不重建、不重载弹幕
        MobilePlayerShare.getOrCreateDanmuView(this);
        MobilePlayerShare.attachDanmu(playerContainer);
        // 全屏页始终允许显示弹幕（详情页可能因封面占位把共享弹幕层隐藏过，这里必须恢复）
        MobilePlayerShare.setDanmuVisible(true);
        panelEpisodes = findViewById(R.id.panel_episodes);
        playerTop = findViewById(R.id.player_top);
        playerBottom = findViewById(R.id.player_bottom);
        playerBottomBar = findViewById(R.id.player_bottom_bar);
        playerSideRight = findViewById(R.id.player_side_right);
        playerSideLeft = findViewById(R.id.player_side_left);
        ivPlayPause = findViewById(R.id.iv_play_pause);
        ivBottomPlay = findViewById(R.id.iv_bottom_play);
        ivFullscreen = findViewById(R.id.iv_fullscreen);
        ivPlayerScale = findViewById(R.id.iv_player_scale);
        ivPlayerCast = findViewById(R.id.iv_player_cast);
        ivPlayerTimer = findViewById(R.id.iv_player_timer);
        ivPlayerAudio = findViewById(R.id.iv_player_audio);
        ivPlayerDanmu = findViewById(R.id.iv_player_danmu);
        tvPlayerTimer = findViewById(R.id.tv_player_timer);
        tvPlayerClock = findViewById(R.id.tv_player_clock);
        btnPlayer = findViewById(R.id.btn_player);
        btnSpeed = findViewById(R.id.btn_speed);
        sbProgress = findViewById(R.id.sb_progress);
        tvCurTime = findViewById(R.id.tv_cur_time);
        tvTotalTime = findViewById(R.id.tv_total_time);
        tvGestureTip = findViewById(R.id.tv_gesture_tip);
        tvPlayerTitle = findViewById(R.id.tv_player_title);
        tvResolution = findViewById(R.id.tv_player_resolution);
        tvTip = findViewById(R.id.tv_player_tip);
        playerFunctions = findViewById(R.id.player_functions);
        ivPrev = findViewById(R.id.iv_prev);
        ivNext = findViewById(R.id.iv_next);
        ivLock = findViewById(R.id.iv_player_lock);
        rvFlags = findViewById(R.id.rv_flags);
        rvSeries = findViewById(R.id.rv_series);
        panelScrim = findViewById(R.id.panel_scrim);
        panelMenu = findViewById(R.id.panel_menu);
        tvMenuTitle = findViewById(R.id.tv_menu_title);
        llMenuItems = findViewById(R.id.ll_menu_items);
        // 右侧面板宽度自适应：约横屏宽度 42%，最大 340dp，让长选集名可两列折行完整显示
        int longSide = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        int panelWidth = Math.min(MobileUi.dp(this, 340), (int) (longSide * 0.42f));
        if (panelEpisodes != null && panelEpisodes.getLayoutParams() != null) {
            ViewGroup.LayoutParams lp = panelEpisodes.getLayoutParams();
            lp.width = panelWidth;
            panelEpisodes.setLayoutParams(lp);
        }
        if (panelMenu != null && panelMenu.getLayoutParams() != null) {
            ViewGroup.LayoutParams lp = panelMenu.getLayoutParams();
            lp.width = panelWidth;
            panelMenu.setLayoutParams(lp);
        }

        int[] icons = {R.id.iv_back, R.id.iv_player_timer, R.id.iv_player_audio,
                R.id.iv_player_scale, R.id.iv_player_cast, R.id.iv_player_lock,
                R.id.iv_player_danmu, R.id.iv_prev, R.id.iv_next, R.id.iv_play_pause, R.id.iv_bottom_play,
                R.id.iv_fullscreen, R.id.iv_episodes_close, R.id.iv_menu_close};
        for (int id : icons) {
            ImageView icon = findViewById(id);
            if (icon != null) icon.setColorFilter(Color.WHITE);
        }
        MobilePlayerAnim.attachPressScale(ivPlayPause, ivBottomPlay, ivFullscreen,
                findViewById(R.id.iv_player_danmu), findViewById(R.id.iv_player_lock),
                findViewById(R.id.iv_player_scale), findViewById(R.id.iv_player_cast),
                findViewById(R.id.iv_prev), findViewById(R.id.iv_next));
        updatePlayerButton();
        ivPlayPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlay();
            }
        });
        if (ivBottomPlay != null) ivBottomPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlay();
            }
        });
        findViewById(R.id.iv_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        if (ivPrev != null) ivPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                playRelativeEpisode(-1);
            }
        });
        if (ivNext != null) ivNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                playRelativeEpisode(1);
            }
        });
        if (ivLock != null) ivLock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                controlsLocked = !controlsLocked;
                applyControlLock();
            }
        });
        if (ivPlayerDanmu != null) {
            ivPlayerDanmu.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleDanmu();
                }
            });
            ivPlayerDanmu.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showDanmuOptions();
                    return true;
                }
            });
            ivPlayerDanmu.setContentDescription("弹幕开关（长按调整时间偏移或重新匹配）");
        }
        if (ivPlayerScale != null) ivPlayerScale.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseScale();
            }
        });
        if (ivPlayerCast != null) ivPlayerCast.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCastMenu();
            }
        });
        if (ivPlayerAudio != null) ivPlayerAudio.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTrackMenu();
            }
        });
        if (ivPlayerTimer != null) ivPlayerTimer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSleepTimerMenu();
            }
        });
        if (tvPlayerTimer != null) tvPlayerTimer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSleepTimerMenu();
            }
        });
        if (ivFullscreen != null) ivFullscreen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitFullscreen();
            }
        });
        if (panelScrim != null) panelScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hidePanels();
            }
        });
        bindClick(R.id.iv_episodes_close, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hidePanels();
            }
        });
        bindClick(R.id.iv_menu_close, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hidePanels();
            }
        });
        initPlayerGestures();
        sbProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    tvCurTime.setText(MobileUi.formatTime(progress));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                userSeeking = false;
                MobilePlayProgressSync.clearSuppression();
                if (videoView != null) {
                    videoView.seekTo(seekBar.getProgress());
                }
            }
        });
        initExtendedViews();
        applyControlLock();
    }

    /** 绑定底部功能栏与弹幕/字幕视图。 */
    private void initExtendedViews() {
        autoSwitchLine = MobilePrefs.getBool(HawkConfig.AUTO_SWITCH_LINE, true);
        danmuView = MobilePlayerShare.getOrCreateDanmuView(this);
        subtitleView = findViewById(R.id.subtitle_view);
        // 复用共享弹幕控制器（与详情页预览同一个），切全屏不重置弹幕状态
        danmuController = MobilePlayerShare.getDanmuController(this);
        if (danmuController != null) danmuController.bind();
        updateDanmuIcon();
        if (subtitleView != null) {
            subtitleView.setSubtitleDelay(SubtitleHelper.getTimeDelay());
            subtitleView.setTextSize(SubtitleHelper.getTextSize(this));
        }

        bindClick(R.id.btn_player, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cyclePlayer();
            }
        });
        bindClick(R.id.btn_speed, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSpeedMenu();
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
                seekRelative(0, true);
            }
        });
        bindClick(R.id.btn_intro, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                seekRelative(0, true);
            }
        });
        bindClick(R.id.btn_outro, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                seekRelative(Math.max(0, durationMs - 120000), true);
            }
        });
        bindClick(R.id.btn_settings, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPlayerSettingsSheet();
            }
        });
        bindClick(R.id.btn_episodes, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleEpisodePanel();
            }
        });
        bindClick(R.id.btn_subtitle, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSubtitleMenu();
            }
        });
        handler.removeCallbacks(clockTicker);
        handler.post(clockTicker);
    }

    private void updatePlayerButton() {
        if (btnPlayer != null) {
            btnPlayer.setText(MobilePlayerSettingsSheet.getPlayerLabel());
        }
        if (btnSpeed != null) {
            float sp = MobilePlayerSettingsSheet.getSpeed();
            btnSpeed.setText(sp == 1.0f ? "倍数" : (sp + "x"));
        }
    }

    /** 点击左下角内核标签：与详情页预览一致，循环切换 IJK硬解 / IJK软解 / EXO 并重新播放。 */
    private void cyclePlayer() {
        int next = (MobilePlayerSettingsSheet.getPlayerOption() + 1) % 3;
        MobilePlayerSettingsSheet.applyPlayerOption(next);
        MobilePlayerSettingsSheet.syncVodPlayerCfg(vodInfo);
        updatePlayerButton();
        MobileUi.toast(this, "播放器：" + MobilePlayerSettingsSheet.getPlayerLabel());
        if (vodInfo != null) playEpisode(vodInfo.playIndex);
    }

    /** 倍数选择弹窗（与设置面板的倍速选项一致）。 */
    private void showSpeedMenu() {
        final float[] values = MobilePlayerSettingsSheet.getSpeedValues();
        final String[] labels = MobilePlayerSettingsSheet.getSpeedLabels();
        List<String> options = new ArrayList<>();
        int checked = 0;
        float cur = MobilePlayerSettingsSheet.getSpeed();
        for (int i = 0; i < labels.length; i++) {
            options.add(labels[i] + "x");
            if (Math.abs(values[i] - cur) < 0.01f) checked = i;
        }
        showSideMenu("播放倍数", options, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                applyPlaybackSpeed(values[which]);
                MobileUi.toast(MobilePlayActivity.this, "倍速播放：" + labels[which] + "x");
            }
        });
    }

    /** 设置播放速度并持久化。 */
    private void applyPlaybackSpeed(float speed) {
        MobilePlayerSettingsSheet.setSpeed(speed);
        if (videoView != null) {
            try {
                videoView.setSpeed(speed);
            } catch (Throwable ignored) {
            }
        }
        updatePlayerButton();
    }

    private void updateClock() {
        if (tvPlayerClock == null) return;
        try {
            tvPlayerClock.setText(new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date()));
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 定时关闭 ==================== */

    private void showSleepTimerMenu() {
        List<String> options = new ArrayList<>();
        options.add("关闭定时");
        options.add("15 分钟");
        options.add("30 分钟");
        options.add("60 分钟");
        options.add("90 分钟");
        int checked = sleepOptionIndex();
        showSideMenu("定时关闭", options, checked, new MobileUi.OnChoice() {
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
                MobileUi.toast(MobilePlayActivity.this, minutes <= 0 ? "已关闭定时" : ("将在 " + minutes + " 分钟后暂停播放"));
            }
        });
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
        sleepRemainMs = Math.max(0, ms);
        updateSleepTimerText();
        if (sleepRemainMs > 0) handler.postDelayed(sleepTicker, 1000);
    }

    private void updateSleepTimerText() {
        if (tvPlayerTimer == null) return;
        if (sleepRemainMs <= 0) {
            tvPlayerTimer.setText("00:00");
            return;
        }
        long totalSec = (sleepRemainMs + 999) / 1000;
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        if (h > 0) {
            tvPlayerTimer.setText(String.format("%d:%02d:%02d", h, m, s));
        } else {
            tvPlayerTimer.setText(String.format("%02d:%02d", m, s));
        }
    }

    /* ==================== 播放设置 ==================== */

    private void showPlayerSettingsSheet() {
        MobilePlayerSettingsSheet.showSide(this, new MobilePlayerSettingsSheet.Listener() {
            @Override
            public void onPlayerChanged(int option) {
                MobilePlayerSettingsSheet.applyPlayerOption(option);
                MobilePlayerSettingsSheet.syncVodPlayerCfg(vodInfo);
                updatePlayerButton();
                MobileUi.toast(MobilePlayActivity.this, "播放器：" + MobilePlayerSettingsSheet.getPlayerLabel());
                if (vodInfo != null) playEpisode(vodInfo.playIndex);
            }

            @Override
            public void onScaleChanged(int scale) {
                MobilePlayerSettingsSheet.setScale(scale);
                MobilePlayerSettingsSheet.syncVodPlayerCfg(vodInfo);
                if (videoView != null) {
                    try {
                        videoView.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(scale));
                    } catch (Throwable ignored) {
                    }
                }
                MobileUi.toast(MobilePlayActivity.this, "画面缩放：" + PlayerHelper.getScaleName(scale));
            }

            @Override
            public void onSpeedChanged(float speed) {
                MobilePlayerSettingsSheet.setSpeed(speed);
                if (videoView != null) {
                    try {
                        videoView.setSpeed(speed);
                    } catch (Throwable ignored) {
                    }
                }
                MobileUi.toast(MobilePlayActivity.this, "倍速播放：" + speed + "x");
            }

            @Override
            public void onAction(int action) {
                switch (action) {
                    case MobilePlayerSettingsSheet.ACTION_INTRO:
                        seekRelative(0, true);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_OUTRO:
                        seekRelative(Math.max(0, durationMs - 120000), true);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_REPLAY:
                        seekRelative(0, true);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_REFRESH:
                        restartPlayback();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_DANMU:
                        toggleDanmu();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_SUBTITLE:
                        showSubtitleMenu();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_TRACK:
                        showTrackMenu();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_PARSE:
                        manualParse();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_QUALITY:
                        showQualityMenu();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_CAST:
                        showCastMenu();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_EXTERNAL:
                        openExternalPlayer();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_PREV:
                        playRelativeEpisode(-1);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_NEXT:
                        playRelativeEpisode(1);
                        break;
                    default:
                        break;
                }
            }
        });
    }

    private void bindClick(int id, View.OnClickListener listener) {
        View v = findViewById(id);
        if (v != null) v.setOnClickListener(listener);
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        applyControlsVisibility();
        if (visible) {
            scheduleHideControls(CONTROLS_HIDE_DELAY);
        } else {
            handler.removeCallbacks(hideControlsRunnable);
        }
    }

    private void scheduleHideControls(long delay) {
        handler.removeCallbacks(hideControlsRunnable);
        if (controlsVisible && !isPanelShowing() && videoView != null && videoView.isPlaying()) {
            handler.postDelayed(hideControlsRunnable, delay);
        }
    }

    /** 统一刷新控件显隐：锁定时只保留锁图标（且跟随控件显隐，不再常驻），解锁后恢复全部控件。 */
    private void applyControlsVisibility() {
        boolean showAll = controlsVisible && !controlsLocked;
        MobilePlayerAnim.setControlsVisible(playerTop, showAll, true);
        MobilePlayerAnim.setControlsVisible(playerBottomBar, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerBottom, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerFunctions, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerSideRight, showAll, false);
        MobilePlayerAnim.setControlsVisible(ivPlayerDanmu, showAll, false);
        View center = findViewById(R.id.player_center);
        MobilePlayerAnim.setControlsVisible(center, showAll, false);
        MobilePlayerAnim.setControlsVisible(playerSideLeft, controlsVisible, false);
        if (ivLock != null) {
            ivLock.setImageResource(controlsLocked
                    ? R.drawable.ic_mobile_lock
                    : R.drawable.ic_mobile_unlock);
        }
        MobilePlayerAnim.setControlsVisible(ivLock, controlsVisible, false);
    }

    private void applyControlLock() {
        setControlsVisible(true);
        if (controlsLocked) {
            scheduleHideControls(2000L);
        }
    }

    private boolean isPanelShowing() {
        return (panelEpisodes != null && panelEpisodes.getVisibility() == View.VISIBLE)
                || (panelMenu != null && panelMenu.getVisibility() == View.VISIBLE);
    }

    private void hidePanels() {
        if (panelEpisodes != null) panelEpisodes.setVisibility(View.GONE);
        if (panelMenu != null) panelMenu.setVisibility(View.GONE);
        if (panelScrim != null) panelScrim.setVisibility(View.GONE);
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void showPanel(View panel) {
        if (panel == null) return;
        if (panelEpisodes != null) {
            panelEpisodes.setVisibility(panel == panelEpisodes ? View.VISIBLE : View.GONE);
        }
        if (panelMenu != null) {
            panelMenu.setVisibility(panel == panelMenu ? View.VISIBLE : View.GONE);
        }
        if (panelScrim != null) panelScrim.setVisibility(View.VISIBLE);
        controlsVisible = true;
        applyControlsVisibility();
        handler.removeCallbacks(hideControlsRunnable);
    }

    /** 播放器内右侧半透明选择面板（替代居中大弹窗，可点击空白处或关闭按钮取消）。 */
    private void showSideMenu(String title, List<String> items, int checked, final MobileUi.OnChoice callback) {
        if (items == null || items.isEmpty()) {
            MobileUi.toast(this, "暂无可选项");
            return;
        }
        if (panelMenu == null || llMenuItems == null || tvMenuTitle == null) {
            MobileUi.singleChoice(this, title, items, checked, callback);
            return;
        }
        if (checked < 0 || checked >= items.size()) checked = 0;
        llMenuItems.removeAllViews();
        tvMenuTitle.setText(title == null ? "" : title);
        tvMenuTitle.setTextSize(12f);
        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            boolean selected = i == checked;
            TextView tv = new TextView(this);
            tv.setText(items.get(i));
            // 与选集弹层统一为 12sp，整体视觉更一致
            tv.setTextSize(12f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setPadding(MobileUi.dp(this, 12), 0, MobileUi.dp(this, 12), 0);
            tv.setTextColor(selected ? 0xFF4C8DFF : 0xFFE8E8EC);
            tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            tv.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_panel_item_selected
                    : R.drawable.mobile_bg_panel_item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, MobileUi.dp(this, 36));
            lp.bottomMargin = MobileUi.dp(this, 5);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hidePanels();
                    if (callback != null) callback.onChoice(index);
                }
            });
            llMenuItems.addView(tv);
        }
        showPanel(panelMenu);
    }

    private void initPlayer() {
        videoView.setProgressManager(new ProgressManager() {
            @Override
            public void saveProgress(String url, long progress) {
                if (!TextUtils.isEmpty(url) && progress > 0) {
                    CacheManager.save(MD5.string2MD5(url), progress);
                }
            }

            @Override
            public long getSavedProgress(String url) {
                if (TextUtils.isEmpty(url)) return 0;
                Object value = CacheManager.getCache(MD5.string2MD5(url));
                if (value instanceof Long) return (Long) value;
                return 0;
            }
        });
        playStateListener = new VideoView.SimpleOnStateChangeListener() {
            @Override
            public void onPlayStateChanged(int playState) {
                switch (playState) {
                    case VideoView.STATE_PREPARING:
                        showLoadingTip("开始缓存，请稍候…");
                        break;
                    case VideoView.STATE_PREPARED:
                        durationMs = videoView.getDuration();
                        tvTotalTime.setText(MobileUi.formatTime(durationMs));
                        // 已就绪但首帧尚未渲染，继续保持加载提示，直到真正 STATE_PLAYING 才隐藏，避免黑屏
                        showLoadingTip("开始缓存，请稍候…");
                        break;
                    case VideoView.STATE_PLAYING:
                        hideTip();
                        updatePlayIcon(true);
                        try {
                            videoView.setSpeed(MobilePlayerSettingsSheet.getSpeed());
                        } catch (Throwable ignored) {
                        }
                        resetAutoRetryState();
                        if (danmuController != null) danmuController.startIfReady();
                        if (subtitleView != null) subtitleView.start();
                        scheduleHideControls(CONTROLS_HIDE_DELAY);
                        break;
                    case VideoView.STATE_PAUSED:
                        updatePlayIcon(false);
                        break;
                    case VideoView.STATE_BUFFERING:
                        showLoadingTip("开始缓存，请稍候…");
                        break;
                    case VideoView.STATE_BUFFERED:
                        // 缓冲完成到真正出画面之间仍可能有短暂黑屏；仅在已播放时才隐藏
                        if (videoView.isPlaying()) {
                            hideTip();
                        } else {
                            showLoadingTip("开始缓存，请稍候…");
                        }
                        break;
                    case VideoView.STATE_ERROR:
                        updatePlayIcon(false);
                        if (shouldAutoRetry()) {
                            retryCount++;
                            showTipTimed("播放失败，正在自动换线重试（第 " + retryCount + " 次）…", 3000L);
                            handler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    retryPlay();
                                }
                            }, 800);
                        } else {
                            resetAutoRetryState();
                            showTip("播放失败，请切换线路或站点");
                        }
                        break;
                    case VideoView.STATE_PLAYBACK_COMPLETED:
                        updatePlayIcon(false);
                        onPlayCompleted();
                        break;
                    default:
                        break;
                }
            }
        };
        videoView.addOnStateChangeListener(playStateListener);
    }

    private void initEpisodes() {
        flagAdapter = new ChipAdapter(ChipAdapter.STYLE_PLAYER_CHIP);
        rvFlags.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        rvFlags.setAdapter(flagAdapter);
        flagAdapter.setOnItemClickListener(new ChipAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                switchFlag(position);
            }
        });

        seriesAdapter = new SeriesAdapter(true, 12f);
        // 与「线路」「选集」标签统一为 12sp；按词条排版宽度自适应 2 列 / 4 列，长名称折行不截断
        MobileSeriesLayout.bind(rvSeries, seriesAdapter, 12f);
        seriesAdapter.setOnItemClickListener(new SeriesAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                hidePanels();
                playEpisode(position);
            }
        });
        refreshFlags();
        refreshSeries();
    }

    private void refreshFlags() {
        if (vodInfo == null || vodInfo.seriesFlags == null) return;
        List<String> names = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < vodInfo.seriesFlags.size(); i++) {
            VodInfo.VodSeriesFlag flag = vodInfo.seriesFlags.get(i);
            names.add(flag.name);
            boolean sel = flag.name != null && flag.name.equals(vodInfo.playFlag);
            flag.selected = sel;
            if (sel) selected = i;
        }
        flagAdapter.setData(names);
        flagAdapter.setSelectedIndex(selected);
    }

    private void refreshSeries() {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null) series = new ArrayList<>();
        for (int i = 0; i < series.size(); i++) {
            series.get(i).selected = i == vodInfo.playIndex;
        }
        seriesAdapter.setData(series, vodInfo.playIndex);
        MobileSeriesLayout.invalidate(rvSeries);
        TextView tvEpisodeCount = findViewById(R.id.tv_episode_count);
        if (tvEpisodeCount != null) tvEpisodeCount.setText("共 " + series.size() + " 集");
    }

    /** 换线前记录当前播放进度（缓存与实时位置取较大值）与当前集锚点，供换线后映射和继承。 */
    private void captureInheritProgress() {
        try {
            long saved = 0;
            if (!TextUtils.isEmpty(progressKey)) {
                Object v = CacheManager.getCache(MD5.string2MD5(progressKey));
                if (v instanceof Number) saved = ((Number) v).longValue();
            }
            long cur = videoView == null ? 0 : Math.max(0, videoView.getCurrentPosition());
            inheritProgressKey = progressKey;
            inheritProgress = Math.max(saved, cur);
            List<VodInfo.VodSeries> series = vodInfo == null || vodInfo.seriesMap == null ? null
                    : vodInfo.seriesMap.get(vodInfo.playFlag);
            long duration = 0;
            try {
                if (videoView != null) duration = videoView.getDuration();
            } catch (Throwable ignored) {
            }
            inheritAnchor = MobilePlayProgressSync.fromCurrent(series,
                    vodInfo == null ? -1 : vodInfo.playIndex, inheritProgress, duration);
        } catch (Throwable ignored) {
            inheritProgressKey = "";
            inheritProgress = 0;
            inheritAnchor = null;
        }
    }

    /** 换线生成新 progressKey 后把当前进度继承到新线路（不要求清晰度/集名完全一致）。 */
    private void inheritProgressIfNeeded() {
        try {
            if (TextUtils.isEmpty(inheritProgressKey) || TextUtils.isEmpty(progressKey)
                    || inheritProgressKey.equals(progressKey) || inheritProgress <= 0) return;
            MobilePlayProgressSync.applyProgress(progressKey, inheritProgress);
        } catch (Throwable ignored) {
        } finally {
            inheritProgressKey = "";
            inheritProgress = 0;
            inheritAnchor = null;
        }
    }

    private void switchFlag(int position) {
        if (vodInfo == null || vodInfo.seriesFlags == null || position < 0 || position >= vodInfo.seriesFlags.size()) return;
        String newFlag = vodInfo.seriesFlags.get(position).name;
        if (newFlag == null || newFlag.equals(vodInfo.playFlag)) return;
        captureInheritProgress();
        int oldIndex = vodInfo.playIndex;
        List<VodInfo.VodSeries> newList = vodInfo.seriesMap.get(newFlag);
        if (newList == null || newList.isEmpty()) return;
        vodInfo.playFlag = newFlag;
        int newIndex = MobilePlayProgressSync.findBestItemIndex(newList, inheritAnchor, oldIndex);
        refreshFlags();
        playEpisode(newIndex);
    }

    private void playEpisode(int index) {
        playEpisode(index, false);
    }

    /** fromAutoRetry=true 时不重置自动换线状态，避免重试计数被清零导致无限循环。 */
    private void playEpisode(int index, boolean fromAutoRetry) {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        if (!fromAutoRetry) resetAutoRetryState();
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || index < 0 || index >= series.size()) return;
        saveProgress();
        saveHistory();
        // 先释放旧播放器（release 内部会按旧的 progressKey 再保存一次进度），再切换到新的 progressKey
        if (videoView != null) {
            videoView.release();
        }
        vodInfo.playIndex = index;
        VodInfo.VodSeries vs = series.get(index);
        String oldProgressKey = progressKey;
        progressKey = sourceKey + vodInfo.id + vodInfo.playFlag + vodInfo.playIndex + vs.name;
        boolean keyChanged = !TextUtils.equals(oldProgressKey, progressKey);
        if (keyChanged) {
            // 换集/换线后清空已命中的弹幕源，避免把上一集的弹幕复用到当前集
            MobilePlayerShare.setDanmuSource("");
        }
        inheritProgressIfNeeded();
        MobilePlayerShare.setContentKey(progressKey);
        vodInfo.playNote = vs.name;
        String name = vodInfo.name == null ? "" : vodInfo.name;
        tvPlayerTitle.setText(buildEpisodeTitle(name, vs.name));
        refreshSeries();
        PlayerHelper.updateCfg(videoView, buildPlayerCfg());
        if (videoView != null) {
            videoView.clearArtwork();
            videoView.setProgressKey(progressKey);
        }
        durationMs = 0;
        pendingSubtUrl = "";
        pendingSubtKey = "";
        // 同一集切内核/刷新时保留已加载的弹幕源，播放器就绪后按当前进度直接重新准备，不再重新搜索
        if (keyChanged && danmuController != null) danmuController.reset();
        updateDanmuIcon();
        if (subtitleView != null) subtitleView.setVisibility(View.GONE);
        sbProgress.setProgress(0);
        tvCurTime.setText("00:00");
        tvTotalTime.setText("00:00");
        if (tvGestureTip != null) tvGestureTip.setVisibility(View.GONE);
        handler.removeCallbacks(longPressSpeedRunnable);
        gestureLongPressStarted = false;
        gestureSwiping = false;
        showTipTimed("正在获取播放地址…", 20000L);
        sourceViewModel.getPlay(sourceKey, vodInfo.playFlag, progressKey, vs.url, "");
    }

    private JSONObject buildPlayerCfg() {
        JSONObject cfg = new JSONObject();
        try {
            if (vodInfo != null && !TextUtils.isEmpty(vodInfo.playerCfg)) {
                JSONObject saved = new JSONObject(vodInfo.playerCfg);
                Iterator<String> keys = saved.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    cfg.put(key, saved.get(key));
                }
            }
            if (retryPlayerOverride > 0) cfg.put("pl", retryPlayerOverride);
            if (!cfg.has("pl")) cfg.put("pl", MobilePrefs.getInt(HawkConfig.PLAY_TYPE, 2));
            if (!cfg.has("pr")) cfg.put("pr", MobilePrefs.getInt(HawkConfig.PLAY_RENDER, 0));
            if (!cfg.has("ijk")) cfg.put("ijk", Hawk.get(HawkConfig.IJK_CODEC, "硬解码"));
            // 全屏播放默认保持视频原始比例自适应（仅显式选择填充/裁剪时才铺满），避免默认拉伸/裁剪画面
            cfg.put("sc", MobilePlayerSettingsSheet.playerScale(
                    MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0)));
        } catch (Throwable ignored) {
        }
        return cfg;
    }

    private void handlePlayResult(JSONObject info) {
        if (info == null) {
            showTip("获取播放地址失败");
            return;
        }
        String msg = info.optString("msg", "");
        if (!TextUtils.isEmpty(msg)) {
            showTip(msg);
            MobileUi.toast(this, msg);
            return;
        }
        boolean parse = "1".equals(info.optString("parse", "1"));
        boolean jx = "1".equals(info.optString("jx", "0"));
        String playUrl = info.optString("playUrl", "");
        String url = extractUrl(info.opt("url"));
        if (TextUtils.isEmpty(url)) {
            showTip("播放地址为空");
            return;
        }
        HashMap<String, String> headers = getHeaders(info);
        currentHeaders = headers;

        // 记录字幕信息（subt/subtKey/subs），供字幕菜单使用
        pendingSubtUrl = info.optString("subt", "");
        pendingSubtKey = info.optString("subtKey", "");
        if (TextUtils.isEmpty(pendingSubtUrl)) {
            String subs = info.optString("subs", "");
            if (!TextUtils.isEmpty(subs)) pendingSubtUrl = subs;
        }

        // 弹幕：优先用接口返回的 danmaku 文本，否则按片名+集数在线搜索。
        // 注意：必须等 startPlay() 内部的 videoView.release() 执行完之后再处理，
        // 否则首次 prepare 出来的弹幕视图会被紧随其后的 release() 直接销毁。
        String danmaku = info.optString("danmaku", "");

        String direct = playUrl + url;
        if (parse || jx) {
            if (DefaultConfig.isVideoFormat(direct)) {
                startPlay(direct, headers);
            } else {
                startWebParse(direct, headers);
            }
            updateDanmuSearchInfo(danmaku);
            return;
        }
        startPlay(direct, headers);
        updateDanmuSearchInfo(danmaku);
    }

    private String pendingSubtUrl = "";
    private String pendingSubtKey = "";

    /** 记录弹幕搜索所需的片名与集数。 */
    private void updateDanmuSearchInfo(String danmakuText) {
        if (vodInfo == null) return;
        pendingDanmuName = TextUtils.isEmpty(vodInfo.name) ? "" : vodInfo.name;
        String episode = "";
        if (!TextUtils.isEmpty(vodInfo.playFlag)) {
            List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
            if (series != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
                episode = series.get(vodInfo.playIndex).name == null ? "" : series.get(vodInfo.playIndex).name;
            }
        }
        pendingDanmuEpisode = episode;
        // 共享弹幕控制器可能已被重建（例如详情页销毁重建），按需重新获取
        if (danmuController == null || danmuController.isDestroyed()) {
            danmuController = MobilePlayerShare.getDanmuController(this);
            if (danmuController != null) danmuController.bind();
        }
        if (danmuController == null) return;
        if (!TextUtils.isEmpty(danmakuText)) {
            MobilePlayerShare.setDanmuSource(danmakuText);
            if (!danmuController.hasDanmu()) {
                danmuController.check(danmakuText);
            } else {
                danmuController.startIfReady();
            }
        } else if (!TextUtils.isEmpty(MobilePlayerShare.getDanmuSource())) {
            // 本集弹幕源已命中过（切内核 / 详情页移交），直接复用，不再重复搜索
            if (!danmuController.hasDanmu()) {
                danmuController.check(MobilePlayerShare.getDanmuSource());
            } else {
                danmuController.startIfReady();
            }
        } else {
            danmuController.requestDanmuSource(pendingDanmuName, pendingDanmuEpisode, progressKey);
        }
    }

    /** 根据片名与集数搜索弹幕：统一交给共享控制器（内部去重、超时重试，避免与详情页互相取消）。 */
    private void searchDanmu(String name, String episode) {
        if (danmuController == null) return;
        danmuController.requestDanmuSource(name, episode, progressKey);
    }

    private String extractUrl(Object raw) {
        if (raw == null) return "";
        if (raw instanceof JSONArray) {
            JSONArray array = (JSONArray) raw;
            if (array.length() == 0) return "";
            if (array.length() >= 2) {
                String url = array.optString(1, "");
                if (!TextUtils.isEmpty(url)) return url;
            }
            return array.optString(0, "");
        }
        return String.valueOf(raw);
    }

    private HashMap<String, String> getHeaders(JSONObject info) {
        HashMap<String, String> headers = null;
        try {
            Object raw = info.opt("header");
            if (raw == null) raw = info.opt("headers");
            JSONObject obj = null;
            if (raw instanceof JSONObject) {
                obj = (JSONObject) raw;
            } else if (raw instanceof String && ((String) raw).trim().startsWith("{")) {
                obj = new JSONObject((String) raw);
            }
            if (obj != null) {
                headers = new HashMap<>();
                Iterator<String> keys = obj.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    headers.put(key, obj.optString(key, ""));
                }
            }
        } catch (Throwable ignored) {
        }
        return headers;
    }

    private int startPlaySeq = 0;

    private void startPlay(final String url, final HashMap<String, String> headers) {
        if (videoView == null || released) return;
        if (TextUtils.isEmpty(url)) {
            showTip("播放地址为空");
            return;
        }
        currentPlayUrl = url;
        showLoadingTip("开始缓存，请稍候…");
        final int seq = ++startPlaySeq;
        videoView.release();
        MobilePlayerShare.setContentKey(progressKey);
        MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_PLAY);
        MobilePlayerShare.setCurrentMedia(url, headers);
        videoView.setProgressKey(progressKey);
        // 字幕缓存 key：优先接口返回，否则按播放地址
        currentSubtitleCacheKey = TextUtils.isEmpty(pendingSubtKey) ? url : pendingSubtKey;
        if (subtitleView != null) {
            subtitleView.setPlaySubtitleCacheKey(currentSubtitleCacheKey);
            try {
                Object c = CacheManager.getCache(MD5.string2MD5(currentSubtitleCacheKey));
                if (c instanceof String && !TextUtils.isEmpty((String) c)) {
                    MobileSubtitleHelper.load((String) c, currentSubtitleCacheKey, subtitleView, null);
                } else if (!TextUtils.isEmpty(pendingSubtUrl)) {
                    MobileSubtitleHelper.load(pendingSubtUrl, currentSubtitleCacheKey, subtitleView, null);
                }
            } catch (Throwable ignored) {
            }
        }
        // 释放旧解码器/渲染视图后稍等一拍再创建新的，避免切换内核（Exo/IJK）时旧 Surface 尚未释放导致有声无画
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (released || seq != startPlaySeq || videoView == null) return;
                try {
                    if (headers != null && !headers.isEmpty()) {
                        videoView.setUrl(url, headers);
                    } else {
                        videoView.setUrl(url);
                    }
                    videoView.start();
                } catch (Throwable ignored) {
                }
            }
        }, 60L);
    }

    private int tipHideSeq = 0;
    private Runnable tipHideRunnable = null;

    private void cancelTipHide() {
        tipHideSeq++;
        if (tvTip != null && tipHideRunnable != null) tvTip.removeCallbacks(tipHideRunnable);
        tipHideRunnable = null;
    }

    private void hideTip() {
        cancelTipHide();
        if (tvTip != null) tvTip.setVisibility(View.GONE);
    }

    private void showTip(String text) {
        if (tvTip == null) return;
        cancelTipHide();
        tvTip.setText(text);
        tvTip.setVisibility(View.VISIBLE);
    }

    /** 限时提示（默认 2.5 秒）：用于搜索、解析等操作反馈，避免播放中常驻不消失。 */
    private void showTipTimed(String text) {
        showTipTimed(text, 2500L);
    }

    /** 限时提示：显示一段时间后自动消失，代际校验防止旧计时器误隐藏新提示。 */
    private void showTipTimed(final String text, long delayMillis) {
        if (tvTip == null) return;
        showTip(text);
        final int seq = tipHideSeq;
        tipHideRunnable = new Runnable() {
            @Override
            public void run() {
                if (seq != tipHideSeq || tvTip == null) return;
                tvTip.setVisibility(View.GONE);
            }
        };
        tvTip.postDelayed(tipHideRunnable, delayMillis);
    }

    /** 加载 / 缓冲中提示（带省略号的友好文案，避免视频未就绪时黑屏）。 */
    private void showLoadingTip(String text) {
        showTip(text);
    }

    private void updatePlayIcon(boolean playing) {
        int res = playing ? R.drawable.ic_mobile_pause : R.drawable.ic_mobile_play;
        if (ivPlayPause != null) ivPlayPause.setImageResource(res);
        if (ivBottomPlay != null) ivBottomPlay.setImageResource(res);
    }

    private String buildEpisodeTitle(String name, String ep) {
        String base = name == null ? "" : name;
        if (TextUtils.isEmpty(ep)) return base;
        if (ep.startsWith("第") || ep.startsWith("EP") || ep.startsWith("ep")) {
            return base + ep;
        }
        return base + " " + ep;
    }

    private void togglePlay() {
        if (videoView == null) return;
        int state = videoView.getCurrentPlayState();
        if (state == VideoView.STATE_PLAYING) {
            videoView.pause();
        } else if (state == VideoView.STATE_PAUSED) {
            videoView.resume();
        } else if (state == VideoView.STATE_PLAYBACK_COMPLETED) {
            videoView.replay(false);
        } else if (state == VideoView.STATE_ERROR) {
            playEpisode(vodInfo.playIndex);
        } else if (state == VideoView.STATE_IDLE) {
            if (!TextUtils.isEmpty(progressKey)) {
                playEpisode(vodInfo.playIndex);
            }
        } else {
            videoView.start();
        }
    }

    private void onPlayCompleted() {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null) return;
        if (vodInfo.playIndex + 1 < series.size()) {
            playEpisode(vodInfo.playIndex + 1);
        } else {
            MobileUi.toast(this, "播放结束");
        }
    }

    private void updateProgressUi() {
        if (videoView == null) return;
        if (durationMs <= 0) {
            durationMs = videoView.getDuration();
        }
        long pos = videoView.getCurrentPosition();
        if (!userSeeking) {
            if (durationMs > 0) {
                sbProgress.setMax((int) durationMs);
                sbProgress.setProgress((int) Math.max(0, Math.min(pos, durationMs)));
            } else if (pos > 0) {
                sbProgress.setMax((int) pos);
                sbProgress.setProgress((int) pos);
            }
            tvCurTime.setText(MobileUi.formatTime(pos));
        }
        if (durationMs > 0) {
            tvTotalTime.setText(MobileUi.formatTime(durationMs));
        }
        if (tvResolution != null) {
            int[] size = videoView.getVideoSize();
            if (size != null && size.length >= 2 && size[0] > 0 && size[1] > 0) {
                tvResolution.setText("[" + size[0] + "X" + size[1] + "]");
            }
        }
    }

    /** 退出全屏：保存进度并返回影片详情页（不再停留在竖屏全屏播放页）。 */
    private void exitFullscreen() {
        saveProgress();
        saveHistory();
        finish();
    }

    private void applyFullscreenUi() {
        if (ivFullscreen != null) ivFullscreen.setImageResource(R.drawable.ic_mobile_fullscreen_exit);
        hideSystemUi();
        applyControlsVisibility();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void hideSystemUi() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            MobileUi.resetWindowTransform(this);
            hideSystemUi();
            // 窗口焦点稳定后再复位多次，避免旋转/过渡动画结束后仍残留系统缩放或系统字体缩放
            final View decor = getWindow().getDecorView();
            decor.post(new Runnable() {
                @Override
                public void run() {
                    MobileUi.resetWindowTransform(MobilePlayActivity.this);
                }
            });
            decor.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) MobileUi.resetWindowTransform(MobilePlayActivity.this);
                }
            }, 300L);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 全屏下翻转手机（正向/反向横屏）保持沉浸式全屏与控件状态，并复位残留的窗口缩放
        MobileUi.resetWindowTransform(this);
        hideSystemUi();
        if (ivFullscreen != null) ivFullscreen.setImageResource(R.drawable.ic_mobile_fullscreen_exit);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN && controlsVisible && !isPanelShowing()) {
            scheduleHideControls(CONTROLS_HIDE_DELAY);
        }
        return super.dispatchTouchEvent(ev);
    }

    /* ==================== 主流手势：长按 3 倍速 / 左右滑动拖动进度 / 左右半屏上下滑动调亮度音量 ==================== */

    private static final long LONG_PRESS_SPEED_DELAY = 350L;
    private static final float FAST_SPEED = 3.0f;
    private static final int SWIPE_SLOP_DP = 12;
    /** 横向滑过整个画面宽度对应的进度跨度（毫秒）：精度约 1 秒，连续跟手且不在滑动过程中频繁 seek。 */
    private static final long SWIPE_FULL_WIDTH_MS = 90000L;

    private float gestureStartX;
    private float gestureStartY;
    private boolean gestureLongPressStarted = false;
    private boolean gestureSwiping = false;
    private boolean gestureVertical = false;
    private boolean gestureSuppressClick = false;
    private MobileDoubleTapHelper doubleTapHelper;
    private float gestureSpeedBeforeLongPress = 1.0f;
    private long gestureSeekBasePos;
    private long gestureSeekTarget;
    private boolean gestureSeekMoved;
    private boolean gestureBrightness;
    private float gestureStartBrightness;
    private int gestureStartVolume;
    private AudioManager audioManager;
    private final Runnable hideGestureTipRunnable = new Runnable() {
        @Override
        public void run() {
            if (tvGestureTip != null) tvGestureTip.setVisibility(View.GONE);
        }
    };
    private final Runnable longPressSpeedRunnable = new Runnable() {
        @Override
        public void run() {
            if (released || isFinishing() || controlsLocked || isPanelShowing()) return;
            if (videoView == null || !videoView.isPlaying()) return;
            gestureLongPressStarted = true;
            gestureSuppressClick = true;
            try {
                gestureSpeedBeforeLongPress = videoView.getSpeed();
                videoView.setSpeed(FAST_SPEED);
            } catch (Throwable ignored) {
            }
            showGestureTip(true, 0);
            // 三倍速期间持续刷新提示中的播放进度（每 400ms 更新一次）
            handler.removeCallbacks(longPressTipRunnable);
            handler.postDelayed(longPressTipRunnable, 400L);
        }
    };

    /** 长按三倍速期间定时刷新提示文案中的当前播放进度。 */
    private final Runnable longPressTipRunnable = new Runnable() {
        @Override
        public void run() {
            if (released || isFinishing() || !gestureLongPressStarted) return;
            showGestureTip(true, 0);
            handler.postDelayed(this, 400L);
        }
    };

    /** 在播放器画面区绑定手势：双击暂停/播放、单击切换控件、长按开启3倍速、左右滑动拖动进度、左右半屏上下滑动调亮度/音量。 */
    private void initPlayerGestures() {
        if (videoView == null) return;
        if (doubleTapHelper == null) {
            doubleTapHelper = new MobileDoubleTapHelper(this, new MobileDoubleTapHelper.Listener() {
                @Override
                public void onSingleTap() {
                    if (isPanelShowing()) {
                        hidePanels();
                    } else {
                        setControlsVisible(!controlsVisible);
                    }
                }

                @Override
                public void onDoubleTap() {
                    if (!controlsLocked && !isPanelShowing() && !gestureSuppressClick) {
                        togglePlay();
                    }
                }
            });
        }
        videoView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                if (controlsLocked || isPanelShowing()) {
                    doubleTapHelper.cancelPending();
                    return false;
                }
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        gestureStartX = ev.getX();
                        gestureStartY = ev.getY();
                        gestureLongPressStarted = false;
                        gestureSwiping = false;
                        gestureVertical = false;
                        gestureSuppressClick = false;
                        gestureSeekMoved = false;
                        doubleTapHelper.onDown(ev, true);
                        handler.removeCallbacks(longPressSpeedRunnable);
                        handler.removeCallbacks(longPressTipRunnable);
                        handler.removeCallbacks(hideGestureTipRunnable);
                        if (videoView != null && videoView.isPlaying()) {
                            handler.postDelayed(longPressSpeedRunnable, LONG_PRESS_SPEED_DELAY);
                        }
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        doubleTapHelper.onMove(ev);
                        float dx = ev.getX() - gestureStartX;
                        float dy = ev.getY() - gestureStartY;
                        int slop = MobileUi.dp(MobilePlayActivity.this, SWIPE_SLOP_DP);
                        if (!gestureSwiping && !gestureVertical) {
                            if (Math.abs(dx) > slop && Math.abs(dx) >= Math.abs(dy)) {
                                // 判定为水平滑动：取消长按，进入进度拖动预览（滑动过程不 seek，松手一次跳转）
                                handler.removeCallbacks(longPressSpeedRunnable);
                                if (gestureLongPressStarted) restoreSpeedAfterLongPress();
                                gestureSwiping = true;
                                gestureSuppressClick = true;
                                gestureSeekBasePos = videoView != null ? videoView.getCurrentPosition() : 0;
                                gestureSeekTarget = gestureSeekBasePos;
                                gestureSeekMoved = false;
                            } else if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                                // 判定为纵向滑动：左半屏调亮度，右半屏调音量
                                handler.removeCallbacks(longPressSpeedRunnable);
                                if (gestureLongPressStarted) restoreSpeedAfterLongPress();
                                gestureVertical = true;
                                gestureSuppressClick = true;
                                boolean leftHalf = ev.getX() < getWidthOrDefault() / 2f;
                                gestureBrightness = leftHalf;
                                if (leftHalf) {
                                    gestureStartBrightness = currentWindowBrightness();
                                } else {
                                    audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                                    gestureStartVolume = audioManager != null
                                            ? audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
                                }
                            }
                        }
                        if (gestureSwiping && videoView != null) {
                            long dur = durationMs > 0 ? durationMs : videoView.getDuration();
                            if (dur > 0) {
                                float ratio = dx / (float) getWidthOrDefault();
                                long delta = (long) (ratio * SWIPE_FULL_WIDTH_MS);
                                long target = Math.max(0, Math.min(gestureSeekBasePos + delta, dur));
                                if (target != gestureSeekTarget) {
                                    gestureSeekTarget = target;
                                    gestureSeekMoved = true;
                                }
                                showSeekGestureTip(target, dur);
                            }
                            return true;
                        }
                        if (gestureVertical) {
                            int h = playerContainer != null && playerContainer.getHeight() > 0
                                    ? playerContainer.getHeight()
                                    : Math.max(1, getResources().getDisplayMetrics().heightPixels);
                            float ratio = -dy / (float) h;
                            if (gestureBrightness) {
                                float value = Math.max(0.01f, Math.min(1f, gestureStartBrightness + ratio));
                                setWindowBrightness(value);
                                showLevelGestureTip(true, Math.round(value * 100));
                            } else if (audioManager != null) {
                                int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                                int value = Math.max(0, Math.min(max, Math.round(gestureStartVolume + ratio * max)));
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
                                showLevelGestureTip(false, max > 0 ? Math.round(value * 100f / max) : 0);
                            }
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_UP:
                        handler.removeCallbacks(longPressSpeedRunnable);
                        handler.removeCallbacks(longPressTipRunnable);
                        if (gestureLongPressStarted || gestureSwiping || gestureVertical) {
                            doubleTapHelper.cancelPending();
                        } else {
                            doubleTapHelper.onUp(ev, true);
                        }
                        if (gestureLongPressStarted) restoreSpeedAfterLongPress();
                        if (gestureSwiping) {
                            gestureSwiping = false;
                            if (gestureSeekMoved && videoView != null) {
                                // 松手只执行一次 seek，避免滑动过程中连续 seek 造成卡顿
                                videoView.seekTo(gestureSeekTarget);
                                MobilePlayProgressSync.clearSuppression();
                                long dur = durationMs > 0 ? durationMs : videoView.getDuration();
                                showSeekGestureTip(gestureSeekTarget, dur);
                                handler.postDelayed(hideGestureTipRunnable, 600L);
                                gestureSuppressClick = true;
                                return true;
                            }
                        }
                        gestureVertical = false;
                        if (tvGestureTip != null) tvGestureTip.setVisibility(View.GONE);
                        return false;
                    case MotionEvent.ACTION_CANCEL:
                        // 手势被系统取消（如切后台/来电）：不执行 seek，仅恢复状态
                        doubleTapHelper.cancelPending();
                        handler.removeCallbacks(longPressSpeedRunnable);
                        handler.removeCallbacks(longPressTipRunnable);
                        if (gestureLongPressStarted) restoreSpeedAfterLongPress();
                        gestureSwiping = false;
                        gestureVertical = false;
                        gestureSeekMoved = false;
                        if (tvGestureTip != null) tvGestureTip.setVisibility(View.GONE);
                        return false;
                    default:
                        return false;
                }
            }
        });
    }

    private int getWidthOrDefault() {
        int w = playerContainer != null ? playerContainer.getWidth() : 0;
        if (w <= 0) w = getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, w);
    }

    private float currentWindowBrightness() {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            float b = lp.screenBrightness;
            if (b > 0f) return Math.min(1f, b);
            int sys = 128;
            try {
                sys = android.provider.Settings.System.getInt(getContentResolver(),
                        android.provider.Settings.System.SCREEN_BRIGHTNESS);
            } catch (Throwable ignored) {
            }
            return Math.max(0.05f, Math.min(1f, sys / 255f));
        } catch (Throwable ignored) {
            return 0.5f;
        }
    }

    private void setWindowBrightness(float value) {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = Math.max(0.01f, Math.min(1f, value));
            getWindow().setAttributes(lp);
        } catch (Throwable ignored) {
        }
    }

    private void restoreSpeedAfterLongPress() {
        gestureLongPressStarted = false;
        handler.removeCallbacks(longPressTipRunnable);
        if (videoView == null) return;
        try {
            videoView.setSpeed(gestureSpeedBeforeLongPress);
        } catch (Throwable ignored) {
        }
    }

    /** 长按提示：当前 3 倍速播放中 + 进度。 */
    private void showGestureTip(boolean longPress, long deltaMs) {
        if (tvGestureTip == null || videoView == null) return;
        long pos = videoView.getCurrentPosition();
        long dur = durationMs > 0 ? durationMs : videoView.getDuration();
        String progress = MobileUi.formatTime(pos) + "/" + MobileUi.formatTime(dur);
        String text;
        if (longPress) {
            text = "当前3倍速播放中 " + progress;
        } else {
            text = (deltaMs >= 0 ? "快进 " : "快退 ") + MobileUi.formatTime(Math.abs(deltaMs)) + "  " + progress;
        }
        tvGestureTip.setText(text);
        tvGestureTip.setVisibility(View.VISIBLE);
    }

    /** 拖动进度提示：实时显示目标时间与相对当前进度的快进/快退秒数。 */
    private void showSeekGestureTip(long target, long dur) {
        if (tvGestureTip == null) return;
        long delta = target - gestureSeekBasePos;
        StringBuilder sb = new StringBuilder();
        if (delta != 0) {
            sb.append(delta > 0 ? "快进 " : "快退 ")
                    .append(MobileUi.formatTime(Math.abs(delta)))
                    .append("  ");
        }
        sb.append(MobileUi.formatTime(target)).append("/").append(MobileUi.formatTime(dur));
        tvGestureTip.setText(sb.toString());
        tvGestureTip.setVisibility(View.VISIBLE);
    }

    /** 亮度 / 音量提示。 */
    private void showLevelGestureTip(boolean brightness, int percent) {
        if (tvGestureTip == null) return;
        tvGestureTip.setText((brightness ? "亮度 " : "音量 ") + Math.max(0, Math.min(100, percent)) + "%");
        tvGestureTip.setVisibility(View.VISIBLE);
    }

    private void saveProgress() {
        if (videoView == null || TextUtils.isEmpty(progressKey)) return;
        try {
            long pos = videoView.getCurrentPosition();
            if (pos > 0) {
                CacheManager.save(MD5.string2MD5(progressKey), pos);
                saveUnifiedAnchor(pos);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 以归一化片名为 key 写入统一锚点（播放项名称 + 位置比例 + 进度，不按内容类型分类）。 */
    private void saveUnifiedAnchor(long pos) {
        try {
            if (vodInfo == null || pos <= 0) return;
            List<VodInfo.VodSeries> series = vodInfo.seriesMap == null ? null
                    : vodInfo.seriesMap.get(vodInfo.playFlag);
            String itemName = "";
            int total = series == null ? 0 : series.size();
            if (series != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
                VodInfo.VodSeries item = series.get(vodInfo.playIndex);
                itemName = item == null || item.name == null ? "" : item.name;
            }
            long duration = 0;
            try {
                if (videoView != null) duration = videoView.getDuration();
            } catch (Throwable ignored) {
            }
            MobilePlayProgressSync.save(vodInfo.name, vodInfo.year, itemName,
                    vodInfo.playIndex, total, pos, duration);
        } catch (Throwable ignored) {
        }
    }

    private void saveHistory() {
        try {
            if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
            List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
            if (series == null || vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) return;
            vodInfo.playNote = series.get(vodInfo.playIndex).name;
            RoomDataManger.insertVodRecord(sourceKey, vodInfo);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(progressRunnable);
        handler.removeCallbacks(clockTicker);
        handler.removeCallbacks(sleepTicker);
        handler.removeCallbacks(hideControlsRunnable);
        saveProgress();
        saveHistory();
        if (!handedToDetail && videoView != null && videoView.isPlaying()) {
            videoView.pause();
        }
        // 退出全屏把播放器交还详情页时，弹幕与视频一起继续，不暂停
        if (danmuView != null && !handedToDetail) danmuView.pause();
        if (subtitleView != null) subtitleView.pause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MobileUi.resetWindowTransform(this);
        handler.removeCallbacks(progressRunnable);
        handler.post(progressRunnable);
        handler.removeCallbacks(clockTicker);
        handler.post(clockTicker);
        if (sleepRemainMs > 0) {
            handler.removeCallbacks(sleepTicker);
            handler.postDelayed(sleepTicker, 1000);
        }
        updatePlayIcon(videoView != null && isPlaybackActive());
        if (danmuView != null && danmuView.isPrepared()) danmuView.resume();
        // 回到前台后兜底：若弹幕源已就绪但视图未准备/未启动，交给控制器自愈
        if (danmuController != null && !danmuController.isDestroyed()) danmuController.startIfReady();
        if (subtitleView != null) subtitleView.resume();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    @Override
    public void onBackPressed() {
        if (isPanelShowing()) {
            hidePanels();
            return;
        }
        // 系统返回与点击「退出全屏」保持同一行为：保存进度并把播放器交还详情页，不暂停、不重播
        exitFullscreen();
    }

    /** 当前是否处于“播放中/加载中”意图（暂停、结束、空闲、错误均视为非播放）。 */
    private boolean isPlaybackActive() {
        if (videoView == null) return false;
        int state = videoView.getCurrentPlayState();
        if (state == VideoView.STATE_PAUSED || state == VideoView.STATE_IDLE
                || state == VideoView.STATE_ERROR || state == VideoView.STATE_PLAYBACK_COMPLETED) {
            return false;
        }
        return state == VideoView.STATE_PLAYING || state == VideoView.STATE_PREPARING
                || state == VideoView.STATE_PREPARED || state == VideoView.STATE_BUFFERING
                || state == VideoView.STATE_BUFFERED || videoView.isPlaying();
    }

    @Override
    public void finish() {
        if (!handedOff) {
            handedOff = true;
            boolean fromDetail = getIntent() != null && getIntent().getBooleanExtra(EXTRA_FROM_DETAIL, false);
            boolean canHandoff = fromDetail
                    && usesTextureRender()
                    && videoView != null
                    && MobilePlayerShare.peek() == videoView
                    && MobilePlayerShare.OWNER_PLAY.equals(MobilePlayerShare.getOwner())
                    && !TextUtils.isEmpty(progressKey)
                    && progressKey.equals(MobilePlayerShare.getContentKey());
            if (canHandoff) {
                // 把播放器交还详情页预览：不暂停、不释放，画面无缝衔接
                saveProgress();
                saveHistory();
                handedToDetail = true;
                MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_DETAIL);
                MobilePlayerShare.setHandingOff(true);
                // 记录退出全屏时的播放/暂停状态，详情页按原状态接管
                MobilePlayerShare.setPlayWhenReady(isPlaybackActive());
                try {
                    videoView.setOnTouchListener(null);
                    videoView.setOnClickListener(null);
                    videoView.setClickable(false);
                    if (doubleTapHelper != null) {
                        doubleTapHelper.cancelPending();
                        doubleTapHelper = null;
                    }
                } catch (Throwable ignored) {
                }
                // 不在此处 detach：保留画面直到详情页接管（attach 时自动移走），避免退出瞬间黑屏
            } else {
                MobilePlayerShare.setHandingOff(false);
            }
        }
        super.finish();
        MobilePlayerAnim.applyFullscreenTransition(this);
    }

    /* ==================== 扩展能力 ==================== */

    /** 重置单轮自动换线状态：用户主动选集/切线路/播放成功时调用。 */
    private void resetAutoRetryState() {
        retryCount = 0;
        triedLineFlags.clear();
        autoRetryPlayerSwitched = false;
        retryPlayerOverride = -1;
    }

    private boolean shouldAutoRetry() {
        if (!autoSwitchLine || released || TextUtils.isEmpty(progressKey)) return false;
        if (retryCount >= MAX_RETRY) return false;
        // 还有未尝试的线路，或尚未尝试切换播放器兜底时，才继续重试
        return hasUntriedLine() || !autoRetryPlayerSwitched;
    }

    /** 是否存在本轮尚未尝试过、且有剧集数据的线路。 */
    private boolean hasUntriedLine() {
        if (vodInfo == null || vodInfo.seriesFlags == null || vodInfo.seriesMap == null) return false;
        for (VodInfo.VodSeriesFlag flag : vodInfo.seriesFlags) {
            if (flag == null || TextUtils.isEmpty(flag.name)) continue;
            List<VodInfo.VodSeries> list = vodInfo.seriesMap.get(flag.name);
            if (list == null || list.isEmpty()) continue;
            if (!triedLineFlags.contains(flag.name)) return true;
        }
        return false;
    }

    /** 从当前线路往后找下一条未尝试过且有剧集的线路，找不到返回空串。 */
    private String findNextUntriedLine() {
        if (vodInfo == null || vodInfo.seriesFlags == null || vodInfo.seriesMap == null) return "";
        int size = vodInfo.seriesFlags.size();
        if (size <= 0) return "";
        int curPos = currentFlagPosition();
        for (int step = 1; step <= size; step++) {
            VodInfo.VodSeriesFlag flag = vodInfo.seriesFlags.get((curPos + step) % size);
            if (flag == null || TextUtils.isEmpty(flag.name) || triedLineFlags.contains(flag.name)) continue;
            List<VodInfo.VodSeries> list = vodInfo.seriesMap.get(flag.name);
            if (list != null && !list.isEmpty()) return flag.name;
        }
        return "";
    }

    /** 自动换线时按播放项通用打分 + 位置比例兜底定位，不区分内容类型。 */
    private int findSameEpisodeIndex(String fromFlag, int fromIndex, String toFlag) {
        List<VodInfo.VodSeries> fromList = vodInfo.seriesMap == null ? null : vodInfo.seriesMap.get(fromFlag);
        List<VodInfo.VodSeries> toList = vodInfo.seriesMap == null ? null : vodInfo.seriesMap.get(toFlag);
        if (toList == null || toList.isEmpty()) return 0;
        MobilePlayProgressSync.Anchor anchor = MobilePlayProgressSync.fromCurrent(fromList, fromIndex, 0, 0);
        return MobilePlayProgressSync.findBestItemIndex(toList, anchor, fromIndex);
    }

    /** 播放失败自动换线：优先逐条尝试未试过的线路并保留集数，线路耗尽后切换一次播放器兜底。 */
    private void retryPlay() {
        if (released || vodInfo == null || vodInfo.seriesMap == null) return;
        String curFlag = vodInfo.playFlag;
        if (!TextUtils.isEmpty(curFlag)) triedLineFlags.add(curFlag);

        String nextFlag = findNextUntriedLine();
        if (!TextUtils.isEmpty(nextFlag)) {
            captureInheritProgress();
            int nextIndex = findSameEpisodeIndex(curFlag, vodInfo.playIndex, nextFlag);
            vodInfo.playFlag = nextFlag;
            refreshFlags();
            MobileUi.toast(this, "已切换到线路：" + nextFlag);
            playEpisode(nextIndex, true);
            return;
        }

        // 所有线路都已尝试：切换一次播放器内核（IJK <-> EXO）重放当前集
        if (!autoRetryPlayerSwitched) {
            autoRetryPlayerSwitched = true;
            try {
                JSONObject cfg = buildPlayerCfg();
                int curPl = cfg.optInt("pl", 2);
                retryPlayerOverride = (curPl == 1) ? 2 : 1;
                MobileUi.toast(this, "已切换播放器重试（" + (retryPlayerOverride == 1 ? "IJK" : "EXO") + "）");
            } catch (Throwable ignored) {
                retryPlayerOverride = -1;
            }
            playEpisode(vodInfo.playIndex, true);
        }
    }

    private int currentFlagPosition() {
        if (vodInfo == null || vodInfo.seriesFlags == null) return 0;
        for (int i = 0; i < vodInfo.seriesFlags.size(); i++) {
            if (vodInfo.playFlag != null && vodInfo.playFlag.equals(vodInfo.seriesFlags.get(i).name)) return i;
        }
        return 0;
    }

    /** 网页解析：优先按设置中的「默认解析」处理，未设置则打开隐藏 WebView 嗅探真实视频地址。 */
    private void startWebParse(final String webUrl, final HashMap<String, String> headers) {
        startWebParse(webUrl, headers, false);
    }

    /** manual=true 表示用户从设置中主动点击「解析」，提示文案与安全超时略有区别。 */
    private void startWebParse(final String webUrl, final HashMap<String, String> headers, final boolean manual) {
        // 限时兜底：解析回调若因异常/超时未触发，提示也不会永久停留在画面中央
        showTipTimed(manual ? "正在重新解析…" : "正在解析播放地址…", 15000L);
        if (parseHelper != null) parseHelper.destroy();
        parseHelper = new MobileParseHelper(this);
        ParseBean defaultParse = MobileParseHelper.getDefaultParseBean();
        parseHelper.parseWithBean(defaultParse, webUrl, headers, new MobileParseHelper.Callback() {
            @Override
            public void onResult(String url) {
                if (TextUtils.isEmpty(url)) {
                    showTipTimed("解析失败，请切换线路或站点");
                    MobileUi.toast(MobilePlayActivity.this, "解析失败，请切换线路或站点");
                    return;
                }
                startPlay(url, headers);
            }
        });
    }

    /** 手动解析：对当前播放地址重新走一次嗅探。 */
    private void manualParse() {
        if (TextUtils.isEmpty(currentPlayUrl)) {
            MobileUi.toast(this, "当前没有播放地址");
            return;
        }
        if (DefaultConfig.isVideoFormat(currentPlayUrl)) {
            hideTip();
            MobileUi.toast(this, "当前已是直链，无需解析");
            return;
        }
        startWebParse(currentPlayUrl, currentHeaders, true);
    }

    private void toggleDanmu() {
        if (danmuController == null) {
            MobileUi.toast(this, "弹幕组件不可用");
            return;
        }
        boolean globalOpen = DanmuHelper.isOpen();
        boolean closed = danmuController.isClosed();
        boolean active = globalOpen && !closed;
        boolean on;
        if (active) {
            // 关闭弹幕：仅在本次播放内临时关闭
            if (!closed) danmuController.toggle();
            on = false;
        } else {
            // 开启弹幕：若全局弹幕开关为关，则一并打开并重新加载
            if (!globalOpen) {
                DanmuHelper.setOpen(true);
                danmuController.applySettings(true);
            }
            if (closed) {
                danmuController.toggle();
            } else {
                danmuController.reloadForPlayback();
                danmuController.startIfReady();
            }
            if (!danmuController.hasDanmu() && !TextUtils.isEmpty(MobilePlayerShare.getDanmuSource())) {
                danmuController.check(MobilePlayerShare.getDanmuSource());
            }
            if (!danmuController.hasDanmu() && !TextUtils.isEmpty(pendingDanmuName)) {
                searchDanmu(pendingDanmuName, pendingDanmuEpisode);
            }
            on = true;
        }
        updateDanmuIcon();
        MobileUi.toast(this, on ? "弹幕已开启" : "弹幕已关闭");
    }

    /** 同步播放器左侧弹幕快捷图标状态（开启/关闭两种图标）。 */
    private void updateDanmuIcon() {
        if (ivPlayerDanmu == null) return;
        boolean on = DanmuHelper.isOpen() && (danmuController == null || !danmuController.isClosed());
        ivPlayerDanmu.setImageResource(on ? R.drawable.ic_mobile_danmu : R.drawable.ic_mobile_danmu_off);
        ivPlayerDanmu.setAlpha(on ? 1f : 0.75f);
        ivPlayerDanmu.setColorFilter(Color.WHITE);
    }

    /** 长按弹幕图标：参考 CatTV 提供时间轴微调、重新匹配与手动搜索弹幕。 */
    private void showDanmuOptions() {
        if (danmuController == null) {
            MobileUi.toast(this, "弹幕组件不可用");
            return;
        }
        int offset = danmuController.getOffsetMs();
        String title = "弹幕设置（已加载 " + danmuController.getDanmuCount() + " 条，偏移 "
                + (offset >= 0 ? "+" : "") + (offset / 1000f) + "s）";
        List<String> items = new ArrayList<>();
        items.add("弹幕提前 0.5 秒");
        items.add("弹幕时间归零");
        items.add("弹幕延后 0.5 秒");
        items.add("重新匹配弹幕");
        items.add("手动搜索弹幕源");
        MobileUi.singleChoice(this, title, items, 1, 1, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (danmuController == null) return;
                switch (which) {
                    case 0:
                        danmuController.adjustOffset(-500);
                        MobileUi.toast(MobilePlayActivity.this, "弹幕已提前 0.5 秒（当前 "
                                + (danmuController.getOffsetMs() / 1000f) + "s）");
                        break;
                    case 1:
                        danmuController.resetOffset();
                        MobileUi.toast(MobilePlayActivity.this, "弹幕时间轴已同步");
                        break;
                    case 2:
                        danmuController.adjustOffset(500);
                        MobileUi.toast(MobilePlayActivity.this, "弹幕已延后 0.5 秒（当前 "
                                + (danmuController.getOffsetMs() / 1000f) + "s）");
                        break;
                    case 3:
                        danmuController.rematch();
                        MobileUi.toast(MobilePlayActivity.this, "正在重新匹配弹幕…");
                        break;
                    case 4:
                        MobileDanmuMatcher.show(MobilePlayActivity.this, pendingDanmuName,
                                pendingDanmuEpisode, new MobileDanmuMatcher.Callback() {
                            @Override
                            public void onFound(String danmu) {
                                if (!DanmuHelper.isOpen()) DanmuHelper.setOpen(true);
                                danmuController.useManualSource(danmu);
                                updateDanmuIcon();
                                MobileUi.toast(MobilePlayActivity.this, "已加载手动选择的弹幕源");
                            }
                        });
                        break;
                    default:
                        break;
                }
            }
        });
    }

    /** 接收设置页弹幕设置变更与远程弹幕刷新事件，实时作用到当前播放（与 TV 端 PlayFragment 一致）。 */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onDanmuRefreshEvent(RefreshEvent event) {
        if (event == null || released || danmuController == null) return;
        if (event.type == RefreshEvent.TYPE_SET_DANMU_SETTINGS) {
            boolean reload = event.obj instanceof Boolean && (Boolean) event.obj;
            danmuController.applySettings(reload);
            updateDanmuIcon();
            if (reload && DanmuHelper.isOpen() && !danmuController.hasDanmu()
                    && !TextUtils.isEmpty(pendingDanmuName)) {
                searchDanmu(pendingDanmuName, pendingDanmuEpisode);
            }
        } else if (event.type == RefreshEvent.TYPE_DANMU_REFRESH) {
            String path = event.obj instanceof String ? (String) event.obj : "";
            if (!TextUtils.isEmpty(path)) {
                danmuController.check(path);
            } else if (DanmuHelper.isOpen() && !TextUtils.isEmpty(pendingDanmuName)) {
                updateDanmuSearchInfo("");
            }
            updateDanmuIcon();
        }
    }

    /** 显示/收起右侧选集面板（半透明，不遮挡左侧播放器，点击空白处或关闭按钮可收起）。 */
    private void toggleEpisodePanel() {
        if (panelEpisodes == null) return;
        if (panelEpisodes.getVisibility() == View.VISIBLE) {
            hidePanels();
            return;
        }
        showPanel(panelEpisodes);
    }

    /** 清晰度菜单：把 url 数组/多线路作为清晰度选项。 */
    private void showQualityMenu() {
        final List<String> names = new ArrayList<>();
        final List<Integer> flags = new ArrayList<>();
        if (vodInfo != null && vodInfo.seriesFlags != null) {
            for (int i = 0; i < vodInfo.seriesFlags.size(); i++) {
                names.add(vodInfo.seriesFlags.get(i).name);
                flags.add(i);
            }
        }
        if (names.isEmpty()) {
            MobileUi.toast(this, "当前影片无多清晰度线路");
            return;
        }
        showSideMenu("选择清晰度 / 线路", names, currentFlagPosition(), new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                String flag = names.get(which);
                if (vodInfo != null && !TextUtils.isEmpty(flag) && !flag.equals(vodInfo.playFlag)) {
                    captureInheritProgress();
                    String oldFlag = vodInfo.playFlag;
                    int keepIndex = findSameEpisodeIndex(oldFlag, vodInfo.playIndex, flag);
                    vodInfo.playFlag = flag;
                    refreshFlags();
                    playEpisode(keepIndex);
                    MobileUi.toast(MobilePlayActivity.this, "已切换到：" + flag);
                }
            }
        });
    }

    /** 音轨 / 字幕轨：读取播放器内核提供的轨道列表并切换。 */
    private void showTrackMenu() {
        if (videoView == null) return;
        final xyz.doikki.videoplayer.player.AbstractPlayer player = videoView.getMediaPlayer();
        if (player == null) {
            MobileUi.toast(this, "播放器尚未就绪");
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
            MobileUi.toast(this, "当前视频没有可切换的音轨");
            return;
        }
        final List<com.github.tvbox.osc.player.TrackInfoBean> audios = info.getAudio();
        List<String> names = new ArrayList<>();
        int checked = 0;
        for (int i = 0; i < audios.size(); i++) {
            com.github.tvbox.osc.player.TrackInfoBean bean = audios.get(i);
            String label = TextUtils.isEmpty(bean.name) ? ("音轨 " + (i + 1)) : bean.name;
            if (!TextUtils.isEmpty(bean.language)) label += " (" + bean.language + ")";
            names.add(label);
            if (bean.selected) checked = i;
        }
        showSideMenu("选择音轨", names, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                try {
                    com.github.tvbox.osc.player.TrackInfoBean bean = audios.get(which);
                    if (player instanceof com.github.tvbox.osc.player.IjkMediaPlayer) {
                        ((com.github.tvbox.osc.player.IjkMediaPlayer) player).setTrack(bean.trackId, currentSubtitleCacheKey);
                    } else if (player instanceof com.github.tvbox.osc.player.ExoPlayer) {
                        ((com.github.tvbox.osc.player.ExoPlayer) player).setTrack(bean, currentSubtitleCacheKey);
                    }
                    MobileUi.toast(MobilePlayActivity.this, "音轨已切换");
                } catch (Throwable t) {
                    MobileUi.toast(MobilePlayActivity.this, "音轨切换失败");
                }
            }
        });
    }

    /** 字幕菜单：在线搜索 / 本地导入 / 关闭字幕。 */
    private void showSubtitleMenu() {
        final List<String> options = new ArrayList<>();
        options.add("搜索在线字幕");
        options.add("导入本地字幕");
        options.add("关闭字幕");
        showSideMenu("字幕设置", options, 0, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which == 0) searchSubtitle();
                else if (which == 1) pickLocalSubtitle();
                else closeSubtitle();
            }
        });
    }

    private void searchSubtitle() {
        String title = vodInfo == null ? "" : vodInfo.name;
        if (TextUtils.isEmpty(title)) {
            MobileUi.toast(this, "暂无片名，无法搜索字幕");
            return;
        }
        showTipTimed("正在搜索字幕…", 15000L);
        MobileSubtitleHelper.search(title, new MobileSubtitleHelper.Callback<List<Subtitle>>() {
            @Override
            public void onResult(final List<Subtitle> result) {
                hideTip();
                if (result == null || result.isEmpty()) {
                    showTipTimed("未找到匹配字幕", 2000L);
                    return;
                }
                List<String> names = new ArrayList<>();
                for (Subtitle s : result) names.add(s.getName());
                showSideMenu("选择字幕", names, 0, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        loadSubtitleItem(result.get(which));
                    }
                });
            }
        });
    }

    private void loadSubtitleItem(final Subtitle subtitle) {
        MobileSubtitleHelper.listFiles(subtitle, new MobileSubtitleHelper.Callback<List<Subtitle>>() {
            @Override
            public void onResult(final List<Subtitle> files) {
                if (files == null || files.isEmpty()) {
                    MobileUi.toast(MobilePlayActivity.this, "该字幕无可用文件");
                    return;
                }
                if (files.size() == 1) {
                    resolveAndLoad(files.get(0));
                    return;
                }
                List<String> names = new ArrayList<>();
                for (Subtitle s : files) names.add(s.getName());
                showSideMenu("选择字幕文件", names, 0, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        resolveAndLoad(files.get(which));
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
                    MobileUi.toast(MobilePlayActivity.this, "字幕地址解析失败");
                    return;
                }
                MobileSubtitleHelper.load(url, currentSubtitleCacheKey, subtitleView,
                        new MobileSubtitleHelper.Callback<String>() {
                            @Override
                            public void onResult(String path) {
                                MobileUi.toast(MobilePlayActivity.this,
                                        TextUtils.isEmpty(path) ? "字幕加载失败" : "字幕已加载");
                            }
                        });
            }
        });
    }

    private void pickLocalSubtitle() {
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent, REQUEST_PICK_SUBTITLE);
        } catch (Throwable t) {
            MobileUi.toast(this, "无法打开系统文件选择器");
        }
    }

    private void closeSubtitle() {
        if (subtitleView == null) return;
        subtitleView.setVisibility(View.GONE);
        subtitleView.reset();
        subtitleView.clearSubtitleCache();
        MobileUi.toast(this, "字幕已关闭");
    }

    private static final int REQUEST_PICK_SUBTITLE = 2001;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_SUBTITLE || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        String path = MobileSubtitleHelper.copyUriToCache(this, data.getData());
        if (TextUtils.isEmpty(path)) {
            MobileUi.toast(this, "字幕导入失败");
            return;
        }
        MobileSubtitleHelper.load(path, currentSubtitleCacheKey, subtitleView,
                new MobileSubtitleHelper.Callback<String>() {
                    @Override
                    public void onResult(String value) {
                        MobileUi.toast(MobilePlayActivity.this, TextUtils.isEmpty(value) ? "字幕加载失败" : "字幕已加载");
                    }
                });
    }

    /** 投屏：搜索设备并推送当前播放地址。 */
    private void showCastMenu() {
        if (TextUtils.isEmpty(currentPlayUrl)) {
            MobileUi.toast(this, "当前没有可投屏的地址");
            return;
        }
        if (castManager == null) castManager = DLNACastManager.get();
        castManager.init(getApplicationContext());
        castManager.setDeviceListener(new DLNACastManager.DeviceListener() {
            @Override
            public void onDeviceChanged() {
                MobileUi.post(new Runnable() {
                    @Override
                    public void run() {
                        showCastDevices();
                    }
                });
            }
        });
        showTipTimed("正在搜索投屏设备…", 5000L);
        castManager.search();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                showCastDevices();
            }
        }, 3000);
    }

    private void showCastDevices() {
        if (castManager == null || isFinishing()) return;
        hideTip();
        List<CastDevice> devices = castManager.getDevices();
        if (devices == null || devices.isEmpty()) {
            MobileUi.toast(this, "未发现投屏设备，请确保在同一局域网");
            return;
        }
        final List<CastDevice> list = new ArrayList<>(devices);
        List<String> names = new ArrayList<>();
        for (CastDevice d : list) names.add(d.getDisplayName());
        showSideMenu("选择投屏设备", names, 0, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                CastVideo video = new CastVideo(currentPlayUrl,
                        vodInfo == null ? "" : vodInfo.name, currentHeaders,
                        videoView == null ? 0 : videoView.getCurrentPosition());
                castManager.cast(list.get(which), video, new DLNACastManager.CastCallback() {
                    @Override
                    public void onResult(boolean success, String msg) {
                        MobileUi.toast(MobilePlayActivity.this, success ? "投屏成功" : ("投屏失败：" + msg));
                    }
                });
            }
        });
    }

    /** 上一集 / 下一集。 */
    private void restartPlayback() {
        if (videoView == null || TextUtils.isEmpty(currentPlayUrl)) {
            MobileUi.toast(this, "暂无可刷新的播放地址");
            return;
        }
        videoView.release();
        startPlay(currentPlayUrl, currentHeaders);
    }

    private void seekRelative(long positionMs, boolean resume) {
        if (videoView == null || positionMs < 0) return;
        videoView.seekTo(positionMs);
        if (resume) videoView.start();
    }

    private void playRelativeEpisode(int delta) {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null) return;
        int target = vodInfo.playIndex + delta;
        if (target < 0) {
            MobileUi.toast(this, "已经是第一集");
            return;
        }
        if (target >= series.size()) {
            MobileUi.toast(this, "已经是最后一集");
            return;
        }
        playEpisode(target);
    }

    /** 更多菜单：外部播放器、画面比例、解码方式。 */
    private void showMoreMenu() {
        final List<String> options = new ArrayList<>();
        options.add("外部播放器播放");
        options.add("画面比例");
        options.add("解码方式");
        showSideMenu("更多播放设置", options, 0, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which == 0) openExternalPlayer();
                else if (which == 1) chooseScale();
                else chooseCodec();
            }
        });
    }

    private void openExternalPlayer() {
        if (TextUtils.isEmpty(currentPlayUrl)) {
            MobileUi.toast(this, "当前没有播放地址");
            return;
        }
        try {
            boolean ok = PlayerHelper.runExternalPlayer(MobilePrefs.getInt(HawkConfig.PLAY_TYPE, 2), this,
                    currentPlayUrl, vodInfo == null ? "" : vodInfo.name, "", currentHeaders,
                    videoView == null ? 0 : videoView.getCurrentPosition());
            if (!ok) MobileUi.toast(this, "未安装对应的外部播放器");
        } catch (Throwable t) {
            MobileUi.toast(this, "无法调用外部播放器");
        }
    }

    private void chooseScale() {
        final List<String> names = new ArrayList<>();
        for (int i = 0; i <= 5; i++) names.add(PlayerHelper.getScaleName(i));
        showSideMenu("画面比例", names, MobilePlayerSettingsSheet.getScale(), new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                MobilePlayerSettingsSheet.setScale(which);
                MobilePlayerSettingsSheet.syncVodPlayerCfg(vodInfo);
                if (videoView != null) {
                    try {
                        videoView.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(which));
                    } catch (Throwable ignored) {
                    }
                }
                MobileUi.toast(MobilePlayActivity.this, "画面比例：" + names.get(which));
            }
        });
    }

    private void chooseCodec() {
        final List<com.github.tvbox.osc.bean.IJKCode> codes = ApiConfigSafe.getIjkCodes();
        if (codes == null || codes.isEmpty()) {
            MobileUi.toast(this, "暂无解码选项");
            return;
        }
        List<String> names = new ArrayList<>();
        int checked = 0;
        String sel = Hawk.get(HawkConfig.IJK_CODEC, "硬解码");
        for (int i = 0; i < codes.size(); i++) {
            names.add(codes.get(i).getName());
            if (codes.get(i).getName().equals(sel)) checked = i;
        }
        showSideMenu("解码方式", names, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                codes.get(which).selected(true);
                PlayerHelper.updateCfg(videoView, buildPlayerCfg());
                MobileUi.toast(MobilePlayActivity.this, "解码方式：" + codes.get(which).getName());
            }
        });
    }

    /** 避免直接 static import 造成混淆的轻量封装。 */
    private static final class ApiConfigSafe {
        static List<com.github.tvbox.osc.bean.IJKCode> getIjkCodes() {
            return com.github.tvbox.osc.api.ApiConfig.get().getIjkCodes();
        }
    }

    @Override
    protected void onDestroy() {
        if (EventBus.getDefault().isRegistered(this)) EventBus.getDefault().unregister(this);
        cancelTipHide();
        MediaInfoBridge.clearProvider(mediaProvider);
        released = true;
        handler.removeCallbacksAndMessages(null);
        // 弹幕控制器与弹幕视图由 MobilePlayerShare 统一持有：交还详情页时原样继续，
        // 真正离开播放（不交还）时由 MobilePlayerShare.release() 统一销毁
        danmuController = null;
        danmuView = null;
        if (parseHelper != null) parseHelper.destroy();
        if (subtitleView != null) subtitleView.destroy();
        if (castManager != null) {
            try {
                castManager.release(getApplicationContext());
            } catch (Throwable ignored) {
            }
        }
        saveProgress();
        saveHistory();
        if (videoView != null && playStateListener != null) {
            videoView.removeOnStateChangeListener(playStateListener);
        }
        if (videoView != null && MobilePlayerShare.peek() == videoView) {
            if (!handedToDetail) {
                MobilePlayerShare.detach(videoView);
                MobilePlayerShare.release();
            } else if (videoView.getParent() == null || videoView.getParent() == playerContainer) {
                // 详情页未接管（例如详情页已销毁或仍在重新解析），释放避免残留
                MobilePlayerShare.detach(videoView);
                MobilePlayerShare.release();
            }
        }
        videoView = null;
        super.onDestroy();
    }
}
