package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.MD5;
import com.github.tvbox.osc.util.PlayerHelper;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.google.gson.JsonObject;
import com.luoqi.core.MediaInfoBridge;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.ChipAdapter;
import com.luoqi.mobile.adapter.SeriesAdapter;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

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
    private static final String[] SPEED_LABELS = {"1.0x", "1.25x", "1.5x", "2.0x"};
    private static final float[] SPEED_VALUES = {1.0f, 1.25f, 1.5f, 2.0f};

    private MyVideoView videoView;
    private FrameLayout playerContainer;
    private LinearLayout panelEpisodes;
    private LinearLayout playerTop;
    private LinearLayout playerBottom;
    private ImageView ivPlayPause;
    private SeekBar sbProgress;
    private TextView tvCurTime;
    private TextView tvTotalTime;
    private TextView tvFullscreen;
    private TextView tvPlayerTitle;
    private TextView tvSpeed;
    private TextView tvTip;
    private RecyclerView rvFlags;
    private RecyclerView rvSeries;

    private SourceViewModel sourceViewModel;
    private ChipAdapter flagAdapter;
    private SeriesAdapter seriesAdapter;
    private VodInfo vodInfo;
    private String sourceKey;
    private String progressKey;
    private long durationMs = 0;
    private boolean userSeeking = false;
    private int speedIndex = 0;
    private boolean released = false;
    private String currentPlayUrl = "";
    private MediaInfoBridge.Provider mediaProvider;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            updateProgressUi();
            handler.postDelayed(this, 500);
        }
    };

    public static Intent createIntent(Context context) {
        return new Intent(context, MobilePlayActivity.class);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_play);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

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
        applyOrientation();
        playEpisode(vodInfo.playIndex);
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
        videoView = findViewById(R.id.video_view);
        playerContainer = findViewById(R.id.player_container);
        panelEpisodes = findViewById(R.id.panel_episodes);
        playerTop = findViewById(R.id.player_top);
        playerBottom = findViewById(R.id.player_bottom);
        ivPlayPause = findViewById(R.id.iv_play_pause);
        sbProgress = findViewById(R.id.sb_progress);
        tvCurTime = findViewById(R.id.tv_cur_time);
        tvTotalTime = findViewById(R.id.tv_total_time);
        tvFullscreen = findViewById(R.id.tv_fullscreen);
        tvPlayerTitle = findViewById(R.id.tv_player_title);
        tvSpeed = findViewById(R.id.tv_player_speed);
        tvTip = findViewById(R.id.tv_player_tip);
        rvFlags = findViewById(R.id.rv_flags);
        rvSeries = findViewById(R.id.rv_series);

        ((ImageView) findViewById(R.id.iv_back)).setColorFilter(Color.WHITE);
        ivPlayPause.setColorFilter(Color.WHITE);
        ivPlayPause.setOnClickListener(new View.OnClickListener() {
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
        tvFullscreen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleOrientation();
            }
        });
        tvSpeed.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                speedIndex = (speedIndex + 1) % SPEED_VALUES.length;
                if (videoView != null) {
                    videoView.setSpeed(SPEED_VALUES[speedIndex]);
                }
                tvSpeed.setText(SPEED_LABELS[speedIndex]);
            }
        });
        videoView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = playerBottom.getVisibility() != View.VISIBLE;
                playerTop.setVisibility(show ? View.VISIBLE : View.GONE);
                playerBottom.setVisibility(show ? View.VISIBLE : View.GONE);
            }
        });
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
                if (videoView != null) {
                    videoView.seekTo(seekBar.getProgress());
                }
            }
        });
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
        videoView.addOnStateChangeListener(new VideoView.SimpleOnStateChangeListener() {
            @Override
            public void onPlayStateChanged(int playState) {
                switch (playState) {
                    case VideoView.STATE_PREPARED:
                        durationMs = videoView.getDuration();
                        tvTotalTime.setText(MobileUi.formatTime(durationMs));
                        tvTip.setVisibility(View.GONE);
                        break;
                    case VideoView.STATE_PLAYING:
                        tvTip.setVisibility(View.GONE);
                        updatePlayIcon(true);
                        if (speedIndex != 0) {
                            videoView.setSpeed(SPEED_VALUES[speedIndex]);
                        }
                        break;
                    case VideoView.STATE_PAUSED:
                        updatePlayIcon(false);
                        break;
                    case VideoView.STATE_BUFFERING:
                        tvTip.setText("缓冲中…");
                        tvTip.setVisibility(View.VISIBLE);
                        break;
                    case VideoView.STATE_BUFFERED:
                        tvTip.setVisibility(View.GONE);
                        break;
                    case VideoView.STATE_ERROR:
                        tvTip.setText("播放失败，请返回切换线路或站点");
                        tvTip.setVisibility(View.VISIBLE);
                        updatePlayIcon(false);
                        break;
                    case VideoView.STATE_PLAYBACK_COMPLETED:
                        updatePlayIcon(false);
                        onPlayCompleted();
                        break;
                    default:
                        break;
                }
            }
        });
    }

    private void initEpisodes() {
        flagAdapter = new ChipAdapter(ChipAdapter.STYLE_CHIP);
        rvFlags.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        rvFlags.setAdapter(flagAdapter);
        flagAdapter.setOnItemClickListener(new ChipAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                switchFlag(position);
            }
        });

        seriesAdapter = new SeriesAdapter(true);
        rvSeries.setLayoutManager(new GridLayoutManager(this, 4));
        rvSeries.setAdapter(seriesAdapter);
        seriesAdapter.setOnItemClickListener(new SeriesAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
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
    }

    private void switchFlag(int position) {
        if (vodInfo == null || vodInfo.seriesFlags == null || position < 0 || position >= vodInfo.seriesFlags.size()) return;
        String newFlag = vodInfo.seriesFlags.get(position).name;
        if (newFlag == null || newFlag.equals(vodInfo.playFlag)) return;
        String oldEpisodeName = null;
        List<VodInfo.VodSeries> oldList = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (oldList != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < oldList.size()) {
            oldEpisodeName = oldList.get(vodInfo.playIndex).name;
        }
        List<VodInfo.VodSeries> newList = vodInfo.seriesMap.get(newFlag);
        if (newList == null || newList.isEmpty()) return;
        vodInfo.playFlag = newFlag;
        int newIndex = 0;
        if (oldEpisodeName != null) {
            for (int i = 0; i < newList.size(); i++) {
                if (oldEpisodeName.equals(newList.get(i).name)) {
                    newIndex = i;
                    break;
                }
            }
        }
        refreshFlags();
        playEpisode(newIndex);
    }

    private void playEpisode(int index) {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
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
        progressKey = sourceKey + vodInfo.id + vodInfo.playFlag + vodInfo.playIndex + vs.name;
        vodInfo.playNote = vs.name;
        String name = vodInfo.name == null ? "" : vodInfo.name;
        tvPlayerTitle.setText(name + "  " + vs.name);
        refreshSeries();
        PlayerHelper.updateCfg(videoView, buildPlayerCfg());
        if (videoView != null) {
            videoView.clearArtwork();
            videoView.setProgressKey(progressKey);
        }
        durationMs = 0;
        sbProgress.setProgress(0);
        tvCurTime.setText("00:00");
        tvTotalTime.setText("00:00");
        tvTip.setText("正在获取播放地址…");
        tvTip.setVisibility(View.VISIBLE);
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
            if (!cfg.has("pl")) cfg.put("pl", Hawk.get(HawkConfig.PLAY_TYPE, 2));
            if (!cfg.has("pr")) cfg.put("pr", Hawk.get(HawkConfig.PLAY_RENDER, 0));
            if (!cfg.has("ijk")) cfg.put("ijk", Hawk.get(HawkConfig.IJK_CODEC, "硬解码"));
            if (!cfg.has("sc")) cfg.put("sc", Hawk.get(HawkConfig.PLAY_SCALE, 0));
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
        if (parse || jx) {
            String direct = playUrl + url;
            if (DefaultConfig.isVideoFormat(direct)) {
                startPlay(direct, headers);
            } else {
                showTip("该线路需要网页解析，手机端暂未支持，请切换线路或站点");
                MobileUi.toast(this, "该线路需要网页解析，请切换线路");
            }
            return;
        }
        startPlay(playUrl + url, headers);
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

    private void startPlay(String url, HashMap<String, String> headers) {
        if (videoView == null || released) return;
        if (TextUtils.isEmpty(url)) {
            showTip("播放地址为空");
            return;
        }
        currentPlayUrl = url;
        tvTip.setText("缓冲中…");
        tvTip.setVisibility(View.VISIBLE);
        videoView.release();
        videoView.setProgressKey(progressKey);
        if (headers != null && !headers.isEmpty()) {
            videoView.setUrl(url, headers);
        } else {
            videoView.setUrl(url);
        }
        videoView.start();
    }

    private void showTip(String text) {
        if (tvTip == null) return;
        tvTip.setText(text);
        tvTip.setVisibility(View.VISIBLE);
    }

    private void updatePlayIcon(boolean playing) {
        if (ivPlayPause != null) {
            ivPlayPause.setImageResource(playing ? R.drawable.ic_mobile_pause : R.drawable.ic_mobile_play);
        }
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
    }

    private void toggleOrientation() {
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        setRequestedOrientation(landscape
                ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    }

    private void applyOrientation() {
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (playerContainer == null || panelEpisodes == null) return;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) playerContainer.getLayoutParams();
        if (landscape) {
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.weight = 0;
            playerContainer.setLayoutParams(lp);
            panelEpisodes.setVisibility(View.GONE);
            if (tvFullscreen != null) tvFullscreen.setText("退出全屏");
            hideSystemUi();
        } else {
            int width = getResources().getDisplayMetrics().widthPixels;
            lp.height = width * 9 / 16;
            lp.weight = 0;
            playerContainer.setLayoutParams(lp);
            panelEpisodes.setVisibility(View.VISIBLE);
            if (tvFullscreen != null) tvFullscreen.setText("全屏");
            showSystemUi();
        }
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

    private void showSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyOrientation();
    }

    private void saveProgress() {
        if (videoView == null || TextUtils.isEmpty(progressKey)) return;
        try {
            long pos = videoView.getCurrentPosition();
            if (pos > 0) {
                CacheManager.save(MD5.string2MD5(progressKey), pos);
            }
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
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(progressRunnable);
        handler.post(progressRunnable);
        updatePlayIcon(videoView != null && videoView.isPlaying());
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(progressRunnable);
        saveProgress();
        saveHistory();
        if (videoView != null && videoView.isPlaying()) {
            videoView.pause();
        }
    }

    @Override
    public void onBackPressed() {
        saveProgress();
        saveHistory();
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        MediaInfoBridge.clearProvider(mediaProvider);
        released = true;
        handler.removeCallbacksAndMessages(null);
        saveProgress();
        saveHistory();
        if (videoView != null) {
            videoView.release();
        }
        super.onDestroy();
    }
}
