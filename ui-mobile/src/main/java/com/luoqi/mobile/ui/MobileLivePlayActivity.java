package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.PlayerHelper;
import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import xyz.doikki.videoplayer.exo.ExoMediaSourceHelper;
import xyz.doikki.videoplayer.player.VideoView;

/**
 * 手机端直播播放页：全屏播放当前频道，支持换源、上一台/下一台与横竖屏切换。
 */
public class MobileLivePlayActivity extends BaseMobileActivity {
    private static final String EXTRA_GROUP_INDEX = "group_index";
    private static final String EXTRA_CHANNEL_INDEX = "channel_index";

    private MyVideoView videoView;
    private TextView tvChannelName;
    private TextView tvChannelSource;
    private TextView tvLiveTip;
    private TextView tvPlayPause;
    private TextView tvFullscreen;

    private List<LiveChannelItem> channels = new ArrayList<>();
    private int groupIndex;
    private int channelIndex;

    public static Intent createIntent(Context context, int groupIndex, int channelIndex) {
        Intent intent = new Intent(context, MobileLivePlayActivity.class);
        intent.putExtra(EXTRA_GROUP_INDEX, groupIndex);
        intent.putExtra(EXTRA_CHANNEL_INDEX, channelIndex);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_live_play);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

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

        initViews();
        PlayerHelper.updateCfg(videoView);
        videoView.addOnStateChangeListener(new VideoView.SimpleOnStateChangeListener() {
            @Override
            public void onPlayStateChanged(int playState) {
                switch (playState) {
                    case VideoView.STATE_PLAYING:
                        tvLiveTip.setVisibility(View.GONE);
                        tvPlayPause.setText("暂停");
                        break;
                    case VideoView.STATE_PAUSED:
                        tvPlayPause.setText("播放");
                        break;
                    case VideoView.STATE_BUFFERING:
                        tvLiveTip.setText("缓冲中…");
                        tvLiveTip.setVisibility(View.VISIBLE);
                        break;
                    case VideoView.STATE_BUFFERED:
                        tvLiveTip.setVisibility(View.GONE);
                        break;
                    case VideoView.STATE_ERROR:
                        tvLiveTip.setText("播放失败，可尝试换源或切换频道");
                        tvLiveTip.setVisibility(View.VISIBLE);
                        tvPlayPause.setText("播放");
                        break;
                    default:
                        break;
                }
            }
        });
        playChannel();
        hideSystemUi();
    }

    private void initViews() {
        videoView = findViewById(R.id.video_view);
        tvChannelName = findViewById(R.id.tv_channel_name);
        tvChannelSource = findViewById(R.id.tv_channel_source);
        tvLiveTip = findViewById(R.id.tv_live_tip);
        tvPlayPause = findViewById(R.id.tv_play_pause);
        tvFullscreen = findViewById(R.id.tv_fullscreen);
        ((ImageView) findViewById(R.id.iv_back)).setColorFilter(Color.WHITE);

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
        tvPlayPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlay();
            }
        });
        tvFullscreen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
                setRequestedOrientation(landscape
                        ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            }
        });
        updateFullscreenText();
    }

    private void playChannel() {
        if (channels.isEmpty() || channelIndex < 0 || channelIndex >= channels.size()) return;
        LiveChannelItem channel = channels.get(channelIndex);
        String url = channel.getUrl();
        tvChannelName.setText(channel.getChannelName() == null ? "" : channel.getChannelName());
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
        tvPlayPause.setText("暂停");
        videoView.release();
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

    private void updateFullscreenText() {
        if (tvFullscreen == null) return;
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        tvFullscreen.setText(landscape ? "竖屏" : "全屏");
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
            hideSystemUi();
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateFullscreenText();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (videoView != null && videoView.isPlaying()) {
            videoView.pause();
        }
    }

    @Override
    protected void onDestroy() {
        if (videoView != null) {
            videoView.release();
        }
        super.onDestroy();
    }
}
