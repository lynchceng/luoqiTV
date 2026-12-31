package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.Epginfo;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.PlayerHelper;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.EpgAdapter;
import com.luoqi.mobile.adapter.LiveChannelAdapter;
import com.luoqi.mobile.adapter.LiveGroupAdapter;
import com.luoqi.mobile.util.MobileDoubleTapHelper;
import com.luoqi.mobile.util.MobileEpgHelper;
import com.luoqi.mobile.util.MobileLiveLogoHelper;
import com.luoqi.mobile.util.MobilePlayerAnim;
import com.luoqi.mobile.util.MobilePlayerSettingsSheet;
import com.luoqi.mobile.util.MobilePlayerShare;
import com.luoqi.mobile.util.MobilePrefs;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import xyz.doikki.videoplayer.exo.ExoMediaSourceHelper;
import xyz.doikki.videoplayer.player.VideoView;

/**
 * 手机端直播播放页：全屏播放当前频道，支持换源、上一台/下一台与横竖屏切换。
 */
public class MobileLivePlayActivity extends BaseMobileActivity {
    private static final String EXTRA_GROUP_INDEX = "group_index";
    private static final String EXTRA_CHANNEL_INDEX = "channel_index";
    private static final String EXTRA_SOURCE_INDEX = "source_index";
    private static final String EXTRA_LANDSCAPE = "start_landscape";

    /** 返回直播页时回传当前分组 / 频道 / 播放源索引，使直播页预览与全屏保持一致。 */
    public static final String RESULT_GROUP_INDEX = EXTRA_GROUP_INDEX;
    public static final String RESULT_CHANNEL_INDEX = EXTRA_CHANNEL_INDEX;
    public static final String RESULT_SOURCE_INDEX = EXTRA_SOURCE_INDEX;

    private MyVideoView videoView;
    private View livePlayRoot;
    private VideoView.SimpleOnStateChangeListener playStateListener;
    private boolean handedOff = false;
    private boolean handedToLive = false;
    private View liveTop;
    private View liveBottom;
    private boolean controlsVisible = true;
    private static final long CONTROLS_HIDE_DELAY = 4000L;
    private TextView tvChannelName;
    private TextView tvChannelSource;
    private TextView tvLiveTip;
    private ImageView ivPlayPause;
    private ImageView ivFullscreen;

    // 手势：左侧上下滑动调亮度，右侧上下滑动调音量
    private TextView tvGestureTip;
    private float liveGestureStartX;
    private float liveGestureStartY;
    private boolean liveGestureVertical;
    private boolean liveGestureBrightness;
    private float liveGestureStartBrightness;
    private int liveGestureStartVolume;
    private MobileDoubleTapHelper doubleTapHelper;
    private AudioManager liveAudioManager;

    private List<LiveChannelItem> channels = new ArrayList<>();
    private int groupIndex;
    private int channelIndex;

    // 扩展能力
    private View llStatusOverlay;
    private TextView tvTime;
    private TextView tvNetSpeed;
    private TextView tvResolution;
    private LinearLayout panelChannels;
    private LinearLayout panelEpg;
    private View panelScrim;
    private View panelMenu;
    private TextView tvMenuTitle;
    private LinearLayout llMenuItems;
    private RecyclerView rvLiveGroups;
    private RecyclerView rvLiveChannels;
    private RecyclerView rvEpgDates;
    private RecyclerView rvEpgList;
    private LiveGroupAdapter groupAdapter;
    private LiveChannelAdapter drawerChannelAdapter;
    private EpgAdapter epgAdapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int epgDateOffset = 0;
    private int epgRequestSeq = 0;
    private int timeoutSourceRetries = 0;
    private long lastNetBytes = 0;
    private long lastNetTime = 0;
    private int resolutionRetryCount = 0;
    private static final int RESOLUTION_MAX_RETRY = 10;
    private static final long RESOLUTION_RETRY_DELAY = 300L;
    private final Runnable resolutionRunnable = new Runnable() {
        @Override
        public void run() {
            updateResolution();
        }
    };

    private final Runnable timeRunnable = new Runnable() {
        @Override
        public void run() {
            if (tvTime != null && Hawk.get(HawkConfig.LIVE_SHOW_TIME, false)) {
                tvTime.setText(new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date()));
            }
            handler.postDelayed(this, 1000);
        }
    };

    /** 每秒统计系统累计接收流量差值，换算出实时网速（基于 TrafficStats.getTotalRxBytes）。 */
    private final Runnable netSpeedRunnable = new Runnable() {
        @Override
        public void run() {
            boolean enabled = Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false);
            if (enabled && tvNetSpeed != null) {
                try {
                    long bytes = android.net.TrafficStats.getTotalRxBytes();
                    long now = System.currentTimeMillis();
                    if (lastNetTime > 0 && now > lastNetTime && bytes >= lastNetBytes) {
                        long delta = bytes - lastNetBytes;
                        double kbPerSec = delta * 1000.0 / (now - lastNetTime) / 1024.0;
                        String text;
                        if (kbPerSec >= 1024.0) {
                            text = String.format(Locale.getDefault(), "%.1fM/s", kbPerSec / 1024.0);
                        } else {
                            text = String.format(Locale.getDefault(), "%.0fK/s", kbPerSec);
                        }
                        tvNetSpeed.setText(text);
                    }
                    lastNetBytes = bytes;
                    lastNetTime = now;
                } catch (Throwable ignored) {
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    private final Runnable hideControlsRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isPanelShowing()) return;
            if (videoView != null && videoView.isPlaying()) {
                setControlsVisible(false);
            }
        }
    };

    private final Runnable timeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) return;
            int timeout = Hawk.get(HawkConfig.LIVE_CONNECT_TIMEOUT, 1);
            if (timeout <= 0) return;
            if (timeoutSourceRetries < 5) {
                timeoutSourceRetries++;
                if (channels.get(channelIndex).getSourceNum() > 1) {
                    switchSource();
                } else {
                    moveChannel(1);
                }
                tvLiveTip.setText("连接超时，已自动换源/换台…");
                tvLiveTip.setVisibility(View.VISIBLE);
            }
        }
    };

    @Override
    protected boolean forceDefaultFontScale() {
        return true;
    }

    public static Intent createIntent(Context context, int groupIndex, int channelIndex) {
        return createIntent(context, groupIndex, channelIndex, false);
    }

    public static Intent createIntent(Context context, int groupIndex, int channelIndex, boolean landscape) {
        return createIntent(context, groupIndex, channelIndex, -1, landscape);
    }

    public static Intent createIntent(Context context, int groupIndex, int channelIndex,
                                      int sourceIndex, boolean landscape) {
        Intent intent = new Intent(context, MobileLivePlayActivity.class);
        intent.putExtra(EXTRA_GROUP_INDEX, groupIndex);
        intent.putExtra(EXTRA_CHANNEL_INDEX, channelIndex);
        if (sourceIndex >= 0) intent.putExtra(EXTRA_SOURCE_INDEX, sourceIndex);
        if (landscape) intent.putExtra(EXTRA_LANDSCAPE, true);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean startLandscape = getIntent() != null && getIntent().getBooleanExtra(EXTRA_LANDSCAPE, false);
        if (startLandscape) {
            // 从直播页播放器全屏入口进入：直接请求横屏全屏，并跟随手机横屏左右翻转
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
        setContentView(R.layout.activity_mobile_live_play);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        MobileUi.applyFullscreenCutout(this);
        MobileUi.resetWindowTransform(this);

        groupIndex = getIntent() == null ? 0 : getIntent().getIntExtra(EXTRA_GROUP_INDEX, 0);
        channelIndex = getIntent() == null ? 0 : getIntent().getIntExtra(EXTRA_CHANNEL_INDEX, 0);
        List<LiveChannelGroup> groups = ApiConfig.get().getChannelGroupList();
        if (groups == null || groupIndex < 0 || groupIndex >= groups.size()) {
            MobileUi.toast(this, "直播频道不存在，请重新选择");
            finish();
            return;
        }
        LiveChannelGroup group = groups.get(groupIndex);
        List<LiveChannelItem> list = group.getLiveChannels();
        if (list == null || list.isEmpty()) {
            MobileUi.toast(this, "该分组暂无频道");
            finish();
            return;
        }
        channels = list;
        if (channelIndex < 0 || channelIndex >= channels.size()) channelIndex = 0;
        // 与直播页预览保持同一直播源，避免多源频道在全屏页重置到默认源导致流接不上
        int sourceIndex = getIntent() == null ? -1 : getIntent().getIntExtra(EXTRA_SOURCE_INDEX, -1);
        if (sourceIndex >= 0 && channelIndex < channels.size()) {
            LiveChannelItem initChannel = channels.get(channelIndex);
            if (initChannel != null && initChannel.getSourceNum() > 0) {
                initChannel.setSourceIndex(Math.max(0, Math.min(sourceIndex, initChannel.getSourceNum() - 1)));
            }
        }

        initViews();
        MobilePlayerSettingsSheet.applyLivePlayerCfg(videoView);
        // 直播全屏同样默认裁剪铺满，避免非屏幕比例的直播源在两侧/一侧留黑边
        try {
            videoView.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(
                    MobilePrefs.getInt(HawkConfig.LIVE_PLAY_SCALE, 0)));
        } catch (Throwable ignored) {
        }
        playStateListener = new VideoView.SimpleOnStateChangeListener() {
            @Override
            public void onPlayStateChanged(int playState) {
                switch (playState) {
                    case VideoView.STATE_PLAYING:
                        tvLiveTip.setVisibility(View.GONE);
                        updatePlayPauseIcon(true);
                        handler.removeCallbacks(timeoutRunnable);
                        timeoutSourceRetries = 0;
                        updateResolution();
                        scheduleHideControls(CONTROLS_HIDE_DELAY);
                        break;
                    case VideoView.STATE_PAUSED:
                        updatePlayPauseIcon(false);
                        setControlsVisible(true);
                        break;
                    case VideoView.STATE_BUFFERING:
                        tvLiveTip.setText("缓冲中…");
                        tvLiveTip.setVisibility(View.VISIBLE);
                        handler.removeCallbacks(timeoutRunnable);
                        int timeout = Hawk.get(HawkConfig.LIVE_CONNECT_TIMEOUT, 1);
                        if (timeout > 0) {
                            handler.postDelayed(timeoutRunnable, (timeout + 1) * 5000L);
                        }
                        break;
                    case VideoView.STATE_BUFFERED:
                        tvLiveTip.setVisibility(View.GONE);
                        break;
                    case VideoView.STATE_ERROR:
                        tvLiveTip.setText("播放失败，可尝试换源或切换频道");
                        tvLiveTip.setVisibility(View.VISIBLE);
                        updatePlayPauseIcon(false);
                        setControlsVisible(true);
                        break;
                    default:
                        break;
                }
            }
        };
        videoView.addOnStateChangeListener(playStateListener);
        String key = channels.isEmpty() ? "" : channelKey(channels.get(channelIndex));
        boolean canReuse = MobilePlayerShare.isTextureRender()
                && MobilePlayerShare.isHandingOff()
                && MobilePlayerShare.OWNER_LIVE_PLAY.equals(MobilePlayerShare.getOwner())
                && MobilePlayerShare.peek() == videoView
                && MobilePlayerShare.isUsableFor(key);
        MobilePlayerShare.setHandingOff(false);
        MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_LIVE_PLAY);
        if (canReuse) {
            // 直接复用直播预览中的播放器：画面连续，无需重新取流与缓冲
            reuseSharedPlayer();
        } else {
            playChannel();
        }
        hideSystemUi();
    }

    private String channelKey(LiveChannelItem channel) {
        if (channel == null) return "";
        String url = channel.getUrl();
        return groupIndex + ":" + channelIndex + ":" + (url == null ? "" : url);
    }

    /** 复用直播页预览正在播放的播放器：只刷新界面状态，不重新取流。 */
    private void reuseSharedPlayer() {
        if (channels.isEmpty() || channelIndex < 0 || channelIndex >= channels.size()) return;
        LiveChannelItem channel = channels.get(channelIndex);
        tvChannelName.setText(channel.getChannelName() == null ? "" : channel.getChannelName());
        if (channel.getSourceNum() > 1) {
            tvChannelSource.setText(channel.getSourceName() + "  (" + (channel.getSourceIndex() + 1) + "/" + channel.getSourceNum() + ")");
        } else {
            tvChannelSource.setText(channel.getSourceName() == null ? "" : channel.getSourceName());
        }
        tvLiveTip.setVisibility(View.GONE);
        updatePlayPauseIcon(true);
        timeoutSourceRetries = 0;
        MobilePlayerShare.setContentKey(channelKey(channel));
        // 严格沿用直播预览的播放/暂停状态，不自动起播暂停中的直播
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
        if (!playWhenReady) {
            updatePlayPauseIcon(false);
            tvLiveTip.setVisibility(View.GONE);
        }
        updateResolution();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
        // 直播流不复用点播的「position 不推进即重连」兜底：直播的 getCurrentPosition()
        // 在不少源上不递增或随分片回退，会误判并重新拉流，导致全屏与预览画面接不上。
        // 真正的断流由 playStateListener 的 STATE_ERROR / STATE_BUFFERING 超时换源接管。
    }

    private void initViews() {
        View root = findViewById(R.id.live_play_root);
        livePlayRoot = root;
        videoView = MobilePlayerShare.getOrCreate(this);
        if (root instanceof ViewGroup) {
            MobilePlayerShare.attach((ViewGroup) root, videoView);
        }
        liveTop = findViewById(R.id.live_top);
        liveBottom = findViewById(R.id.live_bottom);
        tvChannelName = findViewById(R.id.tv_channel_name);
        tvChannelSource = findViewById(R.id.tv_channel_source);
        tvLiveTip = findViewById(R.id.tv_live_tip);
        ivPlayPause = findViewById(R.id.iv_play_pause);
        ivFullscreen = findViewById(R.id.iv_fullscreen);
        ((ImageView) findViewById(R.id.iv_back)).setColorFilter(Color.WHITE);
        if (ivPlayPause != null) ivPlayPause.setColorFilter(Color.WHITE);
        if (ivFullscreen != null) ivFullscreen.setColorFilter(Color.WHITE);
        MobilePlayerAnim.attachPressScale(ivPlayPause, ivFullscreen, findViewById(R.id.iv_back));

        videoView.setClickable(true);
        tvGestureTip = findViewById(R.id.tv_live_gesture_tip);
        initPlayerGestures();

        findViewById(R.id.iv_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.tv_switch_source).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchSource();
            }
        });
        findViewById(R.id.tv_refresh).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshChannel();
            }
        });
        findViewById(R.id.tv_prev).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                moveChannel(-1);
            }
        });
        findViewById(R.id.tv_next).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                moveChannel(1);
            }
        });
        if (ivPlayPause != null) ivPlayPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlay();
            }
        });
        ivFullscreen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
                if (landscape) {
                    // 退出全屏：回到直播页（带内嵌预览播放器）
                    finish();
                } else {
                    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                }
            }
        });
        updateFullscreenIcon();
        initExtendedViews();
    }

    /** 播放器画面手势：双击暂停/播放、单击切换控件显隐、左半屏上下滑动调亮度、右半屏上下滑动调音量。 */
    private void initPlayerGestures() {
        if (videoView == null) return;
        if (doubleTapHelper == null) {
            doubleTapHelper = new MobileDoubleTapHelper(this, new MobileDoubleTapHelper.Listener() {
                @Override
                public void onSingleTap() {
                    if (isPanelShowing()) {
                        hideAllPanels();
                    } else {
                        setControlsVisible(!controlsVisible);
                    }
                }

                @Override
                public void onDoubleTap() {
                    togglePlay();
                }
            });
        }
        videoView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                if (isPanelShowing()) {
                    doubleTapHelper.cancelPending();
                    return false;
                }
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        liveGestureStartX = ev.getX();
                        liveGestureStartY = ev.getY();
                        liveGestureVertical = false;
                        doubleTapHelper.onDown(ev, true);
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        doubleTapHelper.onMove(ev);
                        float dx = ev.getX() - liveGestureStartX;
                        float dy = ev.getY() - liveGestureStartY;
                        int slop = MobileUi.dp(MobileLivePlayActivity.this, 12);
                        if (!liveGestureVertical && Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
                            liveGestureVertical = true;
                            int w = videoView != null && videoView.getWidth() > 0
                                    ? videoView.getWidth()
                                    : getResources().getDisplayMetrics().widthPixels;
                            liveGestureBrightness = ev.getX() < w / 2f;
                            if (liveGestureBrightness) {
                                liveGestureStartBrightness = currentWindowBrightness();
                            } else {
                                liveAudioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                                liveGestureStartVolume = liveAudioManager != null
                                        ? liveAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
                            }
                        }
                        if (liveGestureVertical) {
                            int h = videoView != null && videoView.getHeight() > 0
                                    ? videoView.getHeight()
                                    : Math.max(1, getResources().getDisplayMetrics().heightPixels);
                            float ratio = -dy / (float) h;
                            if (liveGestureBrightness) {
                                float value = Math.max(0.01f, Math.min(1f, liveGestureStartBrightness + ratio));
                                setWindowBrightness(value);
                                showLiveGestureTip("亮度 " + Math.round(value * 100) + "%");
                            } else if (liveAudioManager != null) {
                                int max = liveAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                                int value = Math.max(0, Math.min(max, Math.round(liveGestureStartVolume + ratio * max)));
                                liveAudioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
                                showLiveGestureTip("音量 " + (max > 0 ? Math.round(value * 100f / max) : 0) + "%");
                            }
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_UP:
                        if (liveGestureVertical) {
                            doubleTapHelper.cancelPending();
                        } else {
                            doubleTapHelper.onUp(ev, true);
                        }
                        if (liveGestureVertical) {
                            liveGestureVertical = false;
                            if (tvGestureTip != null) tvGestureTip.setVisibility(View.GONE);
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_CANCEL:
                        doubleTapHelper.cancelPending();
                        if (liveGestureVertical) {
                            liveGestureVertical = false;
                            if (tvGestureTip != null) tvGestureTip.setVisibility(View.GONE);
                            return true;
                        }
                        return false;
                    default:
                        return false;
                }
            }
        });
    }

    private void showLiveGestureTip(String text) {
        if (tvGestureTip == null) return;
        tvGestureTip.setText(text);
        tvGestureTip.setVisibility(View.VISIBLE);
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

    /** 绑定状态叠加、频道抽屉、EPG 抽屉与直播设置入口。 */
    private void initExtendedViews() {
        llStatusOverlay = findViewById(R.id.ll_status_overlay);
        tvTime = findViewById(R.id.tv_time);
        tvNetSpeed = findViewById(R.id.tv_net_speed);
        tvResolution = findViewById(R.id.tv_resolution);
        panelChannels = findViewById(R.id.panel_channels);
        panelEpg = findViewById(R.id.panel_epg);
        panelScrim = findViewById(R.id.panel_scrim);
        panelMenu = findViewById(R.id.panel_menu);
        tvMenuTitle = findViewById(R.id.tv_menu_title);
        llMenuItems = findViewById(R.id.ll_menu_items);
        rvLiveGroups = findViewById(R.id.rv_live_groups);
        rvLiveChannels = findViewById(R.id.rv_live_channels);
        rvEpgDates = findViewById(R.id.rv_epg_dates);
        rvEpgList = findViewById(R.id.rv_epg_list);

        // 面板宽度在布局完成后按真实横屏尺寸计算（onCreate 时方向未切换完成，widthPixels 可能仍是竖屏值）
        if (panelChannels != null) {
            panelChannels.post(new Runnable() {
                @Override
                public void run() {
                    applyPanelWidth();
                }
            });
        }

        // 状态叠加：时间 / 分辨率 / 网速在右上角统一显示
        updateStatusOverlay();

        bindClick(R.id.tv_channel_list, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (panelChannels != null && panelChannels.getVisibility() == View.VISIBLE) {
                    hideAllPanels();
                } else {
                    showChannelDrawer();
                }
            }
        });
        bindClick(R.id.tv_epg, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (panelEpg != null && panelEpg.getVisibility() == View.VISIBLE) {
                    hideAllPanels();
                } else {
                    showEpgDrawer();
                }
            }
        });
        bindClick(R.id.tv_live_settings, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (panelMenu != null && panelMenu.getVisibility() == View.VISIBLE) {
                    hideAllPanels();
                } else {
                    showLiveSettings();
                }
            }
        });
        if (panelScrim != null) panelScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAllPanels();
            }
        });
        bindClick(R.id.iv_channels_close, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAllPanels();
            }
        });
        bindClick(R.id.iv_epg_close, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAllPanels();
            }
        });
        bindClick(R.id.iv_menu_close, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAllPanels();
            }
        });
        initDrawers();
    }

    private void bindClick(int id, View.OnClickListener l) {
        View v = findViewById(id);
        if (v != null) v.setOnClickListener(l);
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

    /** 统一刷新顶部频道栏与底部操作栏显隐，避免常驻遮挡直播画面。 */
    private void applyControlsVisibility() {
        MobilePlayerAnim.setControlsVisible(liveTop, controlsVisible, true);
        MobilePlayerAnim.setControlsVisible(liveBottom, controlsVisible, false);
    }

    private boolean isPanelShowing() {
        return (panelChannels != null && panelChannels.getVisibility() == View.VISIBLE)
                || (panelEpg != null && panelEpg.getVisibility() == View.VISIBLE)
                || (panelMenu != null && panelMenu.getVisibility() == View.VISIBLE);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN && controlsVisible && !isPanelShowing()) {
            scheduleHideControls(CONTROLS_HIDE_DELAY);
        }
        return super.dispatchTouchEvent(ev);
    }

    private void initDrawers() {
        final List<LiveChannelGroup> groups = ApiConfig.get().getChannelGroupList();
        if (rvLiveGroups != null) {
            groupAdapter = new LiveGroupAdapter();
            groupAdapter.setDark(true);
            rvLiveGroups.setLayoutManager(new LinearLayoutManager(this));
            rvLiveGroups.setAdapter(groupAdapter);
            groupAdapter.setData(groups, groupIndex);
            groupAdapter.setOnItemClickListener(new LiveGroupAdapter.OnItemClickListener() {
                @Override
                public void onItemClick(int position) {
                    if (position < 0 || position >= groups.size()) return;
                    groupIndex = position;
                    List<LiveChannelItem> list = groups.get(position).getLiveChannels();
                    channels = list == null ? new ArrayList<LiveChannelItem>() : list;
                    channelIndex = 0;
                    if (groupAdapter != null) groupAdapter.setSelectedIndex(position);
                    if (drawerChannelAdapter != null) {
                        drawerChannelAdapter.setData(channels);
                        drawerChannelAdapter.setSelectedIndex(0);
                    }
                }
            });
        }
        if (rvLiveChannels != null) {
            drawerChannelAdapter = new LiveChannelAdapter();
            drawerChannelAdapter.setDark(true);
            rvLiveChannels.setLayoutManager(new LinearLayoutManager(this));
            rvLiveChannels.setAdapter(drawerChannelAdapter);
            drawerChannelAdapter.setLogoPattern(MobileLiveLogoHelper.readLogoPattern());
            if (groupIndex >= 0 && groupIndex < groups.size()) {
                drawerChannelAdapter.setData(groups.get(groupIndex).getLiveChannels());
                drawerChannelAdapter.setSelectedIndex(channelIndex);
            }
            drawerChannelAdapter.setOnItemClickListener(new LiveChannelAdapter.OnItemClickListener() {
                @Override
                public void onItemClick(int position) {
                    hideAllPanels();
                    // 抽屉里当前组的频道：直接切到该频道
                    List<LiveChannelGroup> groups = ApiConfig.get().getChannelGroupList();
                    if (groupIndex >= 0 && groupIndex < groups.size()) {
                        channelIndex = position;
                        if (drawerChannelAdapter != null) drawerChannelAdapter.setSelectedIndex(position);
                        playChannel();
                    }
                }
            });
        }
        if (rvEpgList != null) {
            epgAdapter = new EpgAdapter();
            epgAdapter.setDark(true);
            rvEpgList.setLayoutManager(new LinearLayoutManager(this));
            rvEpgList.setAdapter(epgAdapter);
            epgAdapter.setOnItemClickListener(new EpgAdapter.OnItemClickListener() {
                @Override
                public void onItemClick(int position, Epginfo item) {
                    MobileUi.toast(MobileLivePlayActivity.this, "已选择：" + item.title);
                }
            });
        }
    }

    /**
     * 计算右侧半透明面板宽度：取屏幕长边（横屏宽）的 45%，约束在 300~460dp 之间，
     * 保证左侧分组列 + 右侧频道列都有足够空间，频道名与台标完整显示、不被裁切。
     * 用 Display 真实尺寸而非 onCreate 阶段可能仍为竖屏的 resources.widthPixels。
     */
    private void applyPanelWidth() {
        if (panelChannels == null) return;
        int longSide;
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                getDisplay().getRealMetrics(dm);
            } else {
                getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            }
            longSide = Math.max(dm.widthPixels, dm.heightPixels);
        } catch (Throwable t) {
            longSide = Math.max(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
        }
        int minW = MobileUi.dp(this, 300);
        int maxW = MobileUi.dp(this, 460);
        int target = (int) (longSide * 0.45f);
        if (target < minW) target = minW;
        if (target > maxW) target = maxW;
        for (View panel : new View[]{panelChannels, panelEpg, panelMenu}) {
            if (panel != null && panel.getLayoutParams() != null) {
                ViewGroup.LayoutParams lp = panel.getLayoutParams();
                if (lp.width != target) {
                    lp.width = target;
                    panel.setLayoutParams(lp);
                }
            }
        }
    }

    /** 面板打开时淡化底层顶栏/底栏，避免文字透过半透明面板与面板标题重叠。 */
    private void setOverlayDimmed(boolean dimmed) {
        float alpha = dimmed ? 0.22f : 1f;
        View top = findViewById(R.id.live_top);
        View bottom = findViewById(R.id.live_bottom);
        if (top != null) top.setAlpha(alpha);
        if (bottom != null) bottom.setAlpha(alpha);
    }

    /** 统一收起全部右侧面板与遮罩。 */
    private void hideAllPanels() {
        if (panelChannels != null) panelChannels.setVisibility(View.GONE);
        if (panelEpg != null) panelEpg.setVisibility(View.GONE);
        if (panelMenu != null) panelMenu.setVisibility(View.GONE);
        if (panelScrim != null) panelScrim.setVisibility(View.GONE);
        setOverlayDimmed(false);
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    /** 显示指定的右侧半透明面板（其余面板与遮罩同步处理）。 */
    private void showPanel(View panel) {
        if (panel == null) return;
        applyPanelWidth();
        setOverlayDimmed(true);
        setControlsVisible(true);
        handler.removeCallbacks(hideControlsRunnable);
        if (panelChannels != null) {
            panelChannels.setVisibility(panel == panelChannels ? View.VISIBLE : View.GONE);
        }
        if (panelEpg != null) {
            panelEpg.setVisibility(panel == panelEpg ? View.VISIBLE : View.GONE);
        }
        if (panelMenu != null) {
            panelMenu.setVisibility(panel == panelMenu ? View.VISIBLE : View.GONE);
        }
        if (panelScrim != null) panelScrim.setVisibility(View.VISIBLE);
    }

    private void showChannelDrawer() {
        showPanel(panelChannels);
    }

    private void showEpgDrawer() {
        if (panelEpg == null || channels.isEmpty()) return;
        showPanel(panelEpg);
        epgDateOffset = 0;
        loadEpg();
    }

    /** 右侧半透明菜单（直播设置）：可点击关闭图标、遮罩或系统返回取消。 */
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
        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            boolean selected = i == checked;
            TextView tv = new TextView(this);
            tv.setText(items.get(i));
            tv.setTextSize(14);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setPadding(MobileUi.dp(this, 14), 0, MobileUi.dp(this, 14), 0);
            tv.setTextColor(selected ? 0xFF4C8DFF : 0xFFE8E8EC);
            tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            tv.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_panel_item_selected
                    : R.drawable.mobile_bg_panel_item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, MobileUi.dp(this, 42));
            lp.bottomMargin = MobileUi.dp(this, 8);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideAllPanels();
                    if (callback != null) callback.onChoice(index);
                }
            });
            llMenuItems.addView(tv);
        }
        showPanel(panelMenu);
    }

    private void loadEpg() {
        if (channels.isEmpty() || channelIndex < 0 || channelIndex >= channels.size()) return;
        final int seq = ++epgRequestSeq;
        LiveChannelItem channel = channels.get(channelIndex);
        String name = channel.getChannelName() == null ? "" : channel.getChannelName();
        Date date = new Date(System.currentTimeMillis() + epgDateOffset * 24 * 3600 * 1000L);
        MobileEpgHelper.fetch(name, date, new MobileEpgHelper.Callback() {
            @Override
            public void onResult(final List<Epginfo> list) {
                if (seq != epgRequestSeq) return;
                if (epgAdapter != null) epgAdapter.setData(list);
            }
        });
    }

    /** 根据开关刷新右上角时间/分辨率/网速叠加显示与定时刷新任务。 */
    private void updateStatusOverlay() {
        boolean showTime = Hawk.get(HawkConfig.LIVE_SHOW_TIME, false);
        boolean showSpeed = Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false);
        boolean showRes = Hawk.get(HawkConfig.LIVE_SHOW_RESOLUTION, false);
        if (tvTime != null) tvTime.setVisibility(showTime ? View.VISIBLE : View.GONE);
        if (tvNetSpeed != null) tvNetSpeed.setVisibility(showSpeed ? View.VISIBLE : View.GONE);
        if (!showRes && tvResolution != null) tvResolution.setVisibility(View.GONE);
        if (llStatusOverlay != null) {
            llStatusOverlay.setVisibility((showTime || showSpeed || showRes) ? View.VISIBLE : View.GONE);
        }
        handler.removeCallbacks(timeRunnable);
        handler.removeCallbacks(netSpeedRunnable);
        if (showTime) {
            if (tvTime != null) {
                tvTime.setText(new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date()));
            }
            handler.post(timeRunnable);
        }
        if (showSpeed) {
            lastNetBytes = 0;
            lastNetTime = 0;
            if (tvNetSpeed != null) tvNetSpeed.setText("--K/s");
            handler.post(netSpeedRunnable);
        }
    }

    /** 直播偏好设置（对齐 TV 端 7 组中的核心开关）。 */
    private void showLiveSettings() {
        final List<String> options = new ArrayList<>();
        options.add(Hawk.get(HawkConfig.LIVE_SHOW_TIME, false) ? "隐藏时间" : "显示时间");
        options.add(Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false) ? "隐藏网速" : "显示网速");
        options.add(Hawk.get(HawkConfig.LIVE_SHOW_RESOLUTION, false) ? "隐藏分辨率" : "显示分辨率");
        showSideMenu("直播设置", options, -1, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                switch (which) {
                    case 0:
                        Hawk.put(HawkConfig.LIVE_SHOW_TIME, !Hawk.get(HawkConfig.LIVE_SHOW_TIME, false));
                        updateStatusOverlay();
                        break;
                    case 1:
                        Hawk.put(HawkConfig.LIVE_SHOW_NET_SPEED, !Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false));
                        updateStatusOverlay();
                        break;
                    case 2:
                        boolean showRes = !Hawk.get(HawkConfig.LIVE_SHOW_RESOLUTION, false);
                        Hawk.put(HawkConfig.LIVE_SHOW_RESOLUTION, showRes);
                        if (!showRes && tvResolution != null) tvResolution.setVisibility(View.GONE);
                        updateStatusOverlay();
                        resolutionRetryCount = 0;
                        handler.removeCallbacks(resolutionRunnable);
                        if (showRes) handler.postDelayed(resolutionRunnable, RESOLUTION_RETRY_DELAY);
                        break;
                    default:
                        break;
                }
            }
        });
    }

    /** 读取当前直播分辨率（对齐 TV 端：用内核视频尺寸 + 延迟重试，避免依赖具体播放器反射方法）。 */
    private void updateResolution() {
        if (tvResolution == null || videoView == null) return;
        if (!Hawk.get(HawkConfig.LIVE_SHOW_RESOLUTION, false)) {
            tvResolution.setVisibility(View.GONE);
            return;
        }
        int state = videoView.getCurrentPlayState();
        if (state != VideoView.STATE_PREPARED && state != VideoView.STATE_BUFFERED
                && state != VideoView.STATE_PLAYING) {
            return;
        }
        int[] size = videoView.getVideoSize();
        if (size != null && size.length >= 2 && size[0] > 0 && size[1] > 0) {
            tvResolution.setText(size[0] + " x " + size[1]);
            tvResolution.setVisibility(View.VISIBLE);
            resolutionRetryCount = 0;
            handler.removeCallbacks(resolutionRunnable);
        } else if (resolutionRetryCount++ < RESOLUTION_MAX_RETRY) {
            tvResolution.setVisibility(View.GONE);
            handler.postDelayed(resolutionRunnable, RESOLUTION_RETRY_DELAY);
        } else {
            tvResolution.setVisibility(View.GONE);
        }
    }

    private void playChannel() {
        if (channels.isEmpty() || channelIndex < 0 || channelIndex >= channels.size()) return;
        LiveChannelItem channel = channels.get(channelIndex);
        String url = channel.getUrl();
        tvChannelName.setText(channel.getChannelName() == null ? "" : channel.getChannelName());
        timeoutSourceRetries = 0;
        resolutionRetryCount = 0;
        handler.removeCallbacks(resolutionRunnable);
        if (channel.getSourceNum() > 1) {
            tvChannelSource.setText(channel.getSourceName() + "  (" + (channel.getSourceIndex() + 1) + "/" + channel.getSourceNum() + ")");
        } else {
            tvChannelSource.setText(channel.getSourceName() == null ? "" : channel.getSourceName());
        }
        if (TextUtils.isEmpty(url)) {
            tvLiveTip.setText("该频道暂无播放地址");
            tvLiveTip.setVisibility(View.VISIBLE);
            return;
        }
        tvLiveTip.setText("加载中…");
        tvLiveTip.setVisibility(View.VISIBLE);
        updatePlayPauseIcon(true);
        videoView.release();
        MobilePlayerShare.setContentKey(channelKey(channel));
        MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_LIVE_PLAY);
        HashMap<String, String> headers = buildHeaders(channel);
        if (headers != null && !headers.isEmpty()) {
            videoView.setUrl(url, headers);
        } else {
            videoView.setUrl(url);
        }
        videoView.start();
    }

    private HashMap<String, String> buildHeaders(LiveChannelItem channel) {
        HashMap<String, String> header = new HashMap<>();
        HashMap<String, String> web = Hawk.get(HawkConfig.LIVE_WEB_HEADER);
        if (web != null) {
            header.putAll(web);
        }
        header.putAll(channel.getHeaders());
        if (!TextUtils.isEmpty(channel.getChannelFormat())) {
            header.put(ExoMediaSourceHelper.HEADER_FORMAT, channel.getChannelFormat());
        }
        return header.isEmpty() ? null : header;
    }

    /** 只重新拉取当前频道当前直播源（不换台、不换源），用于对齐最新直播进度与播放失败后恢复。 */
    private void refreshChannel() {
        if (channels.isEmpty() || channelIndex < 0 || channelIndex >= channels.size()) return;
        LiveChannelItem channel = channels.get(channelIndex);
        if (TextUtils.isEmpty(channel.getUrl())) {
            MobileUi.toast(this, "该频道暂无播放地址");
            return;
        }
        MobileUi.toast(this, "正在刷新当前直播流");
        playChannel();
    }

    private void switchSource() {
        if (channels.isEmpty()) return;
        LiveChannelItem channel = channels.get(channelIndex);
        if (channel.getSourceNum() <= 1) {
            MobileUi.toast(this, "该频道只有一个播放源");
            return;
        }
        channel.nextSource();
        playChannel();
    }

    private void moveChannel(int delta) {
        if (channels.isEmpty()) return;
        channelIndex = (channelIndex + delta + channels.size()) % channels.size();
        if (groupAdapter != null) groupAdapter.setSelectedIndex(groupIndex);
        playChannel();
    }

    private void togglePlay() {
        if (videoView == null) return;
        int state = videoView.getCurrentPlayState();
        if (state == VideoView.STATE_PLAYING) {
            videoView.pause();
        } else if (state == VideoView.STATE_PAUSED) {
            videoView.resume();
        } else if (state == VideoView.STATE_ERROR || state == VideoView.STATE_IDLE) {
            playChannel();
        } else {
            videoView.start();
        }
    }

    private void updateFullscreenIcon() {
        if (ivFullscreen == null) return;
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        ivFullscreen.setImageResource(landscape
                ? R.drawable.ic_mobile_fullscreen_exit : R.drawable.ic_mobile_fullscreen);
        ivFullscreen.setContentDescription(landscape ? "退出全屏" : "全屏");
    }

    /** 底部左下角播放/暂停图标：与点播播放器保持一致的图标样式。 */
    private void updatePlayPauseIcon(boolean playing) {
        if (ivPlayPause == null) return;
        ivPlayPause.setImageResource(playing ? R.drawable.ic_mobile_pause : R.drawable.ic_mobile_play);
        ivPlayPause.setContentDescription(playing ? "暂停" : "播放");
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
            // 焦点稳定后再复位，避免旋转/过渡动画结束后残留系统缩放或系统字体缩放
            final View decor = getWindow().getDecorView();
            decor.post(new Runnable() {
                @Override
                public void run() {
                    MobileUi.resetWindowTransform(MobileLivePlayActivity.this);
                }
            });
            decor.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) MobileUi.resetWindowTransform(MobileLivePlayActivity.this);
                }
            }, 300L);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        MobileUi.resetWindowTransform(this);
        hideSystemUi();
        updateFullscreenIcon();
        applyPanelWidth();
        applyControlsVisibility();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    @Override
    public void onBackPressed() {
        // 优先收起右侧面板（频道/节目单/设置），再退出播放页
        if ((panelChannels != null && panelChannels.getVisibility() == View.VISIBLE)
                || (panelEpg != null && panelEpg.getVisibility() == View.VISIBLE)
                || (panelMenu != null && panelMenu.getVisibility() == View.VISIBLE)) {
            hideAllPanels();
            return;
        }
        super.onBackPressed();
    }

    /** 当前是否处于“播放中/加载中”意图（暂停、空闲、错误均视为非播放）。 */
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
        // 退出全屏 / 返回时回传当前频道与播放源，直播页据此同步内嵌预览
        try {
            Intent data = new Intent();
            data.putExtra(EXTRA_GROUP_INDEX, groupIndex);
            data.putExtra(EXTRA_CHANNEL_INDEX, channelIndex);
            if (channels != null && channelIndex >= 0 && channelIndex < channels.size()) {
                data.putExtra(EXTRA_SOURCE_INDEX, channels.get(channelIndex).getSourceIndex());
            }
            setResult(RESULT_OK, data);
        } catch (Throwable ignored) {
        }
        if (!handedOff) {
            handedOff = true;
            boolean canHandoff = videoView != null
                    && MobilePlayerShare.isTextureRender()
                    && MobilePlayerShare.peek() == videoView
                    && MobilePlayerShare.OWNER_LIVE_PLAY.equals(MobilePlayerShare.getOwner());
            if (canHandoff) {
                // 把播放器交还直播页预览：不暂停、不释放，画面无缝衔接
                handedToLive = true;
                MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_LIVE);
                MobilePlayerShare.setHandingOff(true);
                // 记录退出全屏时的播放/暂停状态，直播页按原状态接管
                MobilePlayerShare.setPlayWhenReady(isPlaybackActive());
                try {
                    videoView.setOnClickListener(null);
                    videoView.setOnTouchListener(null);
                    videoView.setClickable(false);
                    if (doubleTapHelper != null) {
                        doubleTapHelper.cancelPending();
                        doubleTapHelper = null;
                    }
                } catch (Throwable ignored) {
                }
                // 不在此处 detach：保留画面直到直播页接管（attach 时自动移走），避免退出瞬间黑屏
            } else {
                MobilePlayerShare.setHandingOff(false);
            }
        }
        super.finish();
        MobilePlayerAnim.applyFullscreenTransition(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        MobileUi.resetWindowTransform(this);
        updateStatusOverlay();
        resolutionRetryCount = 0;
        handler.removeCallbacks(resolutionRunnable);
        if (Hawk.get(HawkConfig.LIVE_SHOW_RESOLUTION, false)) {
            handler.postDelayed(resolutionRunnable, RESOLUTION_RETRY_DELAY);
        } else if (tvResolution != null) {
            tvResolution.setVisibility(View.GONE);
        }
        setControlsVisible(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(timeRunnable);
        handler.removeCallbacks(netSpeedRunnable);
        handler.removeCallbacks(timeoutRunnable);
        handler.removeCallbacks(hideControlsRunnable);
        handler.removeCallbacks(resolutionRunnable);
        if (!handedToLive && videoView != null && videoView.isPlaying()) {
            videoView.pause();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (videoView != null && playStateListener != null) {
            videoView.removeOnStateChangeListener(playStateListener);
        }
        if (videoView != null && MobilePlayerShare.peek() == videoView) {
            if (!handedToLive) {
                MobilePlayerShare.detach(videoView);
                MobilePlayerShare.release();
            } else if (videoView.getParent() == null || videoView.getParent() == livePlayRoot) {
                // 直播页未接管（例如直播页已销毁），释放避免残留
                MobilePlayerShare.detach(videoView);
                MobilePlayerShare.release();
            }
        }
        videoView = null;
        super.onDestroy();
    }
}
