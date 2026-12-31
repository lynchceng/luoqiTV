package com.luoqi.mobile.util;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.github.tvbox.osc.api.DanmuHelper;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.HawkConfig;
import com.luoqi.mobile.R;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import master.flame.danmaku.danmaku.ui.widget.DanmakuView;

/**
 * 点播单 Activity 内全屏控制层：复用 activity_mobile_play.xml 与手机端已有弹层组件，
 * 由 MobileFullscreenHost 在同一 Activity 内展示，不启动独立全屏 Activity。
 * 仅用于 ui-mobile。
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
        void showDanmuOptions();
        void onExitFullscreen();
    }

    private static final long CONTROLS_HIDE_DELAY = 3500L;
    private static final long TICK_INTERVAL = 250L;

    private final Activity activity;
    private final MobileFullscreenHost host;
    private final Host api;
    private final View root;
    private final Handler handler = new Handler(Looper.getMainLooper());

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
    private TextView tvTitle;
    private TextView tvCurTime;
    private TextView tvTotalTime;
    private TextView tvClock;
    private TextView tvResolution;
    private SeekBar sbProgress;
    private View panelScrim;

    private boolean controlsVisible = true;
    private boolean controlsLocked = false;
    private boolean seeking = false;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            updateClock();
            handler.postDelayed(this, TICK_INTERVAL);
        }
    };
    private final Runnable hideControls = new Runnable() {
        @Override
        public void run() {
            if (controlsVisible && !controlsLocked) setControlsVisible(false);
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
        applyControlsVisibility();
        updateDanmuIcon();
        refreshTitle();
        handler.post(tick);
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
        updateProgress();
        updateDanmuIcon();
    }

    public void destroy() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(hideControls);
        root.setOnClickListener(null);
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
        tvTitle = find(R.id.tv_player_title);
        tvCurTime = find(R.id.tv_cur_time);
        tvTotalTime = find(R.id.tv_total_time);
        tvClock = find(R.id.tv_player_clock);
        tvResolution = find(R.id.tv_player_resolution);
        sbProgress = find(R.id.sb_progress);
        panelScrim = find(R.id.panel_scrim);
        root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        ViewGroup playerContainer = find(R.id.player_container);
        if (playerContainer != null) playerContainer.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        MobilePlayerAnim.attachPressScale(ivPlayPause, ivBottomPlay, ivDanmu, ivLock,
                ivFullscreen, find(R.id.iv_player_cast), find(R.id.iv_player_scale));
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
        bindClick(R.id.btn_subtitle, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                searchSubtitle();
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
                if (controlsLocked) setControlsVisible(true);
                applyControlsVisibility();
                if (controlsLocked) scheduleHideControls(2000L);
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
                    }
                }
            });
        }
        bindDoubleTapGesture();
    }

    private void bindClick(int id, View.OnClickListener listener) {
        View v = find(id);
        if (v != null) v.setOnClickListener(listener);
    }

    private void bindDoubleTapGesture() {
        final View surface = find(R.id.player_container);
        if (surface == null) return;
        final long[] lastTap = new long[1];
        surface.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    long now = SystemClock.uptimeMillis();
                    if (now - lastTap[0] < 300L) {
                        lastTap[0] = 0L;
                        api.togglePlay();
                        updatePlayIcon();
                        setControlsVisible(!controlsVisible);
                        return true;
                    }
                    lastTap[0] = now;
                }
                return false;
            }
        });
    }

    private void toggleControls() {
        setControlsVisible(!controlsVisible);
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
        handler.removeCallbacks(hideControls);
        MyVideoView v = api.videoView();
        if (controlsVisible && !controlsLocked && v != null && v.isPlaying()) {
            handler.postDelayed(hideControls, delay);
        }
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
        if (tvTitle != null && vod != null && !TextUtils.isEmpty(vod.name)) {
            tvTitle.setText(vod.name);
        }
        if (tvResolution != null) tvResolution.setText("");
        if (tvClock != null) {
            tvClock.setText(new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date()));
        }
    }

    private void updateClock() {
        if (tvClock != null) {
            tvClock.setText(new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date()));
        }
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
        updatePlayIcon();
        updateDanmuIcon();
    }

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

    private void showEpisodePicker() {
        final VodInfo vod = api.vodInfo();
        if (vod == null || vod.seriesMap == null || vod.seriesMap.isEmpty()) {
            MobileUi.toast(activity, "暂无选集");
            return;
        }
        final List<String> flags = new ArrayList<String>();
        final List<String> flagKeys = new ArrayList<String>();
        if (vod.seriesFlags != null) {
            for (VodInfo.VodSeriesFlag f : vod.seriesFlags) {
                flags.add(f.name);
                flagKeys.add(f.name);
            }
        }
        if (flags.isEmpty()) {
            for (String key : vod.seriesMap.keySet()) {
                flags.add(key);
                flagKeys.add(key);
            }
        }
        final int flagIndex = Math.max(0, flagKeys.indexOf(vod.playFlag));
        MobileUi.singleChoice(activity, "选择线路", flags, flagIndex, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which < 0 || which >= flagKeys.size()) return;
                api.switchFlag(which);
                showEpisodeList();
            }
        });
    }

    private void showEpisodeList() {
        final VodInfo vod = api.vodInfo();
        if (vod == null || vod.seriesMap == null || TextUtils.isEmpty(vod.playFlag)) return;
        final List<VodInfo.VodSeries> list = vod.seriesMap.get(vod.playFlag);
        if (list == null || list.isEmpty()) return;
        List<String> labels = new ArrayList<String>();
        for (VodInfo.VodSeries s : list) labels.add(s.name);
        MobileUi.singleChoice(activity, "选择剧集", labels, Math.max(0, vod.playIndex), new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which >= 0 && which < list.size()) api.selectSeries(which);
            }
        });
    }

    private void showSettings() {
        MobilePlayerSettingsSheet.showSide(activity, new MobilePlayerSettingsSheet.Listener() {
            @Override
            public void onPlayerChanged(int option) {
                api.cyclePlayer();
            }

            @Override
            public void onScaleChanged(int scale) {
                MyVideoView v = api.videoView();
                if (v != null) v.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(scale));
            }

            @Override
            public void onSpeedChanged(float speed) {
                MyVideoView v = api.videoView();
                if (v != null) v.setSpeed(speed);
            }

            @Override
            public void onAction(int action) {
                switch (action) {
                    case MobilePlayerSettingsSheet.ACTION_DANMU:
                        api.showDanmuOptions();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_CAST:
                        showCast();
                        break;
                    case MobilePlayerSettingsSheet.ACTION_PREV:
                        shiftSeries(-1);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_NEXT:
                        shiftSeries(1);
                        break;
                    case MobilePlayerSettingsSheet.ACTION_REFRESH:
                        MyVideoView v = api.videoView();
                        if (v != null && !TextUtils.isEmpty(api.currentPlayUrl())) {
                            v.setUrl(api.currentPlayUrl(), api.currentHeaders());
                        }
                        break;
                    case MobilePlayerSettingsSheet.ACTION_REPLAY:
                        MyVideoView vr = api.videoView();
                        if (vr != null) vr.seekTo(0L);
                        break;
                    default:
                        break;
                }
            }
        });
        scheduleHideControls(CONTROLS_HIDE_DELAY);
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
        MobileUi.singleChoice(activity, "播放倍速", labels, checked, new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                if (which >= 0 && which < values.length && api.videoView() != null) {
                    api.videoView().setSpeed(values[which]);
                }
            }
        });
    }

    private void showScalePicker() {
        final String[] labels = {"默认", "16:9", "4:3", "填充", "裁剪"};
        int saved = MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0);
        MobileUi.singleChoice(activity, "画面比例", java.util.Arrays.asList(labels),
                Math.max(0, Math.min(labels.length - 1, saved)), new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        Hawk.put(HawkConfig.PLAY_SCALE, which);
                        MyVideoView v = api.videoView();
                        if (v != null) v.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(which));
                    }
                });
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
    }

    private void searchSubtitle() {
        final VodInfo vod = api.vodInfo();
        if (vod == null || TextUtils.isEmpty(vod.name)) {
            MobileUi.toast(activity, "暂无片名，无法搜索字幕");
            return;
        }
        MobileUi.toast(activity, "正在搜索字幕…");
        MobileSubtitleHelper.search(vod.name, new MobileSubtitleHelper.Callback<List<com.github.tvbox.osc.bean.Subtitle>>() {
            @Override
            public void onResult(final List<com.github.tvbox.osc.bean.Subtitle> result) {
                if (result == null || result.isEmpty()) {
                    MobileUi.toast(activity, "未找到匹配字幕");
                    return;
                }
                List<String> names = new ArrayList<String>();
                for (com.github.tvbox.osc.bean.Subtitle s : result) names.add(s.getName());
                MobileUi.singleChoice(activity, "选择字幕", names, 0, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        if (which >= 0 && which < result.size()) loadSubtitleItem(result.get(which));
                    }
                });
            }
        });
    }

    private void loadSubtitleItem(final com.github.tvbox.osc.bean.Subtitle subtitle) {
        MobileSubtitleHelper.listFiles(subtitle, new MobileSubtitleHelper.Callback<List<com.github.tvbox.osc.bean.Subtitle>>() {
            @Override
            public void onResult(final List<com.github.tvbox.osc.bean.Subtitle> files) {
                if (files == null || files.isEmpty()) {
                    MobileUi.toast(activity, "该字幕无可用文件");
                    return;
                }
                if (files.size() == 1) {
                    resolveAndLoad(files.get(0));
                    return;
                }
                List<String> names = new ArrayList<String>();
                for (com.github.tvbox.osc.bean.Subtitle f : files) names.add(f.getName());
                MobileUi.singleChoice(activity, "选择字幕文件", names, 0, new MobileUi.OnChoice() {
                    @Override
                    public void onChoice(int which) {
                        if (which >= 0 && which < files.size()) resolveAndLoad(files.get(which));
                    }
                });
            }
        });
    }

    private void resolveAndLoad(final com.github.tvbox.osc.bean.Subtitle subtitle) {
        final String cacheKey = api.sourceKey() + "_" + (api.vodInfo() == null ? "" : api.vodInfo().id);
        MobileSubtitleHelper.resolveUrl(subtitle, new MobileSubtitleHelper.Callback<String>() {
            @Override
            public void onResult(String url) {
                if (TextUtils.isEmpty(url)) {
                    MobileUi.toast(activity, "字幕地址解析失败");
                    return;
                }
                View subtitleView = root.findViewById(R.id.subtitle_view);
                MobileSubtitleHelper.load(url, cacheKey,
                        subtitleView instanceof com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView
                                ? (com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView) subtitleView : null,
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

    public void exitFullscreen() {
        api.onExitFullscreen();
        host.exit(null);
    }
}
