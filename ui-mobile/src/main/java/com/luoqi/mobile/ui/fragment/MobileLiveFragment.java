package com.luoqi.mobile.ui.fragment;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.ImgUtil;
import com.github.tvbox.osc.util.PlayerHelper;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.github.tvbox.osc.bean.Epginfo;
import com.github.tvbox.osc.event.RefreshEvent;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.LiveChannelAdapter;
import com.luoqi.mobile.adapter.LiveGroupAdapter;
import com.luoqi.mobile.ui.MobileLivePlayActivity;
import com.luoqi.mobile.util.MobileDoubleTapHelper;
import com.luoqi.mobile.util.MobileEpgHelper;
import com.luoqi.mobile.util.MobileFullscreenHost;
import com.luoqi.mobile.util.MobileLiveOverlay;
import com.luoqi.mobile.util.MobilePlaybackRotation;
import com.luoqi.mobile.util.MobileLiveApiHistory;
import com.luoqi.mobile.util.MobileLiveHelper;
import com.luoqi.mobile.util.MobileLiveLogoHelper;
import com.luoqi.mobile.util.MobilePlayerSettingsSheet;
import com.luoqi.mobile.util.MobilePlayerShare;
import com.luoqi.mobile.util.MobilePrefs;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import xyz.doikki.videoplayer.exo.ExoMediaSourceHelper;
import xyz.doikki.videoplayer.player.VideoView;

/**
 * 手机端直播页：顶部内嵌直播预览播放器 + 左侧分组 + 右侧单列频道列表。
 * 直播源加载逻辑对齐 TV 端（含代理直播源二次解析），台标解析对齐 TV 端。
 */
public class MobileLiveFragment extends Fragment implements MobileLiveOverlay.Host {
    private RecyclerView rvGroups;
    private RecyclerView rvChannels;
    private View liveContent;
    private TextView tvStatus;
    private TextView tvGroupName;
    private TextView tvGroupCount;

    // 顶部预览播放器（与直播全屏页共享同一实例，切换全屏不重新加载）
    private MyVideoView previewVideo;
    private VideoView.SimpleOnStateChangeListener previewStateListener;
    private boolean handingToFullscreen = false;
    private MobileFullscreenHost fullscreenHost;
    private MobileLiveOverlay liveOverlay;
    private final MobilePlaybackRotation rotation = new MobilePlaybackRotation();
    private List<Epginfo> currentEpgList = new ArrayList<>();
    private MobileDoubleTapHelper liveDoubleTapHelper;
    private View livePlayerContainer;
    private ImageView ivLiveLogo;
    private TextView tvLiveLogoFallback;
    private TextView tvLiveChannelName;
    private TextView tvLiveProgram;
    private TextView tvLiveSource;
    private TextView tvLivePreviewTip;

    private LiveGroupAdapter groupAdapter;
    private LiveChannelAdapter channelAdapter;
    private final List<LiveChannelGroup> groups = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    /** 频道分组索引（手机端独立存储），与 ApiConfig 的直播源/线路索引严格区分。 */
    private static final String KEY_CHANNEL_GROUP_INDEX = "mobile_live_channel_group_index";

    private int selectedGroup = 0;
    private int selectedChannel = 0;
    private String logoPattern = "";
    private boolean loading = false;
    private boolean loadedOnce = false;
    private int epgRequestSeq = 0;
    private int playPreviewSeq = 0;
    private Runnable pendingPlayPreviewTask;
    private static final int REQUEST_LIVE_PLAYER = 2001;
    /** 当前预览实际播放的 分组:频道:播放地址，用于判断全屏页是否切换了频道/源。 */
    private String playingChannelKey = "";
    /** 从全屏页返回后是否需要按最新频道/源重启预览。 */
    private boolean pendingSelectionSync = false;
    /** 直播地址变更后的即时强制重载控制（避免旧请求/旧缓存回退到旧直播源）。 */
    private int liveLoadSeq = 0;
    private String loadedLiveApiUrl = "";
    private boolean pendingForceLiveReload = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mobile_live, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        liveContent = view.findViewById(R.id.live_content);
        tvStatus = view.findViewById(R.id.tv_status);
        rvGroups = view.findViewById(R.id.rv_groups);
        rvChannels = view.findViewById(R.id.rv_channels);
        tvGroupName = view.findViewById(R.id.tv_group_name);
        tvGroupCount = view.findViewById(R.id.tv_group_count);

        livePlayerContainer = view.findViewById(R.id.live_player_container);
        previewVideo = MobilePlayerShare.getOrCreate(requireContext());
        ivLiveLogo = view.findViewById(R.id.iv_live_logo);
        tvLiveLogoFallback = view.findViewById(R.id.tv_live_logo_fallback);
        tvLiveChannelName = view.findViewById(R.id.tv_live_channel_name);
        tvLiveProgram = view.findViewById(R.id.tv_live_program);
        tvLiveSource = view.findViewById(R.id.tv_live_source);
        tvLivePreviewTip = view.findViewById(R.id.tv_live_preview_tip);
        View fullscreen = view.findViewById(R.id.iv_live_fullscreen);
        if (fullscreen instanceof ImageView) ((ImageView) fullscreen).setColorFilter(Color.WHITE);

        int iconColor = ContextCompat.getColor(requireContext(), R.color.mobile_text_primary);
        View reload = view.findViewById(R.id.tv_live_reload);
        if (reload instanceof ImageView) ((ImageView) reload).setColorFilter(iconColor);
        View liveSettings = view.findViewById(R.id.tv_live_settings);
        if (liveSettings instanceof ImageView) ((ImageView) liveSettings).setColorFilter(iconColor);

        initPreviewPlayer();
        if (livePlayerContainer != null) bindLiveContainerDoubleTap();
        if (fullscreen != null) fullscreen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openLivePlayer();
            }
        });

        groupAdapter = new LiveGroupAdapter();
        rvGroups.setLayoutManager(new LinearLayoutManager(getContext()));
        rvGroups.setAdapter(groupAdapter);
        groupAdapter.setOnItemClickListener(new LiveGroupAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                if (position < 0 || position >= groups.size()) return;
                LiveChannelGroup group = groups.get(position);
                String password = group.getGroupPassword();
                if (!TextUtils.isEmpty(password)) {
                    showPasswordDialog(group, position, password);
                } else {
                    selectGroup(position, true);
                }
            }
        });

        channelAdapter = new LiveChannelAdapter();
        rvChannels.setLayoutManager(new LinearLayoutManager(getContext()));
        rvChannels.setAdapter(channelAdapter);
        channelAdapter.setOnItemClickListener(new LiveChannelAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                selectChannel(position);
            }
        });

        if (reload != null) reload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadLive(true);
            }
        });
        if (liveSettings != null) liveSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLiveSettings();
            }
        });
        View sourceBtn = view.findViewById(R.id.ll_live_source);
        if (sourceBtn != null) sourceBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSourcePicker();
            }
        });
    }

    /** 直播预览容器：双击暂停/播放，单击（延迟确认）进入全屏，二者互不冲突。 */
    private void bindLiveContainerDoubleTap() {
        if (liveDoubleTapHelper == null) {
            liveDoubleTapHelper = new MobileDoubleTapHelper(requireContext(), new MobileDoubleTapHelper.Listener() {
                @Override
                public void onSingleTap() {
                    openLivePlayer();
                }

                @Override
                public void onDoubleTap() {
                    togglePreviewPlay();
                }
            });
        }
        final MobileDoubleTapHelper helper = liveDoubleTapHelper;
        helper.cancelPending();
        livePlayerContainer.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        helper.onDown(ev, true);
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        helper.onMove(ev);
                        return false;
                    case MotionEvent.ACTION_UP:
                        return helper.onUp(ev, true);
                    case MotionEvent.ACTION_CANCEL:
                        helper.cancelPending();
                        return false;
                    default:
                        return false;
                }
            }
        });
    }

    /** 直播预览双击暂停/播放。 */
    private void togglePreviewPlay() {
        if (previewVideo == null || !isAdded() || isHidden()) return;
        try {
            if (previewVideo.isPlaying()) {
                previewVideo.pause();
                showPreviewTip("已暂停 · 双击继续播放");
            } else {
                int state = previewVideo.getCurrentPlayState();
                if (state == VideoView.STATE_PAUSED) {
                    previewVideo.resume();
                    hidePreviewTip();
                } else if (state == VideoView.STATE_IDLE || state == VideoView.STATE_ERROR) {
                    playPreview();
                } else {
                    previewVideo.start();
                    hidePreviewTip();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void initPreviewPlayer() {
        if (previewVideo == null) return;
        try {
            MobilePlayerSettingsSheet.applyLivePlayerCfg(previewVideo);
            // 直播预览同样裁剪铺满 16:9 容器，避免部分直播源四周留黑边
            previewVideo.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(
                    MobilePrefs.getInt(HawkConfig.LIVE_PLAY_SCALE, 0)));
        } catch (Throwable ignored) {
        }
        if (livePlayerContainer instanceof ViewGroup
                && !MobilePlayerShare.OWNER_LIVE_PLAY.equals(MobilePlayerShare.getOwner())) {
            MobilePlayerShare.attach((ViewGroup) livePlayerContainer, previewVideo);
        }
        previewStateListener = new VideoView.SimpleOnStateChangeListener() {
            @Override
            public void onPlayStateChanged(int playState) {
                switch (playState) {
                    case VideoView.STATE_PLAYING:
                    case VideoView.STATE_PREPARED:
                    case VideoView.STATE_BUFFERED:
                        hidePreviewTip();
                        break;
                    case VideoView.STATE_BUFFERING:
                        showPreviewTip("缓冲中…");
                        break;
                    case VideoView.STATE_ERROR:
                        showPreviewTip("播放失败，点击进入全屏换源");
                        break;
                    default:
                        break;
                }
            }
        };
        previewVideo.addOnStateChangeListener(previewStateListener);
    }

    private void openLivePlayer() {
        if (!isAdded()) return;
        List<LiveChannelItem> list = currentChannels();
        if (list == null || list.isEmpty()) {
            MobileUi.toast(getContext(), "暂无可播放频道");
            return;
        }
        if (enterInlineFullscreen()) return;
        int channel = selectedChannel;
        if (channel < 0 || channel >= list.size()) channel = 0;
        boolean share = previewVideo != null
                && MobilePlayerShare.peek() == previewVideo
                && MobilePlayerShare.isTextureRender()
                && !TextUtils.isEmpty(playingChannelKey)
                && MobilePlayerShare.isUsableFor(playingChannelKey);
        if (share) {
            // 把正在播放的直播预览移交给全屏页：不重新取流、不重新缓冲
            MobilePlayerShare.setContentKey(playingChannelKey);
            MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_LIVE_PLAY);
            MobilePlayerShare.setHandingOff(true);
            // 记录当前播放/暂停状态，全屏页按该状态接管，不自动改变
            MobilePlayerShare.setPlayWhenReady(previewVideo.getCurrentPlayState() != VideoView.STATE_PAUSED);
            handingToFullscreen = true;
        } else {
            handingToFullscreen = false;
            MobilePlayerShare.setHandingOff(false);
        }
        List<LiveChannelItem> fullList = currentChannels();
        int sourceIndex = (fullList != null && channel >= 0 && channel < fullList.size()
                && fullList.get(channel) != null) ? fullList.get(channel).getSourceIndex() : -1;
        startActivityForResult(MobileLivePlayActivity.createIntent(
                requireContext(), selectedGroup, channel, sourceIndex, true), REQUEST_LIVE_PLAYER);
        com.luoqi.mobile.util.MobilePlayerAnim.applyFullscreenTransition(getActivity());
    }

    /** 直播单 Activity 内全屏：在当前主页内连续展开直播播放器，不启动独立全屏 Activity。 */
    private boolean enterInlineFullscreen() {
        Activity act = getActivity();
        if (act == null || previewVideo == null || !(livePlayerContainer instanceof ViewGroup)) return false;
        final MobileFullscreenHost host = MobileFullscreenHost.install(act);
        if (host == null) return false;
        fullscreenHost = host;
        MobileFullscreenHost.Callback cb = new MobileFullscreenHost.Callback() {
            @Override
            public void onEntered(android.widget.FrameLayout overlayRoot) {
                Activity a = getActivity();
                if (!isAdded() || a == null || a.isFinishing()) return;
                liveOverlay = new MobileLiveOverlay(a, host, MobileLiveFragment.this);
                liveOverlay.onEntered();
            }

            @Override
            public void onExitStart() {
                if (liveOverlay != null) {
                    liveOverlay.destroy();
                    liveOverlay = null;
                }
            }

            @Override
            public void onRestored() {
                // 直播预览不绑定画面手势，退出全屏后保持无触摸监听即可
            }

            @Override
            public void onRestoreState() {
                if (!isAdded()) return;
                if (liveOverlay != null) liveOverlay.restoreAfterResume();
            }
        };
        host.enter(livePlayerContainer, previewVideo, null, cb);
        rotation.enterFullscreen(true);
        return true;
    }

    /** 返回键优先关闭直播全屏右侧抽屉。 */
    public boolean handleBackPressed() {
        return liveOverlay != null && liveOverlay.onBackPressed();
    }

    /** 由宿主 Activity 在 onConfigurationChanged 中转发，实现旋转手机自动进出全屏。 */
    public void handleRotation(int orientation) {
        boolean full = fullscreenHost != null && fullscreenHost.isFullscreen();
        boolean landscape = orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        MobilePlaybackRotation.Action action = rotation.onTilt(
                MobilePlaybackRotation.tiltFromOrientation(orientation),
                full, previewVideo != null && previewVideo.isPlaying(), true);
        if (action == MobilePlaybackRotation.Action.COLLAPSE && liveOverlay != null) {
            rotation.leaveFullscreen(landscape);
            liveOverlay.exitFullscreen();
        } else if (action == MobilePlaybackRotation.Action.EXPAND && !full
                && previewVideo != null && previewVideo.isPlaying()) {
            enterInlineFullscreen();
        }
    }

    @Override
    public Activity activity() {
        return getActivity();
    }

    @Override
    public MyVideoView videoView() {
        return previewVideo;
    }

    @Override
    public void togglePlay() {
        togglePreviewPlay();
    }

    @Override
    public List<LiveChannelGroup> groups() {
        return groups;
    }

    @Override
    public int selectedGroup() {
        return selectedGroup;
    }

    @Override
    public int selectedChannel() {
        return selectedChannel;
    }

    @Override
    public void selectGroup(int index) {
        selectGroup(index, true);
    }

    @Override
    public List<Epginfo> currentEpg() {
        return currentEpgList;
    }

    @Override
    public String logoPattern() {
        return logoPattern;
    }

    @Override
    public String currentChannelName() {
        LiveChannelItem item = currentChannel();
        return item == null ? "" : item.getChannelName();
    }

    @Override
    public void onExitFullscreen() {
        android.content.res.Configuration cfg = getResources().getConfiguration();
        rotation.leaveFullscreen(cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_LIVE_PLAYER) return;
        if (resultCode == Activity.RESULT_OK && data != null) {
            int g = data.getIntExtra(MobileLivePlayActivity.RESULT_GROUP_INDEX, selectedGroup);
            int c = data.getIntExtra(MobileLivePlayActivity.RESULT_CHANNEL_INDEX, selectedChannel);
            int s = data.getIntExtra(MobileLivePlayActivity.RESULT_SOURCE_INDEX, -1);
            applyExternalSelection(g, c, s);
        } else {
            pendingSelectionSync = false;
        }
    }

    /** 同步全屏播放页切换后的分组 / 频道 / 播放源到直播页预览。 */
    private void applyExternalSelection(int group, int channel, int sourceIndex) {
        if (group < 0 || group >= groups.size()) return;
        LiveChannelGroup targetGroup = groups.get(group);
        List<LiveChannelItem> list = targetGroup.getLiveChannels();
        if (list == null || list.isEmpty()) return;
        if (channel < 0 || channel >= list.size()) channel = 0;
        boolean changed = group != selectedGroup || channel != selectedChannel;
        selectedGroup = group;
        selectedChannel = channel;
        LiveChannelItem target = list.get(channel);
        if (sourceIndex >= 0 && target != null && target.getSourceNum() > 0) {
            target.setSourceIndex(Math.max(0, Math.min(sourceIndex, target.getSourceNum() - 1)));
        }
        if (changed) {
            if (groupAdapter != null) groupAdapter.setSelectedIndex(selectedGroup);
            logoPattern = MobileLiveLogoHelper.readLogoPattern();
            if (channelAdapter != null) {
                channelAdapter.setLogoPattern(logoPattern);
                channelAdapter.setData(list);
                channelAdapter.setSelectedIndex(selectedChannel);
            }
            if (tvGroupName != null) {
                tvGroupName.setText(TextUtils.isEmpty(targetGroup.getGroupName()) ? "直播分组" : targetGroup.getGroupName());
            }
            if (tvGroupCount != null) {
                tvGroupCount.setText(list.size() + "个频道");
            }
            // 频道分组索引与直播源/线路索引是两个概念：此处仅记忆频道分组，不能写入 ApiConfig
            Hawk.put(KEY_CHANNEL_GROUP_INDEX, selectedGroup);
        }
        String targetKey = selectedGroup + ":" + selectedChannel + ":"
                + (target == null || target.getUrl() == null ? "" : target.getUrl());
        // 全屏页正在播放的正是当前选中的频道/源（共享播放器内容一致）：返回时直接接管该播放器，无需重新取流；
        // 仅当全屏页切换到了其他频道/源时才重启预览
        boolean sameAsShared = previewVideo != null
                && MobilePlayerShare.peek() == previewVideo
                && MobilePlayerShare.isTextureRender()
                && MobilePlayerShare.OWNER_LIVE.equals(MobilePlayerShare.getOwner())
                && MobilePlayerShare.isUsableFor(targetKey);
        if (sameAsShared) {
            playingChannelKey = targetKey;
            pendingSelectionSync = false;
        } else {
            pendingSelectionSync = !targetKey.equals(playingChannelKey);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        if (!EventBus.getDefault().isRegistered(this)) {
            EventBus.getDefault().register(this);
        }
    }

    @Override
    public void onStop() {
        if (EventBus.getDefault().isRegistered(this)) {
            EventBus.getDefault().unregister(this);
        }
        super.onStop();
    }

    /** 直播地址在设置页或直播设置中变更后，立即强制重载，无需重启 App。 */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onLiveApiUrlChanged(RefreshEvent event) {
        if (event == null || event.type != RefreshEvent.TYPE_LIVE_API_URL_CHANGE) return;
        loadedLiveApiUrl = "";
        loadedOnce = false;
        pendingForceLiveReload = true;
        if (isAdded() && !isHidden() && getView() != null) {
            pendingForceLiveReload = false;
            loadLive(true);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (previewVideo != null && previewStateListener != null) {
            previewVideo.removeOnStateChangeListener(previewStateListener);
            previewVideo.addOnStateChangeListener(previewStateListener);
            previewVideo.setClickable(false);
            previewVideo.setOnClickListener(null);
            previewVideo.setOnTouchListener(null);
        }
        Activity act = getActivity();
        if (fullscreenHost != null && fullscreenHost.isFullscreen()) {
            // 系统锁屏解锁后仍在直播全屏：只恢复全屏宿主状态，不重载直播源、不重启预览
            fullscreenHost.restoreAfterResume(act);
            handingToFullscreen = false;
            return;
        }
        boolean urlChanged = !TextUtils.equals(MobileLiveApiHistory.currentUrl(), loadedLiveApiUrl);
        boolean forceReload = pendingForceLiveReload || urlChanged;
        pendingForceLiveReload = false;
        if (!loadedOnce || forceReload
                || ApiConfig.get().shouldReloadLiveConfig()
                || !MobileLiveHelper.hasUsableGroups(ApiConfig.get().getChannelGroupList())) {
            loadLive(forceReload);
        } else if (pendingSelectionSync) {
            pendingSelectionSync = false;
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (isAdded() && !isHidden()) playPreview();
                }
            });
        } else if (!tryAdoptSharedPlayer()) {
            resumePreview();
        }
        handingToFullscreen = false;
    }

    @Override
    public void onPause() {
        super.onPause();
        if (liveDoubleTapHelper != null) liveDoubleTapHelper.cancelPending();
        if (previewVideo != null && previewStateListener != null) {
            previewVideo.removeOnStateChangeListener(previewStateListener);
        }
        boolean screenOff = isScreenLockedOrOff();
        // 系统锁屏/熄屏时直播全屏也必须暂停播放
        if (screenOff || (!handingToFullscreen && !(fullscreenHost != null && fullscreenHost.isFullscreen()))) {
            pausePreview();
        }
    }

    @Override
    public void onDestroyView() {
        playPreviewSeq++;
        if (pendingPlayPreviewTask != null) {
            mainHandler.removeCallbacks(pendingPlayPreviewTask);
            pendingPlayPreviewTask = null;
        }
        if (liveOverlay != null) {
            liveOverlay.destroy();
            liveOverlay = null;
        }
        if (fullscreenHost != null) {
            fullscreenHost.abort();
            fullscreenHost = null;
        }
        rotation.reset();
        if (liveDoubleTapHelper != null) liveDoubleTapHelper.cancelPending();
        releasePreview();
        super.onDestroyView();
    }

    /** 从直播全屏页返回且未切换频道/源时，直接接管共享播放器继续播放，避免重新加载。 */
    private boolean tryAdoptSharedPlayer() {
        if (previewVideo == null || !(livePlayerContainer instanceof ViewGroup)) return false;
        if (previewVideo.getParent() == livePlayerContainer) return false;
        if (!MobilePlayerShare.isTextureRender()) return false;
        if (MobilePlayerShare.peek() != previewVideo) return false;
        if (!MobilePlayerShare.OWNER_LIVE.equals(MobilePlayerShare.getOwner())) return false;
        String sharedKey = MobilePlayerShare.getContentKey();
        if (TextUtils.isEmpty(sharedKey)) return false;
        if (!TextUtils.isEmpty(playingChannelKey) && !playingChannelKey.equals(sharedKey)) return false;
        if (!MobilePlayerShare.isUsableFor(sharedKey)) return false;
        if (TextUtils.isEmpty(playingChannelKey)) playingChannelKey = sharedKey;
        MobilePlayerShare.attach((ViewGroup) livePlayerContainer, previewVideo);
        MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_LIVE);
        MobilePlayerShare.setHandingOff(false);
        hidePreviewTip();
        // 严格沿用全屏页退出时的播放/暂停状态，不自动起播暂停中的直播
        boolean playWhenReady = MobilePlayerShare.isPlayWhenReady();
        try {
            int state = previewVideo.getCurrentPlayState();
            if (playWhenReady) {
                if (state == VideoView.STATE_PAUSED) {
                    previewVideo.resume();
                } else if (state == VideoView.STATE_PREPARED || state == VideoView.STATE_BUFFERING
                        || state == VideoView.STATE_BUFFERED) {
                    previewVideo.start();
                }
            } else if (previewVideo.isPlaying()) {
                previewVideo.pause();
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) {
            boolean urlChanged = !TextUtils.equals(MobileLiveApiHistory.currentUrl(), loadedLiveApiUrl);
            boolean forceReload = pendingForceLiveReload || urlChanged;
            pendingForceLiveReload = false;
            if (!loadedOnce || forceReload
                    || ApiConfig.get().shouldReloadLiveConfig()
                    || !MobileLiveHelper.hasUsableGroups(ApiConfig.get().getChannelGroupList())) {
                loadLive(forceReload);
            } else if (pendingSelectionSync) {
                pendingSelectionSync = false;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isAdded() && !isHidden()) playPreview();
                    }
                });
            } else if (!tryAdoptSharedPlayer()) {
                resumePreview();
            }
        } else {
            pausePreview();
        }
    }

    private void loadLive(boolean force) {
        final int seq = ++liveLoadSeq;
        // 地址变化时允许打断仍在进行的旧加载，避免旧回调覆盖新地址结果
        if (force) loading = false;
        if (loading) return;
        List<LiveChannelGroup> existing = ApiConfig.get().getChannelGroupList();
        if (!force && loadedOnce && MobileLiveHelper.hasUsableGroups(existing)
                && !ApiConfig.get().shouldReloadLiveConfig()) {
            bindGroups(existing);
            return;
        }
        loading = true;
        showStatus(force ? "正在加载新的直播地址…" : (loadedOnce ? "正在刷新直播源…" : "正在加载直播源…"));
        MobileLiveHelper.load(!force, new MobileLiveHelper.Callback() {
            @Override
            public void onSuccess(final List<LiveChannelGroup> list) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != liveLoadSeq) return;
                        loading = false;
                        if (!isAdded() || getView() == null) return;
                        loadedLiveApiUrl = MobileLiveApiHistory.currentUrl();
                        bindGroups(list);
                    }
                });
            }

            @Override
            public void onError(final String msg) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != liveLoadSeq) return;
                        loading = false;
                        if (!isAdded() || getView() == null) return;
                        List<LiveChannelGroup> list = ApiConfig.get().getChannelGroupList();
                        // 强制重载失败时不再回退显示旧地址的分组，避免误以为新地址未生效
                        if (!force && MobileLiveHelper.hasUsableGroups(list)) {
                            loadedLiveApiUrl = MobileLiveApiHistory.currentUrl();
                            bindGroups(list);
                        } else {
                            loadedOnce = false;
                            loadedLiveApiUrl = "";
                            showStatus("直播源加载失败：" + (TextUtils.isEmpty(msg) ? "未知错误" : msg)
                                    + "\n请检查设置中的直播接口地址后点击右上角刷新");
                        }
                    }
                });
            }
        });
    }

    private void bindGroups(List<LiveChannelGroup> list) {
        groups.clear();
        if (list != null) groups.addAll(list);
        if (groups.isEmpty()) {
            loadedOnce = false;
            showStatus("暂无直播源，请在「设置」中填写直播接口地址");
            return;
        }
        loadedOnce = true;
        int saved = MobilePrefs.getInt(KEY_CHANNEL_GROUP_INDEX, 0);
        if (saved < 0 || saved >= groups.size()) saved = 0;
        groupAdapter.setData(groups, saved);
        hideStatus();
        selectGroup(saved, false);
    }

    private void selectGroup(int index, boolean save) {
        if (index < 0 || index >= groups.size()) return;
        selectedGroup = index;
        groupAdapter.setSelectedIndex(index);
        LiveChannelGroup group = groups.get(index);
        List<LiveChannelItem> channels = group.getLiveChannels();
        logoPattern = MobileLiveLogoHelper.readLogoPattern();
        channelAdapter.setLogoPattern(logoPattern);
        channelAdapter.setData(channels);
        selectedChannel = 0;
        channelAdapter.setSelectedIndex(selectedChannel);
        if (tvGroupName != null) {
            tvGroupName.setText(TextUtils.isEmpty(group.getGroupName()) ? "直播分组" : group.getGroupName());
        }
        if (tvGroupCount != null) {
            int count = channels == null ? 0 : channels.size();
            tvGroupCount.setText(count + "个频道");
        }
        if (save) {
            Hawk.put(KEY_CHANNEL_GROUP_INDEX, index);
        }
        playPreview();
    }

    @Override
    public void selectChannel(int position) {
        List<LiveChannelItem> list = currentChannels();
        if (list == null || position < 0 || position >= list.size()) return;
        selectedChannel = position;
        channelAdapter.setSelectedIndex(position);
        playPreview();
    }

    private List<LiveChannelItem> currentChannels() {
        if (selectedGroup < 0 || selectedGroup >= groups.size()) return null;
        return groups.get(selectedGroup).getLiveChannels();
    }

    private LiveChannelItem currentChannel() {
        List<LiveChannelItem> list = currentChannels();
        if (list == null || list.isEmpty()) return null;
        if (selectedChannel < 0 || selectedChannel >= list.size()) selectedChannel = 0;
        return list.get(selectedChannel);
    }

    private void playPreview() {
        if (previewVideo == null || !isAdded()) return;
        LiveChannelItem channel = currentChannel();
        if (channel == null) return;
        updatePreviewOverlay(channel);
        String url = channel.getUrl();
        if (TextUtils.isEmpty(url)) {
            playingChannelKey = "";
            showPreviewTip("该频道暂无播放地址");
            try {
                previewVideo.release();
            } catch (Throwable ignored) {
            }
            return;
        }
        if (isHidden() || !isResumed()) return;
        playingChannelKey = selectedGroup + ":" + selectedChannel + ":" + url;
        showPreviewTip("加载中…");
        final int seq = ++playPreviewSeq;
        if (pendingPlayPreviewTask != null) mainHandler.removeCallbacks(pendingPlayPreviewTask);
        final MyVideoView video = previewVideo;
        final HashMap<String, String> headers = buildHeaders(channel);
        try {
            // 单 Activity 内全屏时播放器已被搬到全屏覆盖层，不能再 attach 回首页预览容器，
            // 否则画面比例会恢复为预览尺寸并露出主页底部导航；仅非全屏预览才归位。
            boolean inlineFullscreen = fullscreenHost != null && fullscreenHost.isFullscreen();
            if (!inlineFullscreen && livePlayerContainer instanceof ViewGroup) {
                MobilePlayerShare.attach((ViewGroup) livePlayerContainer, previewVideo);
            }
            MobilePlayerShare.setContentKey(playingChannelKey);
            MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_LIVE);
            previewVideo.release();
            if (inlineFullscreen) {
                MobilePlayerSettingsSheet.applyLivePlayerCfg(previewVideo);
                previewVideo.setScreenScaleType(MobilePlayerSettingsSheet.playerScale(
                        MobilePrefs.getInt(HawkConfig.LIVE_PLAY_SCALE, 0)));
            }
            // 旧渲染 Surface / 解码器释放需要一拍，立即 setUrl+start 偶发有声音但画面黑屏或长时间卡住
            pendingPlayPreviewTask = new Runnable() {
                @Override
                public void run() {
                    if (seq != playPreviewSeq || !isAdded() || isHidden() || video != previewVideo) return;
                    try {
                        if (headers != null && !headers.isEmpty()) {
                            video.setUrl(url, headers);
                        } else {
                            video.setUrl(url);
                        }
                        video.start();
                    } catch (Throwable ignored) {
                        showPreviewTip("播放失败，点击进入全屏换源");
                    }
                }
            };
            mainHandler.postDelayed(pendingPlayPreviewTask, 60L);
        } catch (Throwable t) {
            showPreviewTip("播放失败，点击进入全屏换源");
        }
    }

    private void resumePreview() {
        if (previewVideo == null || !isAdded() || isHidden()) return;
        LiveChannelItem channel = currentChannel();
        if (channel == null) return;
        int state = previewVideo.getCurrentPlayState();
        if (state == VideoView.STATE_PAUSED) {
            try {
                previewVideo.resume();
            } catch (Throwable ignored) {
            }
        } else if (state == VideoView.STATE_IDLE || state == VideoView.STATE_ERROR) {
            playPreview();
        }
    }

    private boolean isScreenLockedOrOff() {
        android.content.Context ctx = getContext();
        if (ctx == null) return false;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) ctx.getSystemService(
                    android.content.Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return true;
        } catch (Throwable ignored) {
        }
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) ctx.getSystemService(
                    android.content.Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) return true;
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void pausePreview() {
        if (previewVideo == null) return;
        try {
            if (previewVideo.isPlaying()) previewVideo.pause();
        } catch (Throwable ignored) {
        }
    }

    private void releasePreview() {
        if (previewVideo == null) return;
        if (previewStateListener != null) {
            try {
                previewVideo.removeOnStateChangeListener(previewStateListener);
            } catch (Throwable ignored) {
            }
        }
        boolean handed = (handingToFullscreen || MobilePlayerShare.isHandingOff())
                && MobilePlayerShare.OWNER_LIVE_PLAY.equals(MobilePlayerShare.getOwner());
        if (!handed && MobilePlayerShare.peek() == previewVideo) {
            MobilePlayerShare.detach(previewVideo);
            MobilePlayerShare.release();
        }
        previewVideo = null;
    }

    private HashMap<String, String> buildHeaders(LiveChannelItem channel) {
        HashMap<String, String> header = new HashMap<>();
        HashMap<String, String> web = Hawk.get(HawkConfig.LIVE_WEB_HEADER);
        if (web != null) {
            header.putAll(web);
        }
        if (channel.getHeaders() != null) {
            header.putAll(channel.getHeaders());
        }
        if (!TextUtils.isEmpty(channel.getChannelFormat())) {
            header.put(ExoMediaSourceHelper.HEADER_FORMAT, channel.getChannelFormat());
        }
        return header.isEmpty() ? null : header;
    }

    private void updatePreviewOverlay(LiveChannelItem channel) {
        if (channel == null) return;
        String name = channel.getChannelName() == null ? "" : channel.getChannelName();
        if (tvLiveChannelName != null) tvLiveChannelName.setText(name);
        // 右侧显示当前频道源名称（多源时随源切换变化，单源时显示线路名）
        if (tvLiveSource != null) {
            String sourceName = currentChannelSourceLabel(channel);
            tvLiveSource.setText(TextUtils.isEmpty(sourceName) ? "直播源" : sourceName);
        }
        // 中间显示当前节目名称（EPG 当前时段匹配）
        fetchCurrentProgram(name);
        if (ivLiveLogo != null && tvLiveLogoFallback != null) {
            String logo = MobileLiveLogoHelper.resolveLogo(channel, logoPattern);
            if (TextUtils.isEmpty(logo)) {
                ivLiveLogo.setImageDrawable(null);
                ivLiveLogo.setVisibility(View.INVISIBLE);
                tvLiveLogoFallback.setVisibility(View.VISIBLE);
                tvLiveLogoFallback.setText(MobileLiveLogoHelper.fallbackText(channel));
            } else {
                tvLiveLogoFallback.setVisibility(View.GONE);
                ivLiveLogo.setVisibility(View.VISIBLE);
                int radius = MobileUi.dp(requireContext(), 4);
                ImgUtil.load(MobileUi.safeUrl(logo), ivLiveLogo, radius, 0, 0, name, ImageView.ScaleType.FIT_CENTER);
            }
        }
    }

    /** 当前频道源显示名：频道多源时显示所选源名，否则回退为线路名。 */
    private String currentChannelSourceLabel(LiveChannelItem channel) {
        if (channel != null && channel.getSourceNum() > 1) {
            ArrayList<String> names = channel.getChannelSourceNames();
            int idx = Math.max(0, Math.min(channel.getSourceIndex(), channel.getSourceNum() - 1));
            String name = names != null && idx < names.size() ? names.get(idx) : "";
            if (!TextUtils.isEmpty(name)) return name;
            return "源" + (idx + 1);
        }
        return currentSourceName();
    }

    /** 当前直播源显示名（来自 LIVE_GROUP_LIST 的 name，缺省为「线路N」）。 */
    private String currentSourceName() {
        JsonArray sources = readLiveSources();
        int current = ApiConfig.getLiveGroupIndex();
        if (sources != null && current >= 0 && current < sources.size()) {
            try {
                JsonObject obj = sources.get(current).getAsJsonObject();
                if (obj.has("name") && !obj.get("name").isJsonNull()) {
                    String n = obj.get("name").getAsString();
                    if (!TextUtils.isEmpty(n)) return n.trim();
                }
            } catch (Throwable ignored) {
            }
            return "线路" + (current + 1);
        }
        return "";
    }

    /** 通过 EPG 获取当前时段正在播出的节目名称。 */
    private void fetchCurrentProgram(final String channelName) {
        final int seq = ++epgRequestSeq;
        if (tvLiveProgram != null) tvLiveProgram.setText("");
        if (TextUtils.isEmpty(channelName)) return;
        MobileEpgHelper.fetch(channelName, new Date(), new MobileEpgHelper.Callback() {
            @Override
            public void onResult(List<Epginfo> list) {
                if (seq != epgRequestSeq || !isAdded()) return;
                currentEpgList = list == null ? new ArrayList<Epginfo>() : list;
                String program = matchCurrentEpg(list);
                if (tvLiveProgram != null) {
                    tvLiveProgram.setText(TextUtils.isEmpty(program) ? "暂无节目预告" : program);
                }
            }
        });
    }

    private String matchCurrentEpg(List<Epginfo> list) {
        if (list == null || list.isEmpty()) return "";
        long now = System.currentTimeMillis();
        for (Epginfo info : list) {
            if (info == null || TextUtils.isEmpty(info.title)) continue;
            if (info.startdateTime != null && info.enddateTime != null
                    && now >= info.startdateTime.getTime() && now < info.enddateTime.getTime()) {
                return info.title;
            }
        }
        // 若时间字段无法匹配（部分接口只给 HH:mm），退化为按 datestart/dateend 比较
        int hhmm = Integer.parseInt(new SimpleDateFormat("HHmm", Locale.getDefault()).format(new Date()));
        for (Epginfo info : list) {
            if (info == null || TextUtils.isEmpty(info.title)) continue;
            if (info.datestart > 0 && info.dateend > 0 && hhmm >= info.datestart && hhmm < info.dateend) {
                return info.title;
            }
        }
        return "";
    }

    /** 顶部「换源」点击：切换当前频道下的不同直播源（直播流地址），不切换直播线路。 */
    @Override
    public void showSourcePicker() {
        if (getContext() == null) return;
        final Context ctx = requireContext();
        final LiveChannelItem channel = currentChannel();
        if (channel == null || channel.getSourceNum() <= 1) {
            MobileUi.toast(ctx, "当前频道暂无其他播放源");
            return;
        }
        int num = channel.getSourceNum();
        ArrayList<String> sourceNames = channel.getChannelSourceNames();
        final List<String> names = new ArrayList<>();
        for (int i = 0; i < num; i++) {
            String name = sourceNames != null && i < sourceNames.size() ? sourceNames.get(i) : "";
            if (TextUtils.isEmpty(name)) name = "源" + (i + 1);
            names.add(name);
        }
        int checked = Math.max(0, Math.min(channel.getSourceIndex(), num - 1));
        final MobileUi.OnChoice onChoice = new MobileUi.OnChoice() {
            @Override
            public void onChoice(int which) {
                LiveChannelItem current = currentChannel();
                if (current == null || which < 0 || which >= current.getSourceNum()) return;
                if (which == current.getSourceIndex()) return;
                current.setSourceIndex(which);
                playingChannelKey = "";
                MobileUi.toast(ctx, "已切换到 " + names.get(which));
                // 全屏中 playPreview 走全屏分支：播放器留在全屏容器内原地换流，不退出全屏
                playPreview();
            }
        };
        // 单 Activity 内全屏时使用右侧抽屉，避免底部弹层遮挡横屏画面
        if (fullscreenHost != null && fullscreenHost.isFullscreen() && liveOverlay != null) {
            liveOverlay.showSourcePicker(names, checked, onChoice);
        } else {
            MobileUi.singleChoice(ctx, "切换频道播放源", names, checked, onChoice);
        }
    }

    private void showPreviewTip(String text) {
        if (tvLivePreviewTip == null) return;
        tvLivePreviewTip.setText(text);
        tvLivePreviewTip.setVisibility(View.VISIBLE);
    }

    private void hidePreviewTip() {
        if (tvLivePreviewTip == null) return;
        tvLivePreviewTip.setVisibility(View.GONE);
    }

    /** 直播设置底部弹层：直播源切换 + 播放偏好（与播放页共用同一批 Hawk 键）。 */
    @Override
    public void showLiveSettings() {
        if (getContext() == null) return;
        final Context ctx = requireContext();
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.mobile_bg_sheet_top);
        root.setPadding(0, 0, 0, MobileUi.dp(ctx, 18));

        View handle = new View(ctx);
        handle.setBackgroundResource(R.drawable.mobile_bg_sheet_handle);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(MobileUi.dp(ctx, 36), MobileUi.dp(ctx, 4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = MobileUi.dp(ctx, 8);
        root.addView(handle, hp);

        TextView title = new TextView(ctx);
        title.setText("直播设置");
        title.setTextColor(color(ctx, R.color.mobile_sheet_text_primary));
        title.setTextSize(17);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(MobileUi.dp(ctx, 16), MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 16), MobileUi.dp(ctx, 4));
        root.addView(title);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(MobileUi.dp(ctx, 16), 0, MobileUi.dp(ctx, 16), 0);
        scroll.addView(content);

        final AlertDialog[] dialogRef = new AlertDialog[1];

        // 直播地址历史：切换/删除此前配置过的直播接口地址
        LinearLayout historyRow = new LinearLayout(ctx);
        historyRow.setOrientation(LinearLayout.HORIZONTAL);
        historyRow.setGravity(Gravity.CENTER_VERTICAL);
        historyRow.setBackgroundResource(R.drawable.mobile_bg_sheet_item);
        historyRow.setPadding(MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 10),
                MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 10));
        LinearLayout.LayoutParams historyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        historyLp.topMargin = MobileUi.dp(ctx, 8);
        historyRow.setLayoutParams(historyLp);

        TextView historyLabel = new TextView(ctx);
        historyLabel.setText("直播地址历史");
        historyLabel.setTextColor(color(ctx, R.color.mobile_sheet_text_primary));
        historyLabel.setTextSize(14);
        historyRow.addView(historyLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView historyHint = new TextView(ctx);
        historyHint.setText("切换/删除");
        historyHint.setTextColor(color(ctx, R.color.mobile_primary));
        historyHint.setTextSize(12);
        historyRow.addView(historyHint);
        historyRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                MobileLiveApiHistory.show(ctx, null);
            }
        });
        content.addView(historyRow);

        // 直播线路切换（多线路配置）：与频道换源区分，此处切换的是直播接口/线路
        final JsonArray liveSources = readLiveSources();
        if (liveSources != null && liveSources.size() > 0) {
            content.addView(sectionTitle(ctx, "直播线路"));
            int current = ApiConfig.getLiveGroupIndex();
            for (int i = 0; i < liveSources.size(); i++) {
                String name = "线路" + (i + 1);
                try {
                    JsonObject obj = liveSources.get(i).getAsJsonObject();
                    if (obj.has("name") && !obj.get("name").isJsonNull()) {
                        name = obj.get("name").getAsString();
                    }
                } catch (Throwable ignored) {
                }
                final int position = i;
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(R.drawable.mobile_bg_sheet_item);
                row.setPadding(MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 12));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rp.topMargin = MobileUi.dp(ctx, 8);
                row.setLayoutParams(rp);

                TextView nameView = new TextView(ctx);
                nameView.setText(name);
                nameView.setTextColor(color(ctx, R.color.mobile_sheet_text_primary));
                nameView.setTextSize(14);
                nameView.setSingleLine(true);
                nameView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(nameView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

                TextView tag = new TextView(ctx);
                boolean selected = position == current;
                tag.setText(selected ? "当前" : "切换");
                tag.setTextColor(color(ctx, selected ? R.color.mobile_primary : R.color.mobile_sheet_text_sub));
                tag.setTextSize(12);
                row.addView(tag);

                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (dialogRef[0] != null) dialogRef[0].dismiss();
                        switchLiveSource(position, liveSources);
                    }
                });
                content.addView(row);
            }
        }

        content.addView(sectionTitle(ctx, "偏好设置"));
        addSwitchRow(content, ctx, "显示时间", HawkConfig.LIVE_SHOW_TIME, false);
        addSwitchRow(content, ctx, "显示网速", HawkConfig.LIVE_SHOW_NET_SPEED, false);
        addSwitchRow(content, ctx, "显示分辨率", HawkConfig.LIVE_SHOW_RESOLUTION, false);

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final AlertDialog dialog = MobileUi.bottomSheet(ctx, root);
        dialogRef[0] = dialog;
    }

    private TextView sectionTitle(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(color(ctx, R.color.mobile_sheet_text_sub));
        tv.setTextSize(12);
        tv.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = MobileUi.dp(ctx, 14);
        lp.bottomMargin = MobileUi.dp(ctx, 2);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void addSwitchRow(LinearLayout parent, Context ctx, String title, final String key, boolean def) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.mobile_bg_sheet_item);
        row.setPadding(MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 8), MobileUi.dp(ctx, 12), MobileUi.dp(ctx, 8));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = MobileUi.dp(ctx, 8);
        row.setLayoutParams(rp);

        TextView label = new TextView(ctx);
        label.setText(title);
        label.setTextColor(color(ctx, R.color.mobile_sheet_text_primary));
        label.setTextSize(14);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        final Switch sw = new Switch(ctx);
        sw.setChecked(MobilePrefs.getBool(key, def));
        sw.setThumbResource(R.drawable.setting_switch_thumb);
        sw.setTrackResource(R.drawable.setting_switch_track);
        sw.setClickable(false);
        sw.setFocusable(false);
        row.addView(sw);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !sw.isChecked();
                sw.setChecked(next);
                Hawk.put(key, next);
            }
        });
        parent.addView(row);
    }

    private JsonArray readLiveSources() {
        try {
            Object value = Hawk.get(HawkConfig.LIVE_GROUP_LIST, new JsonArray());
            if (value instanceof JsonArray) return (JsonArray) value;
            if (value instanceof String && !TextUtils.isEmpty((String) value)) {
                return com.google.gson.JsonParser.parseString((String) value).getAsJsonArray();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void switchLiveSource(int position, JsonArray liveSources) {
        if (liveSources == null || position < 0 || position >= liveSources.size()) return;
        if (position == ApiConfig.getLiveGroupIndex()) {
            MobileUi.toast(getContext(), "当前已是该直播源");
            return;
        }
        try {
            JsonObject obj = liveSources.get(position).getAsJsonObject();
            ApiConfig.setLiveGroupIndex(position);
            ApiConfig.get().loadLiveApi(obj);
            loading = true;
            loadedOnce = false;
            showStatus("正在加载直播源…");
            MobileLiveHelper.resolveLoadedGroups(new MobileLiveHelper.Callback() {
                @Override
                public void onSuccess(final List<LiveChannelGroup> list) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            loading = false;
                            if (!isAdded() || getView() == null) return;
                            bindGroups(list);
                        }
                    });
                }

                @Override
                public void onError(final String msg) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            loading = false;
                            if (!isAdded() || getView() == null) return;
                            List<LiveChannelGroup> list = ApiConfig.get().getChannelGroupList();
                            if (MobileLiveHelper.hasUsableGroups(list)) {
                                bindGroups(list);
                            } else {
                                showStatus("直播源加载失败：" + (TextUtils.isEmpty(msg) ? "未知错误" : msg));
                            }
                        }
                    });
                }
            });
        } catch (Throwable t) {
            MobileUi.toast(getContext(), "切换直播源失败");
        }
    }

    private int color(Context ctx, int resId) {
        return ContextCompat.getColor(ctx, resId);
    }

    private void showPasswordDialog(final LiveChannelGroup group, final int position, final String password) {
        final EditText editText = new EditText(requireContext());
        editText.setHint("请输入分组密码");
        editText.setSingleLine(true);
        new AlertDialog.Builder(requireContext())
                .setTitle(group.getGroupName())
                .setView(editText)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String input = editText.getText().toString().trim();
                        if (password.equals(input)) {
                            selectGroup(position, true);
                        } else {
                            MobileUi.toast(getContext(), "密码错误");
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showStatus(String text) {
        if (tvStatus == null) return;
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
        if (liveContent != null) liveContent.setVisibility(View.GONE);
    }

    private void hideStatus() {
        if (tvStatus == null) return;
        tvStatus.setVisibility(View.GONE);
        if (liveContent != null) liveContent.setVisibility(View.VISIBLE);
    }
}
