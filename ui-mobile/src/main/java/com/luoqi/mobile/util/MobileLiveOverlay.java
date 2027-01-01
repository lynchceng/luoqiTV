package com.luoqi.mobile.util;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.TextView;

import com.github.tvbox.osc.bean.Epginfo;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.HawkConfig;
import com.luoqi.mobile.R;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import xyz.doikki.videoplayer.player.VideoView;

/**
 * 直播单 Activity 内全屏控制层：复用 activity_mobile_live_play.xml 与手机端已有选台/线路/设置能力，
 * 由 MobileFullscreenHost 在同一 Activity 内展示，不启动独立全屏 Activity。仅用于 ui-mobile。
 * 单击显隐 / 双击暂停 / 上下滑亮度音量 / 自动隐藏 / 时间网速分辨率叠加对齐原 MobileLivePlayActivity。
 */
public final class MobileLiveOverlay {
    public interface Host {
        Activity activity();
        MyVideoView videoView();
        void togglePlay();
        List<LiveChannelGroup> groups();
        int selectedGroup();
        int selectedChannel();
        void selectGroup(int index);
        void selectChannel(int position);
        void showSourcePicker();
        void showLiveSettings();
        List<Epginfo> currentEpg();
        String currentChannelName();
        void onExitFullscreen();
    }

    private static final long CONTROLS_HIDE_DELAY = 3500L;
    private static final long TICK_INTERVAL = 500L;
    private static final int RESOLUTION_MAX_RETRY = 10;
    private static final long RESOLUTION_RETRY_DELAY = 300L;

    private final Activity activity;
    private final MobileFullscreenHost host;
    private final Host api;
    private final View root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MobilePlayerGestures gestures;
    private MobilePlayerSideMenu sideMenu;

    private View liveTop;
    private View liveBottom;
    private View llStatusOverlay;
    private ImageView ivPlayPause;
    private TextView tvChannelName;
    private TextView tvChannelSource;
    private TextView tvTime;
    private TextView tvResolution;
    private TextView tvNetSpeed;
    private TextView tvLiveTip;
    private long lastNetBytes = 0L;
    private long lastNetTime = 0L;
    private int resolutionRetryCount = 0;
    private boolean controlsVisible = true;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            handler.postDelayed(this, TICK_INTERVAL);
        }
    };
    private final Runnable hideControls = new Runnable() {
        @Override
        public void run() {
            if (controlsVisible) setControlsVisible(false);
        }
    };
    private final Runnable timeRunnable = new Runnable() {
        @Override
        public void run() {
            if (tvTime != null && Hawk.get(HawkConfig.LIVE_SHOW_TIME, false)) {
                tvTime.setText(new java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        .format(new java.util.Date()));
            }
            handler.postDelayed(this, 1000L);
        }
    };
    private final Runnable netSpeedRunnable = new Runnable() {
        @Override
        public void run() {
            if (Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false) && tvNetSpeed != null) {
                try {
                    long bytes = android.net.TrafficStats.getTotalRxBytes();
                    long now = System.currentTimeMillis();
                    if (lastNetTime > 0L && now > lastNetTime && bytes >= lastNetBytes) {
                        double kbPerSec = (bytes - lastNetBytes) * 1000.0 / (now - lastNetTime) / 1024.0;
                        tvNetSpeed.setText(kbPerSec >= 1024.0
                                ? String.format(Locale.getDefault(), "%.1fM/s", kbPerSec / 1024.0)
                                : String.format(Locale.getDefault(), "%.0fK/s", kbPerSec));
                    }
                    lastNetBytes = bytes;
                    lastNetTime = now;
                } catch (Throwable ignored) {
                }
            }
            handler.postDelayed(this, 1000L);
        }
    };
    private final Runnable resolutionRunnable = new Runnable() {
        @Override
        public void run() {
            updateResolution();
        }
    };
    private final Runnable hideTipRunnable = new Runnable() {
        @Override
        public void run() {
            if (tvLiveTip != null) tvLiveTip.setVisibility(View.GONE);
        }
    };

    public MobileLiveOverlay(Activity activity, MobileFullscreenHost host, Host api) {
        this.activity = activity;
        this.host = host;
        this.api = api;
        this.root = android.view.LayoutInflater.from(activity)
                .inflate(R.layout.activity_mobile_live_play, null, false);
        host.addUiLayer(root);
        bindViews();
        bindActions();
        sideMenu = new MobilePlayerSideMenu(activity, root, new Runnable() {
            @Override
            public void run() {
                scheduleHideControls(CONTROLS_HIDE_DELAY);
            }
        });
        applyControlsVisibility();
        updateStatusOverlay();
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
        handler.post(timeRunnable);
        handler.post(netSpeedRunnable);
        scheduleHideControls(CONTROLS_HIDE_DELAY);
        if (Hawk.get(HawkConfig.LIVE_SHOW_RESOLUTION, false)) {
            handler.postDelayed(resolutionRunnable, RESOLUTION_RETRY_DELAY);
        }
    }

    public void onEntered() {
        View container = root.findViewById(R.id.live_play_root);
        host.attachPlayerTo(container instanceof ViewGroup ? (ViewGroup) container : null);
        gestures = new MobilePlayerGestures(activity, api.videoView(), tvLiveTip, false,
                new MobilePlayerGestures.Listener() {
                    @Override
                    public void onSingleTap() {
                        setControlsVisible(!controlsVisible);
                    }

                    @Override
                    public void onDoubleTap() {
                        api.togglePlay();
                        updatePlayIcon();
                    }

                    @Override
                    public boolean blocked() {
                        return sideMenu != null && sideMenu.isShowing();
                    }

                    @Override
                    public long durationMs() {
                        return 0L;
                    }

                    @Override
                    public void onSeekFinished(long targetMs) {
                    }
                });
        gestures.attach();
        applyCutoutSafeArea(null);
        updateStatus();
    }

    public void destroy() {
        if (sideMenu != null) {
            sideMenu.hide();
            sideMenu = null;
        }
        handler.removeCallbacks(tick);
        handler.removeCallbacks(hideControls);
        handler.removeCallbacks(timeRunnable);
        handler.removeCallbacks(netSpeedRunnable);
        handler.removeCallbacks(resolutionRunnable);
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
        // 顶部与右上角叠加区避让左右/顶部挖孔；底部按钮栏只避让上下，避免被推离左侧
        if (insets == null) {
            host.applySafePadding(liveTop, llStatusOverlay);
            host.applySafePaddingVertical(liveBottom);
        } else {
            host.applySafePadding(insets, liveTop, llStatusOverlay);
            host.applySafePaddingVertical(insets, liveBottom);
        }
    }

    private void bindViews() {
        liveTop = find(R.id.live_top);
        liveBottom = find(R.id.live_bottom);
        llStatusOverlay = find(R.id.ll_status_overlay);
        ivPlayPause = find(R.id.iv_play_pause);
        tvChannelName = find(R.id.tv_channel_name);
        tvChannelSource = find(R.id.tv_channel_source);
        tvTime = find(R.id.tv_time);
        tvResolution = find(R.id.tv_resolution);
        tvNetSpeed = find(R.id.tv_net_speed);
        tvLiveTip = find(R.id.tv_live_gesture_tip);
        root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        View playerRoot = find(R.id.live_play_root);
        if (playerRoot != null) playerRoot.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        MobilePlayerAnim.attachPressScale(ivPlayPause, find(R.id.iv_fullscreen), find(R.id.tv_switch_source),
                find(R.id.tv_epg), find(R.id.tv_channel_list), find(R.id.tv_live_settings));
    }

    private <T extends View> T find(int id) {
        return root.findViewById(id);
    }

    private void bindActions() {
        // 单击切换控件 / 双击暂停 / 上下滑亮度音量由 MobilePlayerGestures 直接绑定在共享播放器上
        if (ivPlayPause != null) ivPlayPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                api.togglePlay();
                updatePlayIcon();
                scheduleHideControls(CONTROLS_HIDE_DELAY);
            }
        });
        bindClick(R.id.iv_back, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitFullscreen();
            }
        });
        bindClick(R.id.iv_fullscreen, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitFullscreen();
            }
        });
        bindClick(R.id.tv_channel_list, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChannels();
            }
        });
        bindClick(R.id.tv_epg, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showEpg();
            }
        });
        bindClick(R.id.tv_switch_source, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                api.showSourcePicker();
                scheduleHideControls(CONTROLS_HIDE_DELAY);
            }
        });
        bindClick(R.id.tv_live_settings, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLiveSettingsMenu();
            }
        });
        bindClick(R.id.tv_prev, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shiftChannel(-1);
            }
        });
        bindClick(R.id.tv_next, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shiftChannel(1);
            }
        });
        bindClick(R.id.tv_refresh, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                api.selectChannel(api.selectedChannel());
                showTipTimed("正在重新加载频道", 1500L);
            }
        });
    }

    private void bindClick(int id, View.OnClickListener listener) {
        View v = find(id);
        if (v != null) v.setOnClickListener(listener);
    }

    private void showTipTimed(String text, long delayMillis) {
        if (tvLiveTip == null) return;
        tvLiveTip.setText(text);
        tvLiveTip.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideTipRunnable);
        handler.postDelayed(hideTipRunnable, delayMillis);
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        applyControlsVisibility();
        if (visible) {
            scheduleHideControls(CONTROLS_HIDE_DELAY);
        } else {
            handler.removeCallbacks(hideControls);
        }
    }

    private void applyControlsVisibility() {
        MobilePlayerAnim.setControlsVisible(liveTop, controlsVisible, true);
        MobilePlayerAnim.setControlsVisible(liveBottom, controlsVisible, false);
    }

    private void scheduleHideControls(long delay) {
        handler.removeCallbacks(hideControls);
        MyVideoView v = api.videoView();
        if (controlsVisible && (sideMenu == null || !sideMenu.isShowing())
                && v != null && v.isPlaying()) {
            handler.postDelayed(hideControls, delay);
        }
    }

    private void updatePlayIcon() {
        MyVideoView v = api.videoView();
        boolean playing = v != null && v.isPlaying();
        if (ivPlayPause != null) ivPlayPause.setImageResource(
                playing ? R.drawable.ic_mobile_pause : R.drawable.ic_mobile_play);
        if (tvNetSpeed != null && !Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false)) {
            tvNetSpeed.setText(playing ? "播放中" : "已暂停");
        }
    }

    private void updateStatus() {
        String name = api.currentChannelName();
        if (tvChannelName != null) tvChannelName.setText(TextUtils.isEmpty(name) ? "直播" : name);
        List<LiveChannelGroup> groups = api.groups();
        if (tvChannelSource != null) {
            int gi = api.selectedGroup();
            tvChannelSource.setText(groups != null && gi >= 0 && gi < groups.size()
                    ? groups.get(gi).getGroupName() : "");
        }
        updatePlayIcon();
    }

    /* ==================== 时间 / 网速 / 分辨率叠加 ==================== */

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
    }

    private void updateResolution() {
        if (tvResolution == null || api.videoView() == null) return;
        if (!Hawk.get(HawkConfig.LIVE_SHOW_RESOLUTION, false)) {
            tvResolution.setVisibility(View.GONE);
            return;
        }
        MyVideoView v = api.videoView();
        int state = v.getCurrentPlayState();
        if (state != VideoView.STATE_PREPARED && state != VideoView.STATE_BUFFERED
                && state != VideoView.STATE_PLAYING) {
            return;
        }
        int[] size = v.getVideoSize();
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

    private void showLiveSettingsMenu() {
        List<String> options = new ArrayList<String>();
        options.add(Hawk.get(HawkConfig.LIVE_SHOW_TIME, false) ? "隐藏时间" : "显示时间");
        options.add(Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false) ? "隐藏网速" : "显示网速");
        options.add(Hawk.get(HawkConfig.LIVE_SHOW_RESOLUTION, false) ? "隐藏分辨率" : "显示分辨率");
        sideMenu.show("直播设置", options, -1, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                switch (which) {
                    case 0:
                        Hawk.put(HawkConfig.LIVE_SHOW_TIME, !Hawk.get(HawkConfig.LIVE_SHOW_TIME, false));
                        updateStatusOverlay();
                        break;
                    case 1:
                        Hawk.put(HawkConfig.LIVE_SHOW_NET_SPEED,
                                !Hawk.get(HawkConfig.LIVE_SHOW_NET_SPEED, false));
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
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void shiftChannel(int delta) {
        List<LiveChannelGroup> groups = api.groups();
        if (groups == null || api.selectedGroup() < 0 || api.selectedGroup() >= groups.size()) return;
        ArrayList<LiveChannelItem> channels = groups.get(api.selectedGroup()).getLiveChannels();
        if (channels == null || channels.isEmpty()) return;
        int next = api.selectedChannel() + delta;
        if (next < 0 || next >= channels.size()) {
            MobileUi.toast(activity, delta < 0 ? "已经是第一个频道" : "已经是最后一个频道");
            return;
        }
        api.selectChannel(next);
        updateStatus();
        scheduleHideControls(CONTROLS_HIDE_DELAY);
    }

    private void showChannels() {
        final List<LiveChannelGroup> groups = api.groups();
        if (groups == null || groups.isEmpty()) {
            MobileUi.toast(activity, "暂无频道分组");
            return;
        }
        List<String> names = new ArrayList<String>();
        for (LiveChannelGroup g : groups) names.add(g.getGroupName());
        sideMenu.show("选择频道组", names,
                Math.max(0, api.selectedGroup()), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        if (which < 0 || which >= groups.size()) return;
                        api.selectGroup(which);
                        showChannelList(groups.get(which));
                    }
                });
    }

    private void showChannelList(final LiveChannelGroup group) {
        if (group == null || group.getLiveChannels() == null || group.getLiveChannels().isEmpty()) return;
        final ArrayList<LiveChannelItem> channels = group.getLiveChannels();
        List<String> names = new ArrayList<String>();
        for (LiveChannelItem item : channels) names.add(item.getChannelName());
        sideMenu.show("选择频道", names,
                Math.max(0, api.selectedChannel()), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        if (which >= 0 && which < channels.size()) {
                            api.selectChannel(which);
                            updateStatus();
                        }
                    }
                });
    }

    private void showEpg() {
        List<Epginfo> epg = api.currentEpg();
        if (epg == null || epg.isEmpty()) {
            MobileUi.toast(activity, "当前频道暂无节目单");
            return;
        }
        List<String> lines = new ArrayList<String>();
        for (Epginfo info : epg) {
            lines.add((TextUtils.isEmpty(info.start) ? "" : info.start + " ")
                    + (TextUtils.isEmpty(info.title) ? "" : info.title));
        }
        sideMenu.show("节目单", lines, 0, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
            }
        });
    }

    /** 全屏直播源切换走右侧抽屉（由宿主 Fragment 在单 Activity 全屏时调用）。 */
    public void showSourcePicker(List<String> names, int checked, MobileUi.OnChoice callback) {
        sideMenu.show("切换直播源", names, checked, callback);
    }

    /** 返回键优先关闭右侧抽屉。 */
    public boolean onBackPressed() {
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
