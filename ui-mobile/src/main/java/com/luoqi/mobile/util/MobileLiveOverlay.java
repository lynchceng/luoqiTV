package com.luoqi.mobile.util;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.github.tvbox.osc.bean.Epginfo;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.player.MyVideoView;
import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 直播单 Activity 内全屏控制层：复用 activity_mobile_live_play.xml 与手机端已有选台/线路/设置能力，
 * 由 MobileFullscreenHost 在同一 Activity 内展示，不启动独立全屏 Activity。仅用于 ui-mobile。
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

    private static final long TICK_INTERVAL = 500L;

    private final Activity activity;
    private final MobileFullscreenHost host;
    private final Host api;
    private final View root;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private View liveTop;
    private View liveBottom;
    private ImageView ivPlayPause;
    private TextView tvChannelName;
    private TextView tvChannelSource;
    private TextView tvTime;
    private TextView tvNetSpeed;
    private long lastTapAt = 0L;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            handler.postDelayed(this, TICK_INTERVAL);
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
        updateStatus();
        handler.post(tick);
    }

    public void onEntered() {
        View container = root.findViewById(R.id.live_play_root);
        host.attachPlayerTo(container instanceof ViewGroup ? (ViewGroup) container : null);
        updateStatus();
    }

    public void destroy() {
        handler.removeCallbacks(tick);
        root.setOnClickListener(null);
    }

    private void bindViews() {
        liveTop = find(R.id.live_top);
        liveBottom = find(R.id.live_bottom);
        ivPlayPause = find(R.id.iv_play_pause);
        tvChannelName = find(R.id.tv_channel_name);
        tvChannelSource = find(R.id.tv_channel_source);
        tvTime = find(R.id.tv_time);
        tvNetSpeed = find(R.id.tv_net_speed);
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
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleControls();
            }
        });
        if (ivPlayPause != null) ivPlayPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                api.togglePlay();
                updatePlayIcon();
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
            }
        });
        bindClick(R.id.tv_live_settings, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                api.showLiveSettings();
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
                MobileUi.toast(activity, "正在重新加载频道");
            }
        });
        bindDoubleTapGesture();
    }

    private void bindClick(int id, View.OnClickListener listener) {
        View v = find(id);
        if (v != null) v.setOnClickListener(listener);
    }

    private void bindDoubleTapGesture() {
        final View surface = find(R.id.live_play_root);
        if (surface == null) return;
        surface.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                    long now = SystemClock.uptimeMillis();
                    if (now - lastTapAt < 300L) {
                        lastTapAt = 0L;
                        api.togglePlay();
                        updatePlayIcon();
                        return true;
                    }
                    lastTapAt = now;
                }
                return false;
            }
        });
    }

    private void toggleControls() {
        boolean show = liveTop == null || liveTop.getVisibility() != View.VISIBLE;
        MobilePlayerAnim.setControlsVisible(liveTop, show, true);
        MobilePlayerAnim.setControlsVisible(liveBottom, show, false);
    }

    private void updatePlayIcon() {
        MyVideoView v = api.videoView();
        boolean playing = v != null && v.isPlaying();
        if (ivPlayPause != null) ivPlayPause.setImageResource(
                playing ? R.drawable.ic_mobile_pause : R.drawable.ic_mobile_play);
        if (tvNetSpeed != null) tvNetSpeed.setText(playing ? "播放中" : "已暂停");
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
        if (tvTime != null) {
            tvTime.setText(new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date()));
        }
        updatePlayIcon();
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
    }

    private void showChannels() {
        final List<LiveChannelGroup> groups = api.groups();
        if (groups == null || groups.isEmpty()) {
            MobileUi.toast(activity, "暂无频道分组");
            return;
        }
        List<String> names = new ArrayList<String>();
        for (LiveChannelGroup g : groups) names.add(g.getGroupName());
        MobileUi.singleChoice(activity, "选择频道组", names,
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
        MobileUi.singleChoice(activity, "选择频道", names,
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
        MobileUi.singleChoice(activity, "节目单", lines, 0, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
            }
        });
    }

    public void exitFullscreen() {
        api.onExitFullscreen();
        host.exit(null);
    }
}
