package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.catvod.crawler.Spider;
import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.bean.AbsXml;
import com.github.tvbox.osc.bean.Movie;
import com.github.tvbox.osc.bean.ParseBean;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.dlna.DLNACastManager;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.ImgUtil;
import com.github.tvbox.osc.util.MD5;
import com.github.tvbox.osc.util.PlayerHelper;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.ChipAdapter;
import com.luoqi.mobile.adapter.QuickSearchAdapter;
import com.luoqi.mobile.adapter.SeriesAdapter;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobileDanmuController;
import com.luoqi.mobile.util.MobileDanmuSettingsDialog;
import com.luoqi.mobile.util.MobileDoubleTapHelper;
import com.luoqi.mobile.util.MobileParseHelper;
import com.luoqi.mobile.util.MobilePlayProgressSync;
import com.luoqi.mobile.util.MobilePlayerSettingsSheet;
import com.luoqi.mobile.util.MobileDanmuMatcher;
import com.luoqi.mobile.util.MobileFullscreenHost;
import com.luoqi.mobile.util.MobilePlayOverlay;
import com.luoqi.mobile.util.MobilePlaybackRotation;
import com.luoqi.mobile.util.MobilePlayerShare;
import com.luoqi.mobile.util.MobilePrefs;
import com.luoqi.mobile.util.MobileSearchHelper;
import com.luoqi.mobile.util.MobileSeriesLayout;
import com.luoqi.mobile.util.MobileSubtitleLocalPicker;
import com.luoqi.mobile.util.MobileUi;
import com.lzy.okgo.OkGo;
import com.lzy.okgo.callback.AbsCallback;
import com.lzy.okgo.model.Response;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import master.flame.danmaku.ui.widget.DanmakuView;
import xyz.doikki.videoplayer.player.ProgressManager;
import xyz.doikki.videoplayer.player.VideoView;

/**
 * 手机端影片详情页（参考影视详情风格）：
 * 顶部 16:9 预览播放器（播放/暂停/进度/全屏）、海报与信息、收藏、换源/快搜/播放器/投屏/设置、
 * 线路与选集；点击剧集在顶部预览播放，点击全屏进入播放页。
 */
public class MobileDetailActivity extends BaseMobileActivity implements MobilePlayOverlay.Host {
    private static final String EXTRA_SOURCE_KEY = "source_key";
    private static final String EXTRA_ID = "id";
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_PIC = "pic";

    // 预览播放器（跨页面共享实例，全屏切换时直接移交给全屏播放页，避免重新解析/缓冲）
    private MyVideoView previewVideo;
    private FrameLayout previewContainer;
    private VideoView.SimpleOnStateChangeListener previewStateListener;
    private boolean handingToPlayer = false;
    private ImageView ivPreviewPoster;
    private TextView tvPreviewLoading;
    private TextView tvPreviewNetSpeed;
    private ImageView ivPreviewPlay;
    private TextView tvPreviewTitle;
    private TextView tvPreviewResolution;
    private TextView tvPreviewCur;
    private TextView tvPreviewTotal;
    private SeekBar sbPreviewProgress;
    // 预览弹幕：开启弹幕且存在弹幕源时，详情页预览同样加载显示
    private DanmakuView danmuView;
    private MobileDanmuController danmuController;
    /** 单 Activity 内全屏宿主与控制层（点播与直播共用同一套机制）。 */
    private MobileFullscreenHost fullscreenHost;
    private MobilePlayOverlay playOverlay;
    private final MobilePlaybackRotation rotation = new MobilePlaybackRotation();
    /** 当前页面是否在前台（用于弹幕设置/刷新事件的过滤，避免后台重复处理）。 */
    private boolean activityResumed = false;

    // 内容区
    private ImageView ivPic;
    private TextView tvName;
    private TextView tvArea;
    private TextView tvYear;
    private TextView tvDirector;
    private TextView tvActor;
    private TextView tvNote;
    private View scoreBox;
    private TextView tvScore;
    private TextView tvScoreStars;
    private TextView tvCollect;
    /** 评分抓取缓存（源 key + 影片 id -> 评分字符串），不改动 core 数据模型。 */
    private static final Map<String, String> scoreCache = new ConcurrentHashMap<>();
    private static final ExecutorService scoreExecutor = Executors.newCachedThreadPool();
    private TextView tvSource;
    private TextView tvSeriesTitle;
    private TextView tvSeriesCount;
    private TextView tvReverse;
    private TextView tvActionPlayer;
    private TextView tvStatus;
    private View scrollContent;
    private RecyclerView rvFlags;
    private RecyclerView rvSeries;

    private SourceViewModel sourceViewModel;
    private ChipAdapter flagAdapter;
    private SeriesAdapter seriesAdapter;

    private String sourceKey;
    private String vodId;
    private String vodName;
    private String vodPic;
    private Movie.Video mVideo;
    private VodInfo vodInfo;
    private String desText = "";
    private boolean loaded = false;

    // 预览播放状态
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String previewUrl = "";
    private HashMap<String, String> previewHeaders;
    private boolean previewPrepared = false;
    private MobileDoubleTapHelper previewDoubleTapHelper;
    private boolean previewStarted = false;
    private boolean previewAutoStart = false;
    private boolean previewNeedsParse = false;
    /** 需要网页解析时的原始页面地址（解析成功后替换为真实视频直链）。 */
    private String previewParseUrl = "";
    private MobileParseHelper parseHelper;
    private boolean previewSeeking = false;
    private boolean previewResumeOnReturn = false;
    private long previewDuration = 0;
    private String previewProgressKey = "";
    private String inheritPreviewProgressKey = "";
    private long inheritPreviewProgress = 0;
    private MobilePlayProgressSync.Anchor inheritPreviewAnchor;
    private long lastPreviewAnchorSaveAt = 0L;
    /** 预览加载反馈与卡死自愈（仅非全屏预览使用，全屏由 MobilePlayOverlay 托管）。 */
    private int playRequestSeq = 0;
    private static final ExecutorService playFetchExecutor = Executors.newCachedThreadPool();
    private long previewLoadingSinceMs = 0L;
    private long previewLastRestartAtMs = 0L;
    private int previewStallRetries = 0;
    private long lastPreviewNetBytes = 0L;
    private long lastPreviewNetTime = 0L;
    private final Runnable previewNetSpeedTicker = new Runnable() {
        @Override
        public void run() {
            updatePreviewNetSpeed();
            updatePreviewLoadingFeedback();
            handler.postDelayed(this, 1000L);
        }
    };
    /** 播放地址请求的总看门狗：覆盖 Spider/API 所有线路，超时立即给出失败提示并允许切走。 */
    private final Runnable playAddressWatchdog = new Runnable() {
        @Override
        public void run() {
            if (previewAutoStart && !previewStarted && previewLoadingSinceMs > 0L) {
                onPlayUrlFailed("该线路加载超时，请切换线路重试");
            }
        }
    };

    // 快搜
    private AlertDialog quickDialog;
    private QuickSearchAdapter quickAdapter;
    private TextView tvQuickStatus;
    private ExecutorService quickExecutor;
    private String quickToken = "";
    private String quickWord = "";
    private int quickSeq = 0;
    private final Set<String> quickPending = new HashSet<>();


    private final Runnable previewTicker = new Runnable() {
        @Override
        public void run() {
            updatePreviewProgress();
            updatePreviewLoadingFeedback();
            handler.postDelayed(this, 500);
        }
    };

    public static Intent createIntent(Context context, String sourceKey, String id, String title, String pic) {
        Intent intent = new Intent(context, MobileDetailActivity.class);
        intent.putExtra(EXTRA_SOURCE_KEY, sourceKey == null ? "" : sourceKey);
        intent.putExtra(EXTRA_ID, id == null ? "" : id);
        intent.putExtra(EXTRA_TITLE, title == null ? "" : title);
        intent.putExtra(EXTRA_PIC, pic == null ? "" : pic);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_detail);
        EventBus.getDefault().register(this);
        Intent intent = getIntent();
        sourceKey = intent == null ? "" : safe(intent.getStringExtra(EXTRA_SOURCE_KEY));
        vodId = intent == null ? "" : safe(intent.getStringExtra(EXTRA_ID));
        vodName = intent == null ? "" : safe(intent.getStringExtra(EXTRA_TITLE));
        vodPic = intent == null ? "" : safe(intent.getStringExtra(EXTRA_PIC));
        initViews();
        sourceViewModel = new ViewModelProvider(this).get(SourceViewModel.class);
        observeDetail();
        observePlayResult();
        loadDetail();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private void initViews() {
        previewContainer = findViewById(R.id.preview_container);
        previewVideo = MobilePlayerShare.getOrCreate(this);
        ivPreviewPoster = findViewById(R.id.iv_preview_poster);
        tvPreviewLoading = findViewById(R.id.tv_preview_loading);
        tvPreviewNetSpeed = findViewById(R.id.tv_preview_net_speed);
        ivPreviewPlay = findViewById(R.id.iv_preview_play);
        tvPreviewTitle = findViewById(R.id.tv_preview_title);
        tvPreviewResolution = findViewById(R.id.tv_preview_resolution);
        tvPreviewCur = findViewById(R.id.tv_preview_cur);
        tvPreviewTotal = findViewById(R.id.tv_preview_total);
        sbPreviewProgress = findViewById(R.id.sb_preview_progress);
        danmuView = MobilePlayerShare.getOrCreateDanmuView(this);

        ivPic = findViewById(R.id.iv_pic);
        tvName = findViewById(R.id.tv_name);
        tvArea = findViewById(R.id.tv_area);
        tvYear = findViewById(R.id.tv_year);
        tvDirector = findViewById(R.id.tv_director);
        tvActor = findViewById(R.id.tv_actor);
        tvNote = findViewById(R.id.tv_note);
        scoreBox = findViewById(R.id.score_box);
        tvScore = findViewById(R.id.tv_score);
        tvScoreStars = findViewById(R.id.tv_score_stars);
        tvCollect = findViewById(R.id.tv_collect);
        tvSource = findViewById(R.id.tv_source);
        tvSeriesTitle = findViewById(R.id.tv_series_title);
        tvSeriesCount = findViewById(R.id.tv_series_count);
        tvReverse = findViewById(R.id.tv_reverse);
        tvActionPlayer = findViewById(R.id.tv_action_player);
        tvStatus = findViewById(R.id.tv_status);
        scrollContent = findViewById(R.id.scroll_content);
        rvFlags = findViewById(R.id.rv_flags);
        rvSeries = findViewById(R.id.rv_series);

        // 预览区控件统一白色图标
        int white = ContextCompat.getColor(this, R.color.mobile_white);
        ((ImageView) findViewById(R.id.iv_back)).setColorFilter(white);
        ivPreviewPlay.setColorFilter(white);
        ((ImageView) findViewById(R.id.iv_preview_fullscreen)).setColorFilter(white);

        // 功能入口图标跟随主题
        int actionTint = ContextCompat.getColor(this, R.color.mobile_primary);
        int[] actionIcons = {R.id.iv_action_quick, R.id.iv_action_player,
                R.id.iv_action_cast, R.id.iv_action_settings};
        for (int id : actionIcons) {
            ImageView icon = findViewById(id);
            if (icon != null) icon.setColorFilter(actionTint);
        }
        ImageView introArrow = findViewById(R.id.iv_intro_arrow);
        if (introArrow != null) {
            introArrow.setColorFilter(ContextCompat.getColor(this, R.color.mobile_detail_text_sub));
        }

        findViewById(R.id.iv_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        // 预览播放器交互
        ivPreviewPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePreviewPlay();
            }
        });
        ivPreviewPoster.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePreviewPlay();
            }
        });
        // 预览播放器点击在 onResume 中绑定（共享播放器可能被全屏页占用，避免误覆盖其手势监听）
        findViewById(R.id.iv_preview_fullscreen).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 详情页点击全屏：直接进入横屏全屏播放，无需在播放页再点一次全屏
                playCurrent(true);
            }
        });
        sbPreviewProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    tvPreviewCur.setText(MobileUi.formatTime(progress));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                previewSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                previewSeeking = false;
                MobilePlayProgressSync.clearSuppression();
                if (previewVideo != null && previewPrepared) {
                    previewVideo.seekTo(seekBar.getProgress());
                }
            }
        });

        // 线路
        flagAdapter = new ChipAdapter(ChipAdapter.STYLE_DETAIL_CHIP);
        rvFlags.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        rvFlags.setAdapter(flagAdapter);
        flagAdapter.setOnItemClickListener(new ChipAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                switchFlag(position);
            }
        });

        // 选集：按词条实际宽度自适应 2 列 / 4 列，长名称折行完整显示
        seriesAdapter = new SeriesAdapter(false, 11.5f);
        MobileSeriesLayout.bind(rvSeries, seriesAdapter, 11.5f);
        seriesAdapter.setOnItemClickListener(new SeriesAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                selectSeries(position);
            }
        });

        // 收藏 / 简介 / 倒序
        tvCollect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleCollect();
            }
        });
        findViewById(R.id.row_intro).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (TextUtils.isEmpty(desText)) {
                    MobileUi.toast(MobileDetailActivity.this, "暂无简介");
                } else {
                    MobileUi.info(MobileDetailActivity.this, "简介", desText);
                }
            }
        });
        tvReverse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleReverse();
            }
        });
        tvReverse.setVisibility(View.GONE);

        // 功能入口：快搜 / 播放器 / 投屏 / 设置
        findViewById(R.id.action_quick_search).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showQuickSearchSheet();
            }
        });
        findViewById(R.id.action_player).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cyclePlayer();
            }
        });
        findViewById(R.id.action_cast).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCastMenu();
            }
        });
        findViewById(R.id.action_settings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSettingsSheet();
            }
        });

        updateActionPlayerLabel();
        initPreviewPlayer();
    }

    private void updateActionPlayerLabel() {
        if (tvActionPlayer != null) {
            tvActionPlayer.setText(MobilePlayerSettingsSheet.getPlayerLabel());
        }
    }

    /* ==================== 详情加载 ==================== */

    private void loadDetail() {
        if (TextUtils.isEmpty(vodId) || vodId.startsWith("msearch:")) {
            String title = currentTitle();
            if (!TextUtils.isEmpty(title)) {
                startActivity(MobileSearchActivity.createIntent(this, title));
                finish();
                return;
            }
            showStatus("无法打开该影片，请返回重试");
            return;
        }
        showStatus("加载中…");
        MobileConfig.ensure(this, new MobileConfig.Callback() {
            @Override
            public void onReady(boolean hasConfig) {
                if (isFinishing() || loaded) return;
                if (!hasConfig) {
                    showStatus("请先在「设置」中填写接口地址");
                    return;
                }
                if (ApiConfig.get().getSource(sourceKey) == null) {
                    // 切换配置线路后原站点 key 已失效：跳转搜索页按影片名重新查找，避免直接报错
                    String title = currentTitle();
                    if (!TextUtils.isEmpty(title)) {
                        MobileUi.toast(MobileDetailActivity.this, "原站点已失效，已为您搜索该影片");
                        startActivity(MobileSearchActivity.createIntent(MobileDetailActivity.this, title));
                        finish();
                        return;
                    }
                    showStatus("无法打开该影片，请返回重试");
                    return;
                }
                sourceViewModel.getDetail(sourceKey, vodId, false);
            }
        });
    }

    private void observeDetail() {
        sourceViewModel.detailResult.observe(this, new Observer<AbsXml>() {
            @Override
            public void onChanged(AbsXml absXml) {
                if (isFinishing()) return;
                if (absXml != null && !TextUtils.isEmpty(absXml.sourceKey)
                        && !absXml.sourceKey.equals(sourceKey)
                        && !"push_fallback".equals(absXml.sourceKey)) {
                    return;
                }
                if (absXml != null && absXml.movie != null && absXml.movie.videoList != null && !absXml.movie.videoList.isEmpty()) {
                    mVideo = absXml.movie.videoList.get(0);
                    mVideo.id = vodId;
                    if (TextUtils.isEmpty(mVideo.name)) mVideo.name = vodName;
                    if ((mVideo.pic == null || mVideo.pic.isEmpty()) && !TextUtils.isEmpty(vodPic)) {
                        mVideo.pic = vodPic;
                    }
                    vodInfo = new VodInfo();
                    vodInfo.setVideo(mVideo);
                    vodInfo.sourceKey = TextUtils.isEmpty(mVideo.sourceKey) ? sourceKey : mVideo.sourceKey;
                    sourceKey = vodInfo.sourceKey;
                    loaded = true;
                    bindDetail();
                } else {
                    // 切换配置地址/线路后，站点 key 可能仍存在但影片 id 已失效：降级按片名搜索，避免直接报错
                    String title = currentTitle();
                    if (!TextUtils.isEmpty(title)) {
                        MobileUi.toast(MobileDetailActivity.this, "原影片已失效，已为您搜索该影片");
                        startActivity(MobileSearchActivity.createIntent(MobileDetailActivity.this, title));
                        finish();
                        return;
                    }
                    showStatus("加载失败，请返回重试");
                }
            }
        });
    }

    private void observePlayResult() {
        sourceViewModel.playResult.observe(this, new Observer<JSONObject>() {
            @Override
            public void onChanged(JSONObject info) {
                if (info != null) handler.removeCallbacks(playAddressWatchdog);
                handlePreviewPlayResult(info);
            }
        });
    }

    private void bindDetail() {
        String name = mVideo.name == null ? "" : mVideo.name;
        tvName.setText(name);
        tvPreviewTitle.setText(MobileUi.titleLine(name, currentEpisodeName()));

        setLine(tvArea, TextUtils.isEmpty(mVideo.area) ? "" : ("地区：" + mVideo.area));
        setLine(tvYear, mVideo.year > 0 ? ("年份：" + mVideo.year) : "");
        String director = MobileUi.stripHtml(mVideo.director);
        setLine(tvDirector, TextUtils.isEmpty(director) ? "" : ("导演：" + director));
        String actor = MobileUi.stripHtml(mVideo.actor);
        setLine(tvActor, TextUtils.isEmpty(actor) ? "" : ("演员：" + actor));
        String note = mVideo.note == null ? "" : mVideo.note.trim();
        if (TextUtils.isEmpty(note)) {
            tvNote.setVisibility(View.GONE);
        } else {
            tvNote.setVisibility(View.VISIBLE);
            tvNote.setText(note);
        }
        desText = MobileUi.stripHtml(mVideo.des);

        String pic = MobileUi.safeUrl(mVideo.pic);
        ImgUtil.load(pic, ivPic, MobileUi.dp(this, 12), 0, 0, name, ImageView.ScaleType.CENTER_CROP);
        ImgUtil.load(pic, ivPreviewPoster, 0, 0, 0, name, ImageView.ScaleType.FIT_CENTER);
        updateCollectText();
        loadScore(sourceKey, vodId, name);

        if (vodInfo.seriesMap == null || vodInfo.seriesMap.isEmpty()) {
            hideSeriesArea();
            updateSourceInfo();
            showContent();
            MobileUi.toast(this, "该影片暂无可播放地址");
            return;
        }

        VodInfo record = RoomDataManger.getVodInfo(sourceKey, vodId);
        if (record != null) {
            vodInfo.playIndex = Math.max(record.playIndex, 0);
            vodInfo.playFlag = record.playFlag;
            vodInfo.playerCfg = record.playerCfg == null ? "" : record.playerCfg;
            vodInfo.reverseSort = record.reverseSort;
        }
        if (vodInfo.reverseSort) {
            vodInfo.reverse();
        }
        if (TextUtils.isEmpty(vodInfo.playFlag) || !vodInfo.seriesMap.containsKey(vodInfo.playFlag)) {
            vodInfo.playFlag = String.valueOf(vodInfo.seriesMap.keySet().toArray()[0]);
        }
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || series.isEmpty()) {
            hideSeriesArea();
            updateSourceInfo();
            showContent();
            MobileUi.toast(this, "该影片暂无可播放地址");
            return;
        }
        vodInfo.playIndex = Math.max(0, Math.min(vodInfo.playIndex, series.size() - 1));
        // 任意入口进入详情页：按统一锚点恢复同一集数与进度（换源/快搜/搜索/首页/历史通用）
        restoreUnifiedAnchor();
        rvFlags.setVisibility(View.VISIBLE);
        rvSeries.setVisibility(View.VISIBLE);
        tvSeriesTitle.setVisibility(View.VISIBLE);
        tvReverse.setVisibility(View.VISIBLE);
        refreshFlags();
        refreshSeries();
        updateSourceInfo();
        showContent();
        // 进入详情页后顶部预览播放器自动开始播放
        requestPreviewUrl(true);
    }

    /**
     * 异步补充评分展示：core 的 Movie.Video 未透传 vod_score / vod_douban_score，
     * 仅在 ui-mobile 侧从源详情 JSON 轻量读取；无评分或读取失败时安静隐藏，不影响详情主流程。
     */
    private void loadScore(final String key, final String id, final String title) {
        if (scoreBox == null) return;
        final String cacheKey = key + "||" + id;
        String cached = scoreCache.get(cacheKey);
        if (cached != null) {
            applyScore(cached);
            return;
        }
        applyScore("");
        scoreExecutor.execute(new Runnable() {
            @Override
            public void run() {
                String score = fetchScoreFromSource(key, id);
                if (TextUtils.isEmpty(score)) score = fetchScoreFromDouban(title);
                if (!TextUtils.isEmpty(score)) scoreCache.put(cacheKey, score);
                final String result = score;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        applyScore(result);
                    }
                });
            }
        });
    }

    /** 从当前源详情 JSON/XML 中读取 vod_score / vod_douban_score（OkGo 回调是异步的，必须等锁）。 */
    private String fetchScoreFromSource(String key, String id) {
        try {
            SourceBean bean = ApiConfig.get().getSource(key);
            if (bean == null) return "";
            String content = "";
            int type = bean.getType();
            if (type == 3) {
                final Spider sp = ApiConfig.get().getCSP(bean);
                if (sp == null) return "";
                ExecutorService one = Executors.newSingleThreadExecutor();
                try {
                    Future<String> future = one.submit(new java.util.concurrent.Callable<String>() {
                        @Override
                        public String call() {
                            try {
                                return sp.detailContent(Collections.singletonList(id));
                            } catch (Throwable ignored) {
                                return "";
                            }
                        }
                    });
                    content = future.get(8L, TimeUnit.SECONDS);
                } finally {
                    one.shutdownNow();
                }
            } else if (type == 0 || type == 1 || type == 4) {
                com.lzy.okgo.request.GetRequest<String> req = OkGo.<String>get(bean.getApi())
                        .params("ac", type == 0 ? "videolist" : "detail")
                        .params("ids", id);
                String extend = bean.getExt();
                if (!TextUtils.isEmpty(extend) && !extend.startsWith("http")) req.params("extend", extend);
                final String[] holder = new String[]{""};
                final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
                req.execute(new AbsCallback<String>() {
                    @Override
                    public String convertResponse(okhttp3.Response response) throws Throwable {
                        return response.body() == null ? "" : response.body().string();
                    }

                    @Override
                    public void onSuccess(Response<String> response) {
                        if (response != null && response.body() != null) holder[0] = response.body();
                        latch.countDown();
                    }

                    @Override
                    public void onError(Response<String> response) {
                        latch.countDown();
                    }
                });
                latch.await(8L, TimeUnit.SECONDS);
                content = holder[0];
            }
            return parseScoreContent(content);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 兼容 JSON（list[0] / 根对象）与 XML（<vod_score>）两类详情数据。 */
    private String parseScoreContent(String content) {
        if (TextUtils.isEmpty(content)) return "";
        String raw = "";
        try {
            String trimmed = content.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                JSONObject root = trimmed.startsWith("[")
                        ? new JSONArray(trimmed).optJSONObject(0) : new JSONObject(trimmed);
                JSONObject item = null;
                if (root != null) {
                    JSONArray list = root.optJSONArray("list");
                    if (list != null && list.length() > 0) item = list.optJSONObject(0);
                    if (item == null && root.has("vod_id")) item = root;
                }
                if (item != null) {
                    raw = item.optString("vod_douban_score", "");
                    if (TextUtils.isEmpty(raw) || "0".equals(raw)) raw = item.optString("vod_score", "");
                }
            } else {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("<(vod_douban_score|vod_score)\\s*>[^<]*<\\/(?:\\1)>")
                        .matcher(content);
                if (m.find()) raw = m.group();
            }
        } catch (Throwable ignored) {
            return "";
        }
        return normalizeScore(raw);
    }

    private String normalizeScore(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String val = raw.trim();
        if (val.contains(">")) {
            int start = val.indexOf('>') + 1;
            int end = val.indexOf('<', start);
            if (end > start) val = val.substring(start, end);
        }
        try {
            float value = Float.parseFloat(val.trim());
            if (value <= 0f || value > 10f) return "";
            return String.format(Locale.US, "%.1f", value);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 源详情未提供评分时，用项目已有的豆瓣搜索接口按精确片名补充评分，避免误配同名/相关影片。 */
    private String fetchScoreFromDouban(String title) {
        if (TextUtils.isEmpty(title)) return "";
        try {
            String url = "https://movie.douban.com/j/new_search_subjects?sort=U&range=0,10&tags=&playable=1&start=0&q="
                    + java.net.URLEncoder.encode(title.trim(), "UTF-8");
            okhttp3.OkHttpClient client = com.github.tvbox.osc.util.OkGoHelper.getDefaultClient();
            okhttp3.OkHttpClient timed = (client == null ? new okhttp3.OkHttpClient() : client).newBuilder()
                    .connectTimeout(4L, TimeUnit.SECONDS)
                    .readTimeout(5L, TimeUnit.SECONDS)
                    .build();
            okhttp3.Request request = new okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                    .header("Referer", "https://movie.douban.com/")
                    .build();
            okhttp3.Response response = timed.newCall(request).execute();
            if (response == null || response.body() == null) return "";
            String body = response.body().string();
            response.close();
            JSONArray data = new JSONObject(body).optJSONArray("data");
            if (data == null) return "";
            String target = title.trim().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
            for (int i = 0; i < data.length(); i++) {
                JSONObject obj = data.optJSONObject(i);
                if (obj == null) continue;
                String name = obj.optString("title", "");
                if (!name.trim().replaceAll("\\s+", "").toLowerCase(Locale.ROOT).equals(target)) continue;
                String rate = normalizeScore(obj.optString("rate", ""));
                if (!TextUtils.isEmpty(rate)) return rate;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 右侧评分卡片：26sp 数字 + 五星（按 10 分制换算，金色实心/灰色空心）。 */
    private void applyScore(String score) {
        if (scoreBox == null || tvScore == null || tvScoreStars == null) return;
        if (TextUtils.isEmpty(score)) {
            scoreBox.setVisibility(View.GONE);
            return;
        }
        float value;
        try {
            value = Float.parseFloat(score);
        } catch (Throwable ignored) {
            scoreBox.setVisibility(View.GONE);
            return;
        }
        int filled = Math.max(0, Math.min(5, (int) Math.round(value / 2f)));
        String stars = "★★★★★☆☆☆☆☆";
        SpannableString sp = new SpannableString(stars);
        int gold = ContextCompat.getColor(this, R.color.mobile_detail_gold);
        int muted = ContextCompat.getColor(this, R.color.mobile_detail_text_sub);
        sp.setSpan(new ForegroundColorSpan(gold), 0, filled, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(muted), filled, stars.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tvScore.setText(score);
        tvScoreStars.setText(sp);
        scoreBox.setVisibility(View.VISIBLE);
    }

    /** 统一锚点恢复：不区分内容类型，按播放项名称打分 + 位置比例兜底定位并注入最近进度。 */
    private void restoreUnifiedAnchor() {
        if (vodInfo == null || vodInfo.seriesMap == null || vodInfo.seriesMap.isEmpty()) return;
        String title = currentTitle();
        MobilePlayProgressSync.Anchor anchor = MobilePlayProgressSync.load(title);
        if (anchor == null) return;
        // 年份护栏：同名但年份冲突（不同版本）时不迁移，避免串片
        int year = vodInfo.year > 0 ? vodInfo.year : (mVideo == null ? 0 : mVideo.year);
        if (anchor.year > 0 && year > 0 && anchor.year != year) return;
        // 恢复期间禁止新页面自动播放把原锚点覆盖为新站点起点
        MobilePlayProgressSync.suppressWrites(title, 25000L);
        String matchedFlag = vodInfo.playFlag;
        int bestScore = 0;
        int matchedIndex = -1;
        List<VodInfo.VodSeries> preferred = vodInfo.seriesMap.get(matchedFlag);
        if (preferred != null) {
            for (int i = 0; i < preferred.size(); i++) {
                VodInfo.VodSeries item = preferred.get(i);
                int score = MobilePlayProgressSync.matchScore(anchor.itemName, item == null ? "" : item.name);
                if (score > bestScore) {
                    bestScore = score;
                    matchedIndex = i;
                }
            }
        }
        if (bestScore == 0 && vodInfo.seriesFlags != null) {
            for (VodInfo.VodSeriesFlag flag : vodInfo.seriesFlags) {
                if (flag == null || TextUtils.isEmpty(flag.name) || flag.name.equals(matchedFlag)) continue;
                List<VodInfo.VodSeries> list = vodInfo.seriesMap.get(flag.name);
                if (list == null) continue;
                for (int i = 0; i < list.size(); i++) {
                    VodInfo.VodSeries item = list.get(i);
                    int score = MobilePlayProgressSync.matchScore(anchor.itemName, item == null ? "" : item.name);
                    if (score > bestScore) {
                        bestScore = score;
                        matchedFlag = flag.name;
                        matchedIndex = i;
                    }
                }
            }
        }
        if (bestScore == 0) {
            // 名称无匹配：按锚点在原列表中的位置比例兜底，保证电影/综艺/无数字选项也能续播
            matchedIndex = MobilePlayProgressSync.findBestItemIndex(preferred, anchor, vodInfo.playIndex);
        }
        if (matchedIndex < 0) return;
        List<VodInfo.VodSeries> matchedList = vodInfo.seriesMap.get(matchedFlag);
        if (matchedList == null || matchedIndex >= matchedList.size()) return;
        vodInfo.playFlag = matchedFlag;
        vodInfo.playIndex = matchedIndex;
        String key = sourceKey + vodInfo.id + vodInfo.playFlag + vodInfo.playIndex + matchedList.get(matchedIndex).name;
        MobilePlayProgressSync.applyProgress(key, anchor.position);
        MobilePlayProgressSync.clearSuppression();
    }

    private void setLine(TextView tv, String text) {
        if (tv == null) return;
        if (TextUtils.isEmpty(text)) {
            tv.setVisibility(View.GONE);
        } else {
            tv.setVisibility(View.VISIBLE);
            tv.setText(text);
        }
    }

    private void hideSeriesArea() {
        rvFlags.setVisibility(View.GONE);
        rvSeries.setVisibility(View.GONE);
        tvSeriesTitle.setVisibility(View.GONE);
        tvSeriesCount.setVisibility(View.GONE);
        tvReverse.setVisibility(View.GONE);
        View lineTitle = findViewById(R.id.tv_line_title);
        if (lineTitle != null) lineTitle.setVisibility(View.GONE);
    }

    private void updateSourceInfo() {
        SourceBean bean = ApiConfig.get().getSource(sourceKey);
        String sourceName = bean == null || TextUtils.isEmpty(bean.getName()) ? sourceKey : bean.getName();
        if (TextUtils.isEmpty(sourceName)) sourceName = "未知来源";
        String flag = vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag) ? "" : vodInfo.playFlag;
        tvSource.setText(TextUtils.isEmpty(flag) ? sourceName : (sourceName + " | " + flag));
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
        updateSourceInfo();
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
        tvSeriesCount.setText("共 " + series.size() + " 集");
        if (tvReverse != null) {
            tvReverse.setText(vodInfo.reverseSort ? "正序" : "倒序");
        }
        TextView tvPlayUrl = findViewById(R.id.tv_play_url);
        if (tvPlayUrl != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
            String url = series.get(vodInfo.playIndex).url;
            tvPlayUrl.setText(TextUtils.isEmpty(url) ? "" : ("播放地址：" + url));
        }
    }

    /* ==================== 预览播放器 ==================== */

    private void initPreviewPlayer() {
        if (previewVideo == null) return;
        // 与全屏播放页共用同一份进度缓存（key 见 previewProgressKey），保证预览与全屏进度一体
        previewVideo.setProgressManager(new ProgressManager() {
            @Override
            public void saveProgress(String url, long progress) {
                if (TextUtils.isEmpty(url)) return;
                // progress=0 是 VideoView 在播放完成/清理时写入的“无进度”标记，
                // 必须落盘覆盖旧值，否则重播会跳回上次缓存进度
                CacheManager.save(MD5.string2MD5(url), Math.max(0L, progress));
            }

            @Override
            public long getSavedProgress(String url) {
                if (TextUtils.isEmpty(url)) return 0;
                Object value = CacheManager.getCache(MD5.string2MD5(url));
                if (value instanceof Long) return (Long) value;
                return 0;
            }
        });
        previewStateListener = new VideoView.SimpleOnStateChangeListener() {
            @Override
            public void onPlayStateChanged(int playState) {
                // 全屏中播放器由全屏控制层托管：预览状态回调不能把共享播放器隐藏/切换成封面，
                // 否则切换内核失败或缓冲异常时全屏画面会直接消失
                if (inInlineFullscreen()) {
                    if (playState == VideoView.STATE_ERROR && tvPreviewLoading != null) {
                        tvPreviewLoading.setVisibility(View.GONE);
                    }
                    if (playState == VideoView.STATE_PLAYBACK_COMPLETED && playOverlay != null) {
                        playOverlay.onPlaybackCompleted();
                    } else if (playState == VideoView.STATE_ERROR && playOverlay != null) {
                        playOverlay.onPlaybackError();
                    } else if (playState == VideoView.STATE_PLAYING && playOverlay != null) {
                        playOverlay.onPlaybackStarted();
                    }
                    return;
                }
                switch (playState) {
                    case VideoView.STATE_PREPARING:
                    case VideoView.STATE_BUFFERING:
                    case VideoView.STATE_PREPARED:
                    case VideoView.STATE_BUFFERED:
                        updatePreviewLoading(previewVideo.isPlaying());
                        if (playState == VideoView.STATE_PREPARED) {
                            previewDuration = previewVideo.getDuration();
                            tvPreviewTotal.setText(MobileUi.formatTime(previewDuration));
                            try {
                                previewVideo.setSpeed(MobilePlayerSettingsSheet.getSpeed());
                            } catch (Throwable ignored) {
                            }
                        }
                        break;
                    case VideoView.STATE_PLAYING:
                        stopPreviewLoadingFeedback();
                        previewStarted = true;
                        ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                        // 非全屏预览开始播放即写入观看历史，避免只在全屏播放时才记录
                        savePreviewHistory();
                        startPreviewTicker();
                        if (danmuController != null) danmuController.startIfReady();
                        break;
                    case VideoView.STATE_PAUSED:
                        stopPreviewLoadingFeedback();
                        ivPreviewPlay.setImageResource(R.drawable.ic_mobile_play);
                        break;
                    case VideoView.STATE_PLAYBACK_COMPLETED:
                        stopPreviewLoadingFeedback();
                        ivPreviewPlay.setImageResource(R.drawable.ic_mobile_play);
                        previewStarted = false;
                        break;
                    case VideoView.STATE_ERROR:
                        ivPreviewPlay.setImageResource(R.drawable.ic_mobile_play);
                        previewStarted = false;
                        onPlayUrlFailed("该线路播放失败，请切换线路重试");
                        break;
                    default:
                        break;
                }
            }
        };
        previewVideo.addOnStateChangeListener(previewStateListener);
        // 与全屏播放页共用同一个弹幕视图与控制器（随播放器跨页面移动），全屏/退全屏不重建弹幕
        danmuController = MobilePlayerShare.getDanmuController(this);
        if (danmuController != null) danmuController.bind();
    }

    /** 预览加载提示：仅在用户确实要播放且画面尚未真正出来时显示，避免黑屏或提示常驻。 */
    private void updatePreviewLoading(boolean playing) {
        if (inInlineFullscreen()) {
            stopPreviewLoadingFeedback();
            return;
        }
        if (playing) {
            stopPreviewLoadingFeedback();
        } else if (previewLoadingSinceMs > 0L && (previewAutoStart || previewStarted)) {
            updatePreviewLoadingFeedback();
        }
    }

    private void startPreviewLoadingFeedback() {
        if (inInlineFullscreen() || tvPreviewNetSpeed == null) return;
        if (tvPreviewNetSpeed.getVisibility() != View.VISIBLE) {
            tvPreviewNetSpeed.setVisibility(View.VISIBLE);
            lastPreviewNetBytes = 0L;
            lastPreviewNetTime = 0L;
            updatePreviewNetSpeed();
        }
        handler.removeCallbacks(previewNetSpeedTicker);
        handler.postDelayed(previewNetSpeedTicker, 1000L);
        updatePreviewLoadingFeedback();
    }

    private void stopPreviewLoadingFeedback() {
        handler.removeCallbacks(previewNetSpeedTicker);
        if (tvPreviewLoading != null) tvPreviewLoading.setVisibility(View.GONE);
        if (tvPreviewNetSpeed != null) tvPreviewNetSpeed.setVisibility(View.GONE);
        previewLoadingSinceMs = 0L;
    }

    /** 非全屏预览的加载反馈与卡死自愈：加载秒数 + 实时网速，长时间无时长自动重建播放器。 */
    private void updatePreviewLoadingFeedback() {
        if (inInlineFullscreen()) return;
        if (!previewAutoStart && !previewStarted) {
            stopPreviewLoadingFeedback();
            return;
        }
        MyVideoView v = previewVideo;
        int state = v == null ? VideoView.STATE_IDLE : v.getCurrentPlayState();
        boolean smooth = v != null && v.isPlaying() && v.getDuration() > 0L
                && state != VideoView.STATE_ERROR;
        if (smooth) {
            stopPreviewLoadingFeedback();
            previewStallRetries = 0;
            return;
        }
        if (previewLoadingSinceMs <= 0L) return;
        long now = SystemClock.uptimeMillis();
        long waited = (now - previewLoadingSinceMs) / 1000L;
        if (tvPreviewLoading != null) {
            tvPreviewLoading.setText((previewPrepared ? "开始缓存，请稍候… " : "正在获取播放地址… ")
                    + waited + "s");
            tvPreviewLoading.setVisibility(View.VISIBLE);
        }
        if (tvPreviewNetSpeed != null && tvPreviewNetSpeed.getVisibility() != View.VISIBLE) {
            startPreviewLoadingFeedback();
        }
        if (previewPrepared && v != null && !v.isPlaying() && v.getDuration() <= 0L
                && (state == VideoView.STATE_PREPARING || state == VideoView.STATE_BUFFERING)
                && waited >= 6 && previewStallRetries < 2
                && now - previewLastRestartAtMs >= 6000L) {
            previewStallRetries++;
            retryPreviewPlayback();
            return;
        }
        // 总超时：地址请求或解码长时间无画面时明确提示失败，不再无限停在「正在获取播放地址…」
        if (waited >= 15) {
            onPlayUrlFailed("该线路加载超时，请切换线路重试");
        }
    }

    /** 按系统累计接收流量差值显示实时网速（与全屏一致）。 */
    private void updatePreviewNetSpeed() {
        if (tvPreviewNetSpeed == null || tvPreviewNetSpeed.getVisibility() != View.VISIBLE) return;
        try {
            long bytes = android.net.TrafficStats.getTotalRxBytes();
            long now = System.currentTimeMillis();
            if (lastPreviewNetTime > 0L && now > lastPreviewNetTime && bytes >= lastPreviewNetBytes) {
                double kbPerSec = (bytes - lastPreviewNetBytes) * 1000.0 / (now - lastPreviewNetTime) / 1024.0;
                tvPreviewNetSpeed.setText("当前网速 " + (kbPerSec >= 1024.0
                        ? String.format(Locale.getDefault(), "%.1fM/s", kbPerSec / 1024.0)
                        : String.format(Locale.getDefault(), "%.0fK/s", kbPerSec)));
            } else {
                tvPreviewNetSpeed.setText("当前网速 --K/s");
            }
            lastPreviewNetBytes = bytes;
            lastPreviewNetTime = now;
        } catch (Throwable ignored) {
        }
    }

    /** 预览失败或地址不可用时给出明确反馈，不再静默停在封面。 */
    private void onPlayUrlFailed(String message) {
        handler.removeCallbacks(playAddressWatchdog);
        if (inInlineFullscreen()) {
            if (playOverlay != null) playOverlay.onPlaybackError();
            return;
        }
        previewLoadingSinceMs = 0L;
        handler.removeCallbacks(previewNetSpeedTicker);
        if (tvPreviewNetSpeed != null) tvPreviewNetSpeed.setVisibility(View.GONE);
        if (tvPreviewLoading != null) {
            tvPreviewLoading.setText(message);
            tvPreviewLoading.setVisibility(View.VISIBLE);
        }
        ivPreviewPlay.setImageResource(R.drawable.ic_mobile_play);
    }

    /** 预览长时间 PREPARING/BUFFERING 自愈：整实例重建播放器并重新 setUrl，缓解 IJK 异步释放竞争。 */
    private void retryPreviewPlayback() {
        if (TextUtils.isEmpty(previewUrl) || inInlineFullscreen()) return;
        previewLastRestartAtMs = SystemClock.uptimeMillis();
        previewLoadingSinceMs = SystemClock.uptimeMillis();
        if (tvPreviewLoading != null) tvPreviewLoading.setText("加载较慢，正在重试…");
        try {
            if (previewVideo != null && previewStateListener != null) {
                previewVideo.removeOnStateChangeListener(previewStateListener);
            }
            MyVideoView fresh = MobilePlayerShare.recreate(this);
            if (fresh == null) return;
            previewVideo = fresh;
            initPreviewPlayer();
            applyPreviewPlayerCfg();
            previewVideo.setProgressKey(previewProgressKey);
            showPreviewVideo();
            if (previewHeaders != null && !previewHeaders.isEmpty()) {
                previewVideo.setUrl(previewUrl, new HashMap<String, String>(previewHeaders));
            } else {
                previewVideo.setUrl(previewUrl);
            }
            if (previewAutoStart) {
                previewStarted = true;
                ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                previewVideo.start();
                startPreviewTicker();
            }
        } catch (Throwable ignored) {
            onPlayUrlFailed("播放失败，请切换线路重试");
        }
    }

    private void showPreviewPoster() {
        // 全屏中共享播放器挂在全屏容器内，不能切封面/隐藏播放器
        if (inInlineFullscreen()) return;
        if (ivPreviewPoster != null) ivPreviewPoster.setVisibility(View.VISIBLE);
        if (previewVideo != null) previewVideo.setVisibility(View.GONE);
        // 等待播放地址期间同样显示加载与网速，不能因切到封面就静默无反馈
        if (previewLoadingSinceMs <= 0L && tvPreviewLoading != null) {
            tvPreviewLoading.setVisibility(View.GONE);
        }
        MobilePlayerShare.setDanmuVisible(false);
    }

    private void showPreviewVideo() {
        if (handingToPlayer || MobilePlayerShare.OWNER_PLAY.equals(MobilePlayerShare.getOwner())) return;
        // 全屏中播放器必须留在全屏容器，不能被搬回详情页预览容器
        if (inInlineFullscreen()) return;
        if (ivPreviewPoster != null) ivPreviewPoster.setVisibility(View.GONE);
        if (previewVideo == null) previewVideo = MobilePlayerShare.getOrCreate(this);
        if (previewVideo != null) {
            MobilePlayerShare.attach(previewContainer, previewVideo);
            MobilePlayerShare.attachDanmu(previewContainer);
            MobilePlayerShare.setDanmuVisible(true);
            previewVideo.setVisibility(View.VISIBLE);
        }
        updatePreviewLoading(previewVideo != null && previewVideo.isPlaying());
    }

    private String currentEpisodeTitle() {
        if (vodInfo == null) return vodInfo == null ? vodName : vodInfo.name;
        String name = TextUtils.isEmpty(vodInfo.name) ? vodName : vodInfo.name;
        String ep = "";
        try {
            List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
            if (series != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
                ep = series.get(vodInfo.playIndex).name == null ? "" : series.get(vodInfo.playIndex).name;
            }
        } catch (Throwable ignored) {
        }
        return buildEpisodeTitle(name, ep);
    }

    /** 当前播放集数名称（用于第一行「名称 · 集数」与弹幕匹配，无则空串）。 */
    private String currentEpisodeName() {
        try {
            if (vodInfo == null || vodInfo.seriesMap == null) return "";
            List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
            if (series != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
                VodInfo.VodSeries vs = series.get(vodInfo.playIndex);
                return vs == null || vs.name == null ? "" : vs.name.trim();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private String buildEpisodeTitle(String name, String ep) {
        if (TextUtils.isEmpty(ep)) return name == null ? "" : name;
        if (ep.startsWith("第") || ep.startsWith("EP") || ep.startsWith("ep")) {
            return (name == null ? "" : name) + ep;
        }
        return (name == null ? "" : name) + " " + ep;
    }

    /** 预览实际使用的渲染方式是否为 TextureView（跨页面移动播放器仅在纹理渲染下安全）。 */
    private boolean previewUsesTextureRender() {
        try {
            JSONObject cfg = buildPlayerCfg();
            return cfg.optInt("pr", 0) == 0;
        } catch (Throwable ignored) {
            return MobilePlayerShare.isTextureRender();
        }
    }

    /** 请求当前剧集的播放地址并准备顶部预览（autoStart=true 时解析完成后自动播放）。 */
    private void requestPreviewUrl(boolean autoStart) {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag) || vodInfo.seriesMap == null) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) return;
        VodInfo.VodSeries vs = series.get(vodInfo.playIndex);
        final int seq = ++playRequestSeq;
        String oldPreviewKey = previewProgressKey;
        // 切换剧集 / 重新解析前先保存当前预览进度（此时 previewProgressKey 仍是旧剧集的 key）
        savePreviewProgress();
        if (inInlineFullscreen()) {
            // 全屏内切换剧集/线路：播放器继续留在全屏容器内，不能 release/搬回预览容器，
            // 否则全屏覆盖层会透出详情页预览的封面、标题与“开始缓存”提示（出现双标题）
            previewAutoStart = autoStart;
            // 全屏期间的加载反馈与超时由 MobilePlayOverlay 托管，这里不启动非全屏看门狗
            previewLoadingSinceMs = 0L;
            previewPrepared = false;
            previewStarted = false;
            previewNeedsParse = false;
            previewParseUrl = "";
            previewUrl = "";
            previewHeaders = null;
            previewDuration = 0;
            try {
                if (previewVideo != null && previewVideo.isPlaying()) previewVideo.pause();
            } catch (Throwable ignored) {
            }
            tvPreviewTitle.setText(MobileUi.titleLine(currentTitle(), vs.name));
            tvPreviewResolution.setText("");
            tvPreviewCur.setText("00:00");
            tvPreviewTotal.setText("00:00");
            sbPreviewProgress.setProgress(0);
            ivPreviewPlay.setImageResource(R.drawable.ic_mobile_play);
            previewProgressKey = buildPreviewProgressKey();
            if (!TextUtils.equals(oldPreviewKey, previewProgressKey)) {
                // 换集/换线：清空上一集弹幕源并重置弹幕控制器，等播放地址返回后重新搜索
                MobilePlayerShare.setDanmuSource("");
                if (danmuController != null) danmuController.reset();
            }
            inheritPreviewProgressIfNeeded();
            // 立即作废前面尚未返回的播放地址请求，旧线路结果不得抢占新线路
            sourceViewModel.cancelPlayRequest();
            if (playOverlay != null) playOverlay.onSwitchingEpisode();
            requestPlayUrlAsync(seq, sourceKey, vodInfo.playFlag, previewProgressKey, vs.url);
            return;
        }
        previewAutoStart = autoStart;
        previewPrepared = false;
        previewStarted = false;
        previewNeedsParse = false;
        previewParseUrl = "";
        previewUrl = "";
        previewHeaders = null;
        previewDuration = 0;
        releasePreview();
        tvPreviewTitle.setText(MobileUi.titleLine(currentTitle(), vs.name));
        tvPreviewResolution.setText("");
        tvPreviewCur.setText("00:00");
        tvPreviewTotal.setText("00:00");
        sbPreviewProgress.setProgress(0);
        ivPreviewPlay.setImageResource(R.drawable.ic_mobile_play);
        showPreviewPoster();
        previewProgressKey = buildPreviewProgressKey();
        if (!TextUtils.equals(oldPreviewKey, previewProgressKey)) {
            // 换集/换线：清空上一集弹幕源并重置弹幕控制器，等播放地址返回后重新搜索
            MobilePlayerShare.setDanmuSource("");
            if (danmuController != null) danmuController.reset();
        }
        inheritPreviewProgressIfNeeded();
        previewLoadingSinceMs = autoStart ? SystemClock.uptimeMillis() : 0L;
        previewStallRetries = 0;
        previewLastRestartAtMs = SystemClock.uptimeMillis();
        if (autoStart) startPreviewLoadingFeedback();
        sourceViewModel.cancelPlayRequest();
        requestPlayUrlAsync(seq, sourceKey, vodInfo.playFlag, previewProgressKey, vs.url);
    }

    /**
     * 播放地址请求：Spider 源（type=3）不再走 core 的单线程 spThreadPool（坏线路超时会阻塞后续所有切线路），
     * 改为 ui-mobile 侧独立并发请求 + 15s 超时 + 请求序号防旧结果抢占；API 源沿用 core。
     */
    private void requestPlayUrlAsync(final int seq, final String sourceKey, final String flag,
                                     final String progressKey, final String itemUrl) {
        handler.removeCallbacks(playAddressWatchdog);
        handler.postDelayed(playAddressWatchdog, 20000L);
        SourceBean bean = ApiConfig.get().getSource(sourceKey);
        if (bean == null || bean.getType() != 3) {
            sourceViewModel.getPlay(sourceKey, flag, progressKey, itemUrl, "");
            return;
        }
        playFetchExecutor.execute(new Runnable() {
            @Override
            public void run() {
                String json = "";
                try {
                    ExecutorService one = Executors.newSingleThreadExecutor();
                    try {
                        // getCSP 可能涉及同步加载/网络拉取脚本，必须一并放进超时保护内，
                        // 否则会阻塞后续切线路且 15s 超时形同虚设
                        Future<String> future = one.submit(new java.util.concurrent.Callable<String>() {
                            @Override
                            public String call() {
                                Spider sp = ApiConfig.get().getCSP(bean);
                                if (sp == null) return "";
                                return sp.playerContent(flag, itemUrl, ApiConfig.get().getVipParseFlags());
                            }
                        });
                        json = future.get(15L, TimeUnit.SECONDS);
                    } finally {
                        one.shutdownNow();
                    }
                } catch (Throwable ignored) {
                }
                final String resultJson = json;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != playRequestSeq || isFinishing() || isDestroyed()) return;
                        handler.removeCallbacks(playAddressWatchdog);
                        if (TextUtils.isEmpty(resultJson)) {
                            onPlayUrlFailed("播放地址获取失败，请切换线路重试");
                            return;
                        }
                        try {
                            JSONObject obj = normalizePlayResult(new JSONObject(resultJson));
                            obj.put("key", itemUrl);
                            obj.put("proKey", progressKey);
                            obj.put("subtKey", "");
                            obj.put("flag", flag);
                            handlePreviewPlayResult(obj);
                        } catch (Throwable t) {
                            onPlayUrlFailed("播放地址解析失败，请切换线路重试");
                        }
                    }
                });
            }
        });
    }

    /** 与 core SourceViewModel.normalizePlayerResult 一致的直链/代理协议归一化。 */
    private JSONObject normalizePlayResult(JSONObject result) {
        try {
            String playUrl = result.optString("playUrl", "");
            String url = result.optString("url", "");
            if (TextUtils.isEmpty(url)) return result;
            if (url.startsWith("[") && url.endsWith("]")) {
                JSONArray array = new JSONArray(url);
                for (int i = 0; i < array.length(); i++) {
                    Object item = array.get(i);
                    if (item instanceof String) {
                        String str = (String) item;
                        if (str.startsWith("proxy://")) str = DefaultConfig.checkReplaceProxy(str);
                        else if (str.startsWith("video://")) str = str.substring(8);
                        array.put(i, str);
                    }
                }
                result.put("url", array.toString());
                result.put("parse", 0);
                return result;
            }
            if (url.startsWith("video://")) {
                result.put("url", url.substring(8));
                result.put("parse", 1);
            } else if (url.startsWith("proxy://")) {
                result.put("url", DefaultConfig.checkReplaceProxy(url));
                result.put("parse", 0);
            } else if (playUrl.length() == 0 && DefaultConfig.isVideoFormat(url)
                    && !result.has("parse") && !result.has("jx")) {
                result.put("parse", 0);
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    /** 当前预览剧集对应的进度 key（与全屏播放页规则一致）。 */
    private String buildPreviewProgressKey() {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag) || vodInfo.seriesMap == null) return "";
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) return "";
        VodInfo.VodSeries vs = series.get(vodInfo.playIndex);
        return sourceKey + vodInfo.id + vodInfo.playFlag + vodInfo.playIndex + vs.name;
    }

    /** 详情页预览加载弹幕：优先复用已命中的共享弹幕源，否则按片名+集数在线搜索（搜索统一交给控制器）。 */
    private void updatePreviewDanmu() {
        // 共享弹幕控制器可能在全屏页离开时被统一销毁重建，这里按需重新获取
        if (danmuController == null || danmuController.isDestroyed()) {
            danmuController = MobilePlayerShare.getDanmuController(this);
            if (danmuController != null) danmuController.bind();
        }
        if (danmuController == null || vodInfo == null) return;
        if (!DanmuHelper.isOpen()) {
            danmuController.close();
            MobilePlayerShare.setDanmuVisible(false);
            return;
        }
        String shared = MobilePlayerShare.getDanmuSource();
        if (!TextUtils.isEmpty(shared)) {
            // 已加载过同一弹幕源时不重复解析，只确保处于启动状态（全屏返回时弹幕原样继续，零重载）
            if (!danmuController.hasDanmu()) {
                danmuController.check(shared);
            } else {
                danmuController.startIfReady();
            }
            return;
        }
        String name = currentTitle();
        if (TextUtils.isEmpty(name)) return;
        String episode = "";
        List<VodInfo.VodSeries> series = vodInfo.seriesMap == null ? null : vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
            episode = series.get(vodInfo.playIndex).name == null ? "" : series.get(vodInfo.playIndex).name;
        }
        danmuController.requestDanmuSource(name, episode, previewProgressKey);
    }

    /** 详情页换线前记录当前预览进度与当前集锚点。 */
    private void capturePreviewInheritProgress() {
        try {
            long saved = loadPreviewProgress();
            long cur = previewVideo == null ? 0 : Math.max(0, previewVideo.getCurrentPosition());
            inheritPreviewProgressKey = previewProgressKey;
            inheritPreviewProgress = Math.max(saved, cur);
            List<VodInfo.VodSeries> series = vodInfo == null || vodInfo.seriesMap == null ? null
                    : vodInfo.seriesMap.get(vodInfo.playFlag);
            long duration = 0;
            try {
                if (previewVideo != null) duration = previewVideo.getDuration();
            } catch (Throwable ignored) {
            }
            inheritPreviewAnchor = MobilePlayProgressSync.fromCurrent(series,
                    vodInfo == null ? -1 : vodInfo.playIndex, inheritPreviewProgress, duration);
        } catch (Throwable ignored) {
            inheritPreviewProgressKey = "";
            inheritPreviewProgress = 0;
            inheritPreviewAnchor = null;
        }
    }

    /** 详情页换线后把当前进度继承到新线路（不再要求清晰度/集名完全一致）。 */
    private void inheritPreviewProgressIfNeeded() {
        try {
            if (TextUtils.isEmpty(inheritPreviewProgressKey) || TextUtils.isEmpty(previewProgressKey)
                    || inheritPreviewProgressKey.equals(previewProgressKey) || inheritPreviewProgress <= 0) return;
            MobilePlayProgressSync.applyProgress(previewProgressKey, inheritPreviewProgress);
        } catch (Throwable ignored) {
        } finally {
            inheritPreviewProgressKey = "";
            inheritPreviewProgress = 0;
            inheritPreviewAnchor = null;
        }
    }

    private void handlePreviewPlayResult(JSONObject info) {
        if (info == null) {
            onPlayUrlFailed("播放地址获取失败，请切换线路重试");
            return;
        }
        if (vodInfo == null) return;
        // 播放器已移交给全屏播放页：忽略后台迟到的预览回调，避免抢占播放器
        if (handingToPlayer || MobilePlayerShare.OWNER_PLAY.equals(MobilePlayerShare.getOwner())) return;
        String msg = info.optString("msg", "");
        if (!TextUtils.isEmpty(msg)) {
            onPlayUrlFailed("该线路解析失败，请切换线路重试");
            return;
        }
        // 接口返回的弹幕文本（部分 Spider/接口会返回）：优先作为本集弹幕源
        String danmaku = info.optString("danmaku", "").trim();
        if (!TextUtils.isEmpty(danmaku)) {
            MobilePlayerShare.setDanmuSource(danmaku);
        }
        boolean parse = "1".equals(info.optString("parse", "1"));
        boolean jx = "1".equals(info.optString("jx", "0"));
        String playUrl = info.optString("playUrl", "");
        String url = extractUrl(info.opt("url"));
        if (TextUtils.isEmpty(url)) {
            onPlayUrlFailed("该线路无可用播放地址，请切换线路重试");
            return;
        }
        String direct = playUrl + url;
        previewParseUrl = direct;
        previewHeaders = extractHeaders(info);
        if ((parse || jx) && !DefaultConfig.isVideoFormat(direct)) {
            // 需要网页嗅探解析：预览不处理，全屏中可点击设置-解析触发解析
            previewNeedsParse = true;
            tvPreviewResolution.setText("[点击全屏播放]");
            updatePreviewDanmu();
            if (inInlineFullscreen() && playOverlay != null) {
                playOverlay.onEpisodeNeedsParse();
            } else {
                onPlayUrlFailed("该线路需解析，请切换线路或全屏后点「解析」");
            }
            return;
        }
        previewNeedsParse = false;
        previewUrl = direct;
        previewPrepared = true;
        previewLoadingSinceMs = SystemClock.uptimeMillis();
        previewStallRetries = 0;
        previewLastRestartAtMs = SystemClock.uptimeMillis();
        if (!inInlineFullscreen() && previewAutoStart) startPreviewLoadingFeedback();
        MobilePlayerShare.setContentKey(previewProgressKey);
        if (!MobilePlayerShare.OWNER_PLAY.equals(MobilePlayerShare.getOwner())) {
            MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_DETAIL);
        }
        MobilePlayerShare.setCurrentMedia(previewUrl, previewHeaders);
        applyPreviewPlayerCfg();
        if (inInlineFullscreen()) {
            // 全屏中换集/换线：不把播放器搬回预览容器，通知全屏控制层原地重建并播放新地址
            previewStarted = true;
            ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
            if (danmuController == null || danmuController.isDestroyed()) {
                danmuController = MobilePlayerShare.getDanmuController(this);
                if (danmuController != null) danmuController.bind();
            }
            updatePreviewDanmu();
            if (playOverlay != null) playOverlay.playSwitchedEpisode();
            return;
        }
        showPreviewVideo();
        try {
            // 使用与全屏播放页一致的进度 key，startPlay 时会自动读取缓存进度续播
            previewVideo.setProgressKey(previewProgressKey);
            if (previewHeaders != null && !previewHeaders.isEmpty()) {
                previewVideo.setUrl(previewUrl, previewHeaders);
            } else {
                previewVideo.setUrl(previewUrl);
            }
            if (previewAutoStart) {
                previewStarted = true;
                ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                updatePreviewLoading(false);
                previewVideo.start();
                startPreviewTicker();
            }
        } catch (Throwable ignored) {
        }
        updatePreviewDanmu();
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
            if (!cfg.has("pl")) cfg.put("pl", MobilePrefs.getInt(HawkConfig.PLAY_TYPE, 2));
            if (!cfg.has("pr")) cfg.put("pr", MobilePrefs.getInt(HawkConfig.PLAY_RENDER, 0));
            if (!cfg.has("ijk")) cfg.put("ijk", Hawk.get(HawkConfig.IJK_CODEC, "硬解码"));
            cfg.put("sc", MobilePlayerSettingsSheet.safeScale(
                    MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0)));
        } catch (Throwable ignored) {
        }
        return cfg;
    }

    private void applyPreviewPlayerCfg() {
        if (previewVideo == null) return;
        try {
            PlayerHelper.updateCfg(previewVideo, buildPlayerCfg());
        } catch (Throwable ignored) {
        }
    }

    /** 非全屏预览：双击画面暂停/播放，移除原单击暂停/播放；显式播放按钮仍保留。 */
    private void bindPreviewDoubleTap() {
        if (previewVideo == null) return;
        if (previewDoubleTapHelper == null) {
            previewDoubleTapHelper = new MobileDoubleTapHelper(this, new MobileDoubleTapHelper.Listener() {
                @Override
                public void onSingleTap() {
                    // 单击画面不再切换播放状态
                }

                @Override
                public void onDoubleTap() {
                    togglePreviewPlay();
                }
            });
        }
        final MobileDoubleTapHelper helper = previewDoubleTapHelper;
        helper.cancelPending();
        previewVideo.setClickable(true);
        previewVideo.setOnTouchListener(new View.OnTouchListener() {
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

    private void togglePreviewPlay() {
        if (vodInfo == null || vodInfo.seriesMap == null || vodInfo.seriesMap.isEmpty()) {
            MobileUi.toast(this, "该影片暂无可播放地址");
            return;
        }
        if (!previewPrepared) {
            if (previewNeedsParse) {
                playCurrent(true);
            } else {
                requestPreviewUrl(true);
            }
            return;
        }
        if (previewVideo == null) return;
        try {
            if (previewVideo.isPlaying()) {
                previewVideo.pause();
                previewStarted = false;
            } else {
                int state = previewVideo.getCurrentPlayState();
                if (state == VideoView.STATE_IDLE) {
                    requestPreviewUrl(true);
                    return;
                }
                if (state == VideoView.STATE_PLAYBACK_COMPLETED
                        || state == VideoView.STATE_ERROR) {
                    // 播放完成/出错后 start()/resume() 无效，需要 replay 重新准备数据源
                    previewVideo.replay(true);
                } else if (state == VideoView.STATE_PAUSED) {
                    previewVideo.resume();
                } else {
                    previewVideo.start();
                }
                previewStarted = true;
                ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                startPreviewTicker();
            }
        } catch (Throwable ignored) {
        }
    }

    private void startPreviewTicker() {
        handler.removeCallbacks(previewTicker);
        handler.post(previewTicker);
    }

    private void updatePreviewProgress() {
        if (previewVideo == null || !previewPrepared) return;
        try {
            long pos = previewVideo.getCurrentPosition();
            if (previewDuration <= 0) previewDuration = previewVideo.getDuration();
            if (previewDuration > 0) {
                sbPreviewProgress.setMax((int) previewDuration);
                if (!previewSeeking) {
                    sbPreviewProgress.setProgress((int) Math.max(0, Math.min(pos, previewDuration)));
                    tvPreviewCur.setText(MobileUi.formatTime(pos));
                }
            }
            int[] size = previewVideo.getVideoSize();
            if (size != null && size.length >= 2 && size[0] > 0 && size[1] > 0) {
                tvPreviewResolution.setText("[" + size[0] + "X" + size[1] + "]");
            }
            // 播放过程中定期落盘统一锚点，保证随时切源/快搜都能拿到准确进度
            long now = SystemClock.uptimeMillis();
            if (previewStarted && pos > 0 && now - lastPreviewAnchorSaveAt >= 5000L) {
                lastPreviewAnchorSaveAt = now;
                saveUnifiedAnchor(pos);
            }
        } catch (Throwable ignored) {
        }
    }

    private void releasePreview() {
        handler.removeCallbacks(previewTicker);
        if (previewVideo != null) {
            try {
                // 先解除播放器对共享弹幕视图的持有，避免 release 时把共享弹幕一起释放
                previewVideo.setDanmuView(null);
                previewVideo.release();
            } catch (Throwable ignored) {
            }
            if (danmuController != null) danmuController.bind();
        }
    }

    private void seekPreview(long positionMs, boolean resume) {
        if (previewVideo == null || !previewPrepared) return;
        try {
            int state = previewVideo.getCurrentPlayState();
            if (state == VideoView.STATE_PLAYBACK_COMPLETED
                    || state == VideoView.STATE_ERROR
                    || state == VideoView.STATE_IDLE) {
                // 播放完成后 seekTo()/start() 均不生效，统一 replay 重新准备
                previewVideo.replay(true);
                previewStarted = true;
                ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                startPreviewTicker();
                return;
            }
            previewVideo.seekTo(Math.max(0, positionMs));
            if (resume) {
                previewVideo.start();
                previewStarted = true;
                ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                startPreviewTicker();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 读取当前预览剧集已缓存的播放进度（与全屏播放页共用）。 */
    private long loadPreviewProgress() {
        if (TextUtils.isEmpty(previewProgressKey)) return 0;
        try {
            Object value = CacheManager.getCache(MD5.string2MD5(previewProgressKey));
            if (value instanceof Long) return (Long) value;
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** 保存当前预览播放进度到共享缓存，并同步写入统一进度锚点。 */
    private void savePreviewProgress() {
        if (previewVideo == null || !previewPrepared || TextUtils.isEmpty(previewProgressKey)) return;
        try {
            long pos = previewVideo.getCurrentPosition();
            if (pos > 0) {
                CacheManager.save(MD5.string2MD5(previewProgressKey), pos);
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
                if (previewVideo != null) duration = previewVideo.getDuration();
            } catch (Throwable ignored) {
            }
            int year = vodInfo.year > 0 ? vodInfo.year : (mVideo == null ? 0 : mVideo.year);
            MobilePlayProgressSync.save(currentTitle(), year, itemName,
                    vodInfo.playIndex, total, pos, duration);
        } catch (Throwable ignored) {
        }
    }

    /** 预览播放时同步写入观看历史（与全屏播放共用同一份历史记录）。 */
    private void savePreviewHistory() {
        if (!previewStarted) return;
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        try {
            List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
            if (series != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < series.size()) {
                vodInfo.playNote = series.get(vodInfo.playIndex).name;
            }
            vodInfo.sourceKey = sourceKey;
            RoomDataManger.insertVodRecord(sourceKey, vodInfo);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 从共享进度缓存同步预览播放器：退出全屏返回详情页后，
     * 预览进度与全屏播放进度保持一致，必要时继续播放。
     */
    private void syncPreviewProgress(boolean resume) {
        if (previewVideo == null || !previewPrepared) return;
        try {
            int state = previewVideo.getCurrentPlayState();
            if (state == VideoView.STATE_IDLE) {
                // 播放器尚未真正启动：start() 内部会自动读取缓存进度
                if (resume) {
                    previewVideo.start();
                    previewStarted = true;
                    ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                    startPreviewTicker();
                }
                return;
            }
            long saved = loadPreviewProgress();
            if (saved > 0) {
                long dur = previewVideo.getDuration();
                if (dur <= 0) dur = previewDuration;
                // 已接近结尾的进度视为播完，从头开始
                if (dur > 0 && saved >= dur - 1000) saved = 0;
                if (saved > 0) {
                    previewVideo.seekTo(saved);
                    if (tvPreviewCur != null) tvPreviewCur.setText(MobileUi.formatTime(saved));
                    if (sbPreviewProgress != null && dur > 0) {
                        sbPreviewProgress.setProgress((int) Math.min(saved, dur));
                    }
                }
            }
            if (resume) {
                if (state == VideoView.STATE_PAUSED) {
                    previewVideo.resume();
                } else if (state == VideoView.STATE_PLAYBACK_COMPLETED) {
                    previewVideo.replay(false);
                } else {
                    previewVideo.start();
                }
                previewStarted = true;
                ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                startPreviewTicker();
            }
        } catch (Throwable ignored) {
        }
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

    private HashMap<String, String> extractHeaders(JSONObject info) {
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

    /* ==================== 线路 / 选集 / 收藏 ==================== */

    /** 正序 / 倒序切换：仅翻转列表顺序，不重新请求播放地址、不重启播放器，保证播放不卡顿、进度不丢失。 */
    private void toggleReverse() {
        if (vodInfo == null || vodInfo.seriesMap == null || vodInfo.seriesMap.isEmpty()) return;
        List<VodInfo.VodSeries> before = vodInfo.seriesMap.get(vodInfo.playFlag);
        int oldIndex = vodInfo.playIndex;
        int oldSize = before == null ? 0 : before.size();
        String oldKey = previewProgressKey;
        vodInfo.reverseSort = !vodInfo.reverseSort;
        vodInfo.reverse();
        // Collections.reverse 把原第 i 集移动到 size-1-i，同步映射 playIndex，避免播放集跳变
        if (oldSize > 0) {
            vodInfo.playIndex = Math.max(0, Math.min(oldSize - 1 - oldIndex, oldSize - 1));
        }
        refreshFlags();
        refreshSeries();
        // 列表倒序后当前集索引变化：把进度缓存迁移到新索引对应的 key，并同步共享播放器 contentKey，
        // 这样后续进入全屏仍能无缝接管同一进度，不会回到片头
        String newKey = buildPreviewProgressKey();
        if (!TextUtils.isEmpty(newKey) && !TextUtils.equals(oldKey, newKey)) {
            try {
                Object saved = TextUtils.isEmpty(oldKey) ? null : CacheManager.getCache(MD5.string2MD5(oldKey));
                if (saved instanceof Long && (Long) saved > 0
                        && CacheManager.getCache(MD5.string2MD5(newKey)) == null) {
                    CacheManager.save(MD5.string2MD5(newKey), (Long) saved);
                }
            } catch (Throwable ignored) {
            }
            previewProgressKey = newKey;
            if (previewVideo != null && MobilePlayerShare.peek() == previewVideo
                    && MobilePlayerShare.OWNER_DETAIL.equals(MobilePlayerShare.getOwner())) {
                MobilePlayerShare.setContentKey(newKey);
            }
        }
        // 持久化倒序状态与当前集，返回详情页/重新进入时保持一致
        try {
            if (!TextUtils.isEmpty(vodInfo.playFlag)) {
                List<VodInfo.VodSeries> s = vodInfo.seriesMap.get(vodInfo.playFlag);
                if (s != null && vodInfo.playIndex >= 0 && vodInfo.playIndex < s.size()) {
                    vodInfo.playNote = s.get(vodInfo.playIndex).name;
                }
            }
            vodInfo.sourceKey = sourceKey;
            RoomDataManger.insertVodRecord(sourceKey, vodInfo);
        } catch (Throwable ignored) {
        }
        MobileUi.toast(this, vodInfo.reverseSort ? "已切换为倒序" : "已切换为正序");
    }

    @Override
    public void switchFlag(int position) {
        if (vodInfo == null || vodInfo.seriesFlags == null || position < 0 || position >= vodInfo.seriesFlags.size()) return;
        String newFlag = vodInfo.seriesFlags.get(position).name;
        if (newFlag == null || newFlag.equals(vodInfo.playFlag)) return;
        capturePreviewInheritProgress();
        boolean wasStarted = previewStarted || previewAutoStart;
        int oldIndex = vodInfo.playIndex;
        List<VodInfo.VodSeries> newList = vodInfo.seriesMap.get(newFlag);
        vodInfo.playFlag = newFlag;
        vodInfo.playIndex = MobilePlayProgressSync.findBestItemIndex(newList, inheritPreviewAnchor, oldIndex);
        refreshFlags();
        refreshSeries();
        updateSourceInfo();
        requestPreviewUrl(wasStarted);
    }

    @Override
    public void selectSeries(int position) {
        if (vodInfo == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || position < 0 || position >= series.size()) return;
        MobilePlayProgressSync.clearSuppression();
        vodInfo.playIndex = position;
        refreshSeries();
        requestPreviewUrl(true);
        if (scrollContent != null) scrollContent.scrollTo(0, 0);
    }

    private void playCurrent() {
        playCurrent(false);
    }

    private void playCurrent(boolean fullscreen) {
        if (vodInfo == null || vodInfo.seriesMap == null || TextUtils.isEmpty(vodInfo.playFlag)) return;
        List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(vodInfo.playFlag);
        if (series == null || series.isEmpty() || vodInfo.playIndex < 0 || vodInfo.playIndex >= series.size()) return;
        vodInfo.playNote = series.get(vodInfo.playIndex).name;
        MobilePlayerSettingsSheet.syncVodPlayerCfg(vodInfo);
        App.getInstance().setVodInfo(vodInfo);
        RoomDataManger.insertVodRecord(sourceKey, vodInfo);
        // 进入全屏前落盘预览进度，确保全屏后从同一位置续播
        savePreviewProgress();
        if (fullscreen) {
            enterInlineFullscreen();
            return;
        }
        boolean share = fullscreen && previewPrepared && previewVideo != null
                && !TextUtils.isEmpty(previewUrl)
                && previewUsesTextureRender()
                && MobilePlayerShare.peek() == previewVideo
                && MobilePlayerShare.isUsableFor(previewProgressKey);
        if (share) {
            // 把正在播放的预览播放器移交给全屏播放页：不重新解析地址、不重新缓冲，画面无缝延续
            try {
                if (previewVideo.getWidth() > 0 && previewVideo.getHeight() > 0) {
                    android.graphics.Bitmap frame = previewVideo.doScreenShot();
                    if (frame != null && ivPreviewPoster != null) {
                        ivPreviewPoster.setImageBitmap(frame);
                        ivPreviewPoster.setVisibility(View.VISIBLE);
                    }
                }
            } catch (Throwable ignored) {
            }
            MobilePlayerShare.setContentKey(previewProgressKey);
            MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_PLAY);
            MobilePlayerShare.setHandingOff(true);
            MobilePlayerShare.setCurrentMedia(previewUrl, previewHeaders);
            // 记录当前播放/暂停状态，全屏页按该状态接管，不自动改变
            MobilePlayerShare.setPlayWhenReady(previewStarted || previewVideo.isPlaying());
            handingToPlayer = true;
        } else {
            handingToPlayer = false;
            MobilePlayerShare.setHandingOff(false);
            if (previewVideo != null && previewVideo.isPlaying()) {
                try {
                    previewVideo.pause();
                } catch (Throwable ignored) {
                }
            }
        }
        startActivity(MobilePlayActivity.createIntent(this, fullscreen));
        com.luoqi.mobile.util.MobilePlayerAnim.applyFullscreenTransition(this);
    }

    /** 单 Activity 内全屏：在当前详情页内连续展开播放器与弹幕，不启动独立全屏 Activity。 */
    private void enterInlineFullscreen() {
        if (previewVideo == null || previewContainer == null) return;
        try {
            if (previewVideo.getWidth() > 0 && previewVideo.getHeight() > 0) {
                android.graphics.Bitmap frame = previewVideo.doScreenShot();
                if (frame != null && ivPreviewPoster != null) {
                    ivPreviewPoster.setImageBitmap(frame);
                    ivPreviewPoster.setVisibility(View.VISIBLE);
                }
            }
        } catch (Throwable ignored) {
        }
        final MobileFullscreenHost host = MobileFullscreenHost.install(this);
        if (host == null) return;
        fullscreenHost = host;
        MobileFullscreenHost.Callback cb = new MobileFullscreenHost.Callback() {
            @Override
            public void onEntered(android.widget.FrameLayout overlayRoot) {
                if (isFinishing() || isDestroyed()) return;
                playOverlay = new MobilePlayOverlay(MobileDetailActivity.this, host, MobileDetailActivity.this);
                playOverlay.onEntered();
            }

            @Override
            public void onExitStart() {
                if (playOverlay != null) {
                    playOverlay.destroy();
                    playOverlay = null;
                }
                if (ivPreviewPoster != null) ivPreviewPoster.setVisibility(View.GONE);
            }

            @Override
            public void onRestored() {
                if (!isFinishing() && !isDestroyed()) bindPreviewDoubleTap();
            }

            @Override
            public void onRestoreState() {
                if (isFinishing() || isDestroyed()) return;
                if (playOverlay != null) playOverlay.restoreAfterResume();
            }
        };
        host.enter(previewContainer, previewVideo, danmuView, cb);
        rotation.enterFullscreen(true);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        MobileUi.resetWindowTransform(this);
        // 系统锁屏/熄屏期间上报的方向变化不代表用户握持方向，不能据此自动收起全屏
        if (!activityResumed || !isScreenInteractive()) return;
        boolean full = fullscreenHost != null && fullscreenHost.isFullscreen();
        boolean landscape = newConfig.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        MobilePlaybackRotation.Action action = rotation.onTilt(
                MobilePlaybackRotation.tiltFromOrientation(newConfig.orientation),
                full, previewPrepared, true);
        if (action == MobilePlaybackRotation.Action.COLLAPSE && playOverlay != null) {
            rotation.leaveFullscreen(landscape);
            playOverlay.exitFullscreen();
        } else if (action == MobilePlaybackRotation.Action.EXPAND && !full && previewPrepared) {
            enterInlineFullscreen();
        }
    }

    @Override
    public VodInfo vodInfo() {
        return vodInfo;
    }

    @Override
    public String sourceKey() {
        return sourceKey;
    }

    @Override
    public MyVideoView videoView() {
        return previewVideo;
    }

    @Override
    public DanmakuView danmuView() {
        return danmuView;
    }

    @Override
    public MobileDanmuController danmuController() {
        return danmuController;
    }

    @Override
    public String currentPlayUrl() {
        return previewUrl;
    }

    @Override
    public HashMap<String, String> currentHeaders() {
        return previewHeaders;
    }

    @Override
    public void togglePlay() {
        togglePreviewPlay();
    }

    @Override
    public void showDanmuOptions() {
        if (danmuController == null || danmuController.isDestroyed()) {
            danmuController = MobilePlayerShare.getDanmuController(this);
        }
        // 与「设置-弹幕」对齐的面板：行数/速度/透明度/字号/随机颜色/偏移/重新匹配/手动搜索
        // 全屏时把右侧抽屉交给手动搜索弹幕源复用，避免再弹底部大窗
        MobileDanmuSettingsDialog.show(this, danmuController, currentTitle(), currentEpisodeTitle(),
                playOverlay != null ? playOverlay.sideMenu() : null);
    }

    @Override
    public void onExitFullscreen() {
        rotation.leaveFullscreen(getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE);
        savePreviewProgress();
    }

    /**
     * 从全屏播放页返回时接管共享播放器：直接把播放器挂回预览容器继续播放，
     * 不重新请求地址、不重新缓冲，退出全屏也能无缝衔接。
     */
    private boolean tryAdoptSharedPlayer() {
        if (TextUtils.isEmpty(previewProgressKey)) return false;
        if (previewVideo == null) previewVideo = MobilePlayerShare.getOrCreate(this);
        if (previewVideo == null || previewContainer == null) return false;
        if (previewVideo.getParent() == previewContainer) return false;
        if (!previewUsesTextureRender()) return false;
        if (!MobilePlayerShare.isUsableFor(previewProgressKey)) return false;
        handingToPlayer = false;
        // 先显示退出全屏时的画面截图占位，播放器重新挂载后的下一帧再切回视频，避免黑帧
        if (ivPreviewPoster != null && ivPreviewPoster.getDrawable() != null) {
            ivPreviewPoster.setVisibility(View.VISIBLE);
        }
        MobilePlayerShare.attach(previewContainer, previewVideo);
        MobilePlayerShare.attachDanmu(previewContainer);
        MobilePlayerShare.setDanmuVisible(true);
        MobilePlayerShare.setOwner(MobilePlayerShare.OWNER_DETAIL);
        MobilePlayerShare.setHandingOff(false);
        // 播放器交还详情页后，把共享弹幕视图重新绑定到共享播放器
        if (danmuController != null && !danmuController.isDestroyed()) danmuController.bind();
        if (TextUtils.isEmpty(previewUrl)) {
            previewUrl = MobilePlayerShare.getCurrentUrl();
            previewHeaders = MobilePlayerShare.getCurrentHeaders();
        }
        previewPrepared = true;
        // 接管时不再自动起播，严格沿用全屏页退出时的播放/暂停状态
        previewAutoStart = false;
        boolean playWhenReady = MobilePlayerShare.isPlayWhenReady();
        try {
            previewVideo.setProgressKey(previewProgressKey);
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
        previewStarted = playWhenReady;
        if (previewContainer != null) {
            previewContainer.post(new Runnable() {
                @Override
                public void run() {
                    showPreviewVideo();
                    if (ivPreviewPoster != null) {
                        ivPreviewPoster.setImageDrawable(null);
                    }
                }
            });
        } else {
            showPreviewVideo();
            if (ivPreviewPoster != null) {
                ivPreviewPoster.setImageDrawable(null);
            }
        }
        ivPreviewPlay.setImageResource(previewStarted ? R.drawable.ic_mobile_pause : R.drawable.ic_mobile_play);
        previewDuration = previewVideo.getDuration();
        if (previewDuration > 0 && tvPreviewTotal != null) {
            tvPreviewTotal.setText(MobileUi.formatTime(previewDuration));
        }
        updatePreviewProgress();
        if (previewStarted) startPreviewTicker();
        // 全屏页可能切换过剧集：同步预览标题（名称 · 集数），并加载/继续显示弹幕
        if (tvPreviewTitle != null) tvPreviewTitle.setText(MobileUi.titleLine(currentTitle(), currentEpisodeName()));
        updatePreviewDanmu();
        if (danmuController != null) danmuController.startIfReady();
        return true;
    }

    private String currentTitle() {
        if (vodInfo != null && !TextUtils.isEmpty(vodInfo.name)) return vodInfo.name;
        if (mVideo != null && !TextUtils.isEmpty(mVideo.name)) return mVideo.name;
        return vodName;
    }

    private void toggleCollect() {
        if (vodInfo == null) return;
        if (RoomDataManger.isVodCollect(sourceKey, vodId)) {
            RoomDataManger.deleteVodCollect(sourceKey, vodInfo);
            MobileUi.toast(this, "已取消收藏");
        } else {
            RoomDataManger.insertVodCollect(sourceKey, vodInfo);
            MobileUi.toast(this, "已加入收藏");
        }
        updateCollectText();
    }

    private void updateCollectText() {
        boolean collect = RoomDataManger.isVodCollect(sourceKey, vodId);
        tvCollect.setText(collect ? "已收藏" : "加入收藏");
        if (collect) {
            tvCollect.setBackgroundResource(R.drawable.mobile_bg_collect_pill_on);
            tvCollect.setTextColor(ContextCompat.getColor(this, R.color.mobile_primary));
        } else {
            tvCollect.setBackgroundResource(R.drawable.mobile_bg_collect_pill);
            tvCollect.setTextColor(ContextCompat.getColor(this, R.color.mobile_white));
        }
    }

    /* ==================== 播放器设置 ==================== */

    private boolean inInlineFullscreen() {
        return fullscreenHost != null && fullscreenHost.isFullscreen();
    }

    /** 屏幕是否处于亮屏可交互状态：锁屏/熄屏期间忽略方向变化，避免全屏被误收起。 */
    private boolean isScreenInteractive() {
        try {
            android.os.PowerManager pm =
                    (android.os.PowerManager) getSystemService(android.content.Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * 内核切换 / 卡死自愈：重建共享播放器实例（全新解码器与渲染视图），复用弹幕控制器与当前媒体信息。
     * 旧 IjkPlayer.release() 异步释放，原地复用同一个 VideoView 会与新解码器竞争导致卡死。
     */
    private MyVideoView rebuildSharedPlayer() {
        if (previewVideo != null && previewStateListener != null) {
            try {
                previewVideo.removeOnStateChangeListener(previewStateListener);
            } catch (Throwable ignored) {
            }
        }
        MyVideoView fresh = MobilePlayerShare.recreate(this);
        if (fresh == null) return null;
        previewVideo = fresh;
        initPreviewPlayer();
        applyPreviewPlayerCfg();
        fresh.setProgressKey(previewProgressKey);
        return fresh;
    }

    /** 供全屏控制层在切换内核/卡死自愈时重建播放器并重新挂载到全屏容器。 */
    @Override
    public MyVideoView rebuildPlayer() {
        return rebuildSharedPlayer();
    }

    /** 重播前清理当前集进度缓存，确保重建后的播放器从头开始播放。 */
    @Override
    public void clearCurrentProgress() {
        if (TextUtils.isEmpty(previewProgressKey)) return;
        try {
            CacheManager.save(MD5.string2MD5(previewProgressKey), 0L);
        } catch (Throwable ignored) {
        }
        MobilePlayProgressSync.clearSuppression();
    }

    /**
     * 设置面板「解析」：对当前地址重新走网页嗅探/解析，成功后原地播放。
     * 全屏中不退出全屏，解析成功后直接在全屏容器内重建播放器加载新直链。
     */
    @Override
    public void reparseCurrent() {
        String target = previewParseUrl;
        if (TextUtils.isEmpty(target)) target = previewUrl;
        if (TextUtils.isEmpty(target)) {
            MobileUi.toast(this, "当前没有可解析的播放地址");
            return;
        }
        if (DefaultConfig.isVideoFormat(target)) {
            MobileUi.toast(this, "当前已是直链，无需解析");
            return;
        }
        final HashMap<String, String> headers = previewHeaders;
        MobileUi.toast(this, "正在解析播放地址…");
        if (playOverlay != null) playOverlay.showParseTip();
        if (parseHelper != null) {
            try {
                parseHelper.destroy();
            } catch (Throwable ignored) {
            }
        }
        parseHelper = new MobileParseHelper(this);
        ParseBean defaultParse = MobileParseHelper.getDefaultParseBean();
        parseHelper.parseWithBean(defaultParse, target, headers, new MobileParseHelper.Callback() {
            @Override
            public void onResult(String url) {
                if (isFinishing() || isDestroyed()) return;
                if (TextUtils.isEmpty(url)) {
                    if (playOverlay != null) playOverlay.hideParseTip();
                    MobileUi.toast(MobileDetailActivity.this, "解析失败，请切换线路或站点");
                    return;
                }
                previewUrl = url;
                previewHeaders = headers;
                previewParseUrl = "";
                previewNeedsParse = false;
                previewPrepared = true;
                MobilePlayerShare.setContentKey(previewProgressKey);
                MobilePlayerShare.setCurrentMedia(previewUrl, previewHeaders);
                applyPreviewPlayerCfg();
                if (inInlineFullscreen()) {
                    previewStarted = true;
                    if (playOverlay != null) playOverlay.playSwitchedEpisode();
                    return;
                }
                showPreviewVideo();
                try {
                    previewVideo.setProgressKey(previewProgressKey);
                    if (previewHeaders != null && !previewHeaders.isEmpty()) {
                        previewVideo.setUrl(previewUrl, previewHeaders);
                    } else {
                        previewVideo.setUrl(previewUrl);
                    }
                    int state = previewVideo.getCurrentPlayState();
                    if (state == VideoView.STATE_ERROR || state == VideoView.STATE_PLAYBACK_COMPLETED) {
                        previewVideo.replay(false);
                    } else {
                        previewVideo.start();
                    }
                    previewStarted = true;
                    ivPreviewPlay.setImageResource(R.drawable.ic_mobile_pause);
                    startPreviewTicker();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 全屏下切换播放内核：与非全屏一致重新请求当前剧集地址后再播放。
     * 部分站点的播放地址是一次性/时效性的，直接复用当前地址会导致新内核加载失败卡住；
     * 地址返回后由 handlePreviewPlayResult 走全屏分支原地重建播放器，不退出全屏。 */
    private void reloadPlayerForOptionChange() {
        requestPreviewUrl(true);
    }

    @Override
    public void applyPlayerOption(int option) {
        MobilePlayerSettingsSheet.applyPlayerOption(option);
        syncVodCfg();
        updateActionPlayerLabel();
        if (inInlineFullscreen()) {
            reloadPlayerForOptionChange();
            return;
        }
        boolean wasStarted = previewStarted || previewAutoStart;
        // 预览态切换内核同样重建播放器实例，避免旧 IJK 异步释放污染新解码器
        rebuildSharedPlayer();
        requestPreviewUrl(wasStarted);
    }

    @Override
    public void syncPlayerCfg() {
        syncVodCfg();
        updateActionPlayerLabel();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        // 「导入本地字幕」的应用内文件浏览器：授权后自动重新打开
        MobileSubtitleLocalPicker.onPermissionResult(this, requestCode, permissions, grantResults);
    }

    @Override
    public void cyclePlayer() {
        int next = (MobilePlayerSettingsSheet.getPlayerOption() + 1) % 3;
        MobilePlayerSettingsSheet.applyPlayerOption(next);
        syncVodCfg();
        updateActionPlayerLabel();
        MobileUi.toast(this, "播放器：" + MobilePlayerSettingsSheet.getPlayerLabel());
        if (inInlineFullscreen()) {
            reloadPlayerForOptionChange();
            return;
        }
        boolean wasStarted = previewStarted || previewAutoStart;
        rebuildSharedPlayer();
        requestPreviewUrl(wasStarted);
    }

    private void showSettingsSheet() {
        MobilePlayerSettingsSheet.show(this, false, false, new MobilePlayerSettingsSheet.Listener() {
            @Override
            public void onPlayerChanged(int option) {
                MobilePlayerSettingsSheet.applyPlayerOption(option);
                syncVodCfg();
                updateActionPlayerLabel();
                if (inInlineFullscreen()) {
                    reloadPlayerForOptionChange();
                    return;
                }
                boolean wasStarted = previewStarted || previewAutoStart;
                rebuildSharedPlayer();
                requestPreviewUrl(wasStarted);
            }

            @Override
            public void onScaleChanged(int scale) {
                MobilePlayerSettingsSheet.setScale(scale);
                syncVodCfg();
                if (previewVideo != null) {
                    try {
                        previewVideo.setScreenScaleType(MobilePlayerSettingsSheet.safeScale(scale));
                    } catch (Throwable ignored) {
                    }
                }
                MobileUi.toast(MobileDetailActivity.this, "画面缩放：" + PlayerHelper.getScaleName(scale));
            }

            @Override
            public void onSpeedChanged(float speed) {
                MobilePlayerSettingsSheet.setSpeed(speed);
                if (previewVideo != null) {
                    try {
                        previewVideo.setSpeed(speed);
                    } catch (Throwable ignored) {
                    }
                }
                MobileUi.toast(MobileDetailActivity.this, "倍速播放：" + speed + "x");
            }

            @Override
            public void onAction(int action) {
                switch (action) {
                    case MobilePlayerSettingsSheet.ACTION_INTRO:
                    case MobilePlayerSettingsSheet.ACTION_REPLAY:
                        if (previewPrepared) {
                            seekPreview(0, true);
                        } else {
                            requestPreviewUrl(true);
                        }
                        break;
                    case MobilePlayerSettingsSheet.ACTION_OUTRO:
                        if (previewPrepared) {
                            seekPreview(Math.max(0, previewDuration - 120000), true);
                        } else {
                            requestPreviewUrl(true);
                        }
                        break;
                    case MobilePlayerSettingsSheet.ACTION_REFRESH:
                        requestPreviewUrl(previewStarted || previewAutoStart);
                        break;
                    default:
                        break;
                }
            }
        });
    }

    private void syncVodCfg() {
        if (vodInfo == null) return;
        MobilePlayerSettingsSheet.syncVodPlayerCfg(vodInfo);
        try {
            RoomDataManger.insertVodRecord(sourceKey, vodInfo);
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 快搜 ==================== */

    private void showQuickSearchSheet() {
        final String word = currentTitle();
        if (TextUtils.isEmpty(word)) {
            MobileUi.toast(this, "暂无片名，无法快搜");
            return;
        }
        // 快搜前落盘当前进度与统一锚点，供新站点详情页恢复同一集和进度
        savePreviewProgress();
        if (quickDialog != null && quickDialog.isShowing()) return;
        View content;
        try {
            content = LayoutInflater.from(this).inflate(R.layout.dialog_mobile_quick_search, null, false);
        } catch (Throwable t) {
            MobileUi.toast(this, "无法打开快搜");
            return;
        }
        TextView tvTitle = content.findViewById(R.id.tv_quick_title);
        tvTitle.setText("搜索 " + word);
        tvQuickStatus = content.findViewById(R.id.tv_quick_status);
        tvQuickStatus.setText("正在搜索…");
        RecyclerView rv = content.findViewById(R.id.rv_quick_results);
        int h = (int) (getResources().getDisplayMetrics().heightPixels * 0.58f);
        rv.getLayoutParams().height = h;
        rv.requestLayout();
        quickAdapter = new QuickSearchAdapter();
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setAdapter(quickAdapter);
        quickAdapter.setOnItemClickListener(new QuickSearchAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Movie.Video video) {
                if (video == null) return;
                if (TextUtils.isEmpty(video.id) || TextUtils.isEmpty(video.sourceKey)) {
                    MobileUi.toast(MobileDetailActivity.this, "该资源缺少播放信息");
                    return;
                }
                savePreviewProgress();
                dismissQuickSearch();
                startActivity(MobileDetailActivity.createIntent(MobileDetailActivity.this,
                        video.sourceKey, video.id, video.name, video.pic));
                finish();
            }
        });
        quickDialog = MobileUi.bottomSheet(this, content);
        if (quickDialog == null) return;
        quickDialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                cancelQuickSearch();
                quickDialog = null;
            }
        });
        startQuickSearch(word);
    }

    private void startQuickSearch(String word) {
        cancelQuickSearch();
        quickWord = word;
        quickToken = "qs_" + (++quickSeq);
        if (quickAdapter != null) quickAdapter.clear();
        quickPending.clear();
        List<SourceBean> list = new ArrayList<>();
        try {
            List<SourceBean> all = new ArrayList<>(ApiConfig.get().getSourceBeanList());
            SourceBean home = ApiConfig.get().getHomeSourceBean();
            if (home != null) {
                all.remove(home);
                all.add(0, home);
            }
            HashMap<String, String> selected = MobileSearchHelper.getSourcesForSearch();
            for (SourceBean bean : all) {
                if (bean == null || !bean.isSearchable() || !bean.isQuickSearch()) continue;
                if (selected != null && !selected.isEmpty() && !selected.containsKey(bean.getKey())) continue;
                list.add(bean);
            }
        } catch (Throwable ignored) {
        }
        if (list.isEmpty()) {
            if (tvQuickStatus != null) tvQuickStatus.setText("没有可用的快搜源");
            return;
        }
        for (SourceBean bean : list) quickPending.add(bean.getKey());
        final String token = quickToken;
        quickExecutor = Executors.newFixedThreadPool(5);
        for (final SourceBean bean : list) {
            try {
                quickExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            sourceViewModel.getQuickSearch(bean.getKey(), quickWord, token);
                        } catch (Throwable ignored) {
                        }
                    }
                });
            } catch (Throwable t) {
                quickPending.remove(bean.getKey());
            }
        }
        updateQuickStatus();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onQuickSearchResult(RefreshEvent event) {
        if (event == null || event.type != RefreshEvent.TYPE_QUICK_SEARCH_RESULT) return;
        AbsXml absXml = event.obj instanceof AbsXml ? (AbsXml) event.obj : null;
        if (absXml == null || quickAdapter == null) return;
        if (TextUtils.isEmpty(quickToken) || !quickToken.equals(absXml.searchToken)) return;
        String key = absXml.sourceKey == null ? "" : absXml.sourceKey;
        quickPending.remove(key);
        List<Movie.Video> added = new ArrayList<>();
        if (absXml.movie != null && absXml.movie.videoList != null) {
            for (Movie.Video video : absXml.movie.videoList) {
                if (video == null) continue;
                if (TextUtils.isEmpty(video.sourceKey)) video.sourceKey = key;
                // 排除当前正在查看的影片自身
                if (TextUtils.equals(video.sourceKey, sourceKey) && TextUtils.equals(video.id, vodId)) continue;
                added.add(video);
            }
        }
        if (!added.isEmpty()) quickAdapter.addData(added);
        updateQuickStatus();
    }

    private void updateQuickStatus() {
        if (tvQuickStatus == null || quickAdapter == null) return;
        if (quickAdapter.size() > 0) {
            String text = "共找到 " + quickAdapter.size() + " 个相关结果";
            if (!quickPending.isEmpty()) text += "…";
            tvQuickStatus.setText(text);
        } else if (quickPending.isEmpty()) {
            tvQuickStatus.setText("未找到相关资源，换个片名试试");
        } else {
            tvQuickStatus.setText("正在搜索…");
        }
    }

    private void cancelQuickSearch() {
        try {
            OkGo.getInstance().cancelTag("quick_search");
        } catch (Throwable ignored) {
        }
        if (quickExecutor != null) {
            try {
                quickExecutor.shutdownNow();
            } catch (Throwable ignored) {
            }
            quickExecutor = null;
        }
        quickToken = "";
        quickPending.clear();
    }

    private void dismissQuickSearch() {
        AlertDialog dialog = quickDialog;
        quickDialog = null;
        if (dialog != null) {
            try {
                dialog.dismiss();
            } catch (Throwable ignored) {
            }
        }
        cancelQuickSearch();
    }

    /* ==================== 投屏 ==================== */

    private void showCastMenu() {
        if (TextUtils.isEmpty(previewUrl)) {
            MobileUi.toast(this, "正在获取播放地址，请稍后再试");
            return;
        }
        com.luoqi.mobile.util.MobileCastSheet.show(this, "投屏", previewUrl, previewHeaders,
                previewVideo == null ? 0 : previewVideo.getCurrentPosition(), null);
    }

    /* ==================== 生命周期 ==================== */

    /** 设置页弹幕开关/参数变更、远程弹幕刷新：实时作用到当前预览（与全屏播放页行为一致）。 */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onDanmuRefreshEvent(RefreshEvent event) {
        if (event == null || !activityResumed) return;
        if (event.type == RefreshEvent.TYPE_SET_DANMU_SETTINGS) {
            if (danmuController == null || danmuController.isDestroyed()) {
                danmuController = MobilePlayerShare.getDanmuController(this);
                if (danmuController != null) danmuController.bind();
            }
            boolean reload = event.obj instanceof Boolean && (Boolean) event.obj;
            if (danmuController != null) danmuController.applySettings(reload);
            if (DanmuHelper.isOpen()) {
                MobilePlayerShare.setDanmuVisible(previewVideo != null && previewVideo.getVisibility() == View.VISIBLE);
                updatePreviewDanmu();
            } else {
                MobilePlayerShare.setDanmuVisible(false);
            }
        } else if (event.type == RefreshEvent.TYPE_DANMU_REFRESH) {
            String path = event.obj instanceof String ? (String) event.obj : "";
            if (danmuController != null && !TextUtils.isEmpty(path)) {
                danmuController.check(path);
            } else {
                updatePreviewDanmu();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        MobileUi.resetWindowTransform(this);
        activityResumed = true;
        if (previewVideo != null && previewStateListener != null) {
            previewVideo.removeOnStateChangeListener(previewStateListener);
            previewVideo.addOnStateChangeListener(previewStateListener);
            // 全屏中不能把预览态双击手势绑回共享播放器，否则锁屏解锁后全屏单点/手势失效
            if (!inInlineFullscreen()) {
                previewVideo.setClickable(true);
                previewVideo.setOnClickListener(null);
                bindPreviewDoubleTap();
            } else {
                previewVideo.setClickable(false);
                previewVideo.setOnTouchListener(null);
            }
        }
        if (inInlineFullscreen() && fullscreenHost != null) {
            fullscreenHost.restoreAfterResume(this);
        }
        if (vodInfo != null && vodInfo.seriesMap != null && !vodInfo.seriesMap.isEmpty()) {
            boolean changed = false;
            VodInfo record = RoomDataManger.getVodInfo(sourceKey, vodId);
            if (record != null && !TextUtils.isEmpty(record.playFlag) && vodInfo.seriesMap.containsKey(record.playFlag)) {
                List<VodInfo.VodSeries> series = vodInfo.seriesMap.get(record.playFlag);
                if (series != null && !series.isEmpty()) {
                    int newIndex = Math.max(0, Math.min(record.playIndex, series.size() - 1));
                    if (!record.playFlag.equals(vodInfo.playFlag) || newIndex != vodInfo.playIndex) {
                        changed = true;
                    }
                    vodInfo.playFlag = record.playFlag;
                    vodInfo.playIndex = newIndex;
                    if (changed) {
                        refreshFlags();
                        refreshSeries();
                        updateSourceInfo();
                    }
                }
            }
            updateCollectText();
            if (danmuController == null || danmuController.isDestroyed()) {
                danmuController = MobilePlayerShare.getDanmuController(this);
            }
            if (danmuController != null) danmuController.bind();
            // 先按当前剧集刷新进度 key，保证全屏页换集/换线后返回也能直接接管播放器，而不是重新解析
            String currentKey = buildPreviewProgressKey();
            if (!TextUtils.isEmpty(currentKey)) previewProgressKey = currentKey;
            if (inInlineFullscreen()) {
                // 系统锁屏解锁后仍在全屏：播放器与弹幕由全屏控制层托管，不触发预览接管/进度回跳
                previewResumeOnReturn = false;
            } else {
                boolean adopted = tryAdoptSharedPlayer();
                if (adopted) {
                    // 全屏页把播放器交还：已无缝接管，无需重新解析/缓冲
                    previewResumeOnReturn = false;
                } else if (changed) {
                    previewResumeOnReturn = false;
                    requestPreviewUrl(false);
                } else if (previewPrepared) {
                    boolean resume = previewResumeOnReturn;
                    previewResumeOnReturn = false;
                    syncPreviewProgress(resume);
                }
                // 弹幕开关/设置可能在设置页被修改：未接管共享播放器时按当前设置刷新预览弹幕
                if (!adopted) updatePreviewDanmu();
            }
        }
        handingToPlayer = false;
        if (!MobilePlayerShare.OWNER_PLAY.equals(MobilePlayerShare.getOwner())) {
            MobilePlayerShare.setHandingOff(false);
        }
    }

    @Override
    public void onBackPressed() {
        if (playOverlay != null && playOverlay.onBackPressed()) return;
        if (playOverlay != null && fullscreenHost != null && fullscreenHost.isFullscreen()) {
            playOverlay.exitFullscreen();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        activityResumed = false;
        if (previewDoubleTapHelper != null) previewDoubleTapHelper.cancelPending();
        boolean screenOff = isScreenLockedOrOff();
        boolean handing = handingToPlayer || inInlineFullscreen();
        previewResumeOnReturn = previewVideo != null && previewVideo.isPlaying() && !screenOff;
        // 离开详情页（含进入全屏播放）前保存预览进度，供全屏播放页续播
        savePreviewProgress();
        savePreviewHistory();
        if (previewVideo != null && previewStateListener != null) {
            previewVideo.removeOnStateChangeListener(previewStateListener);
        }
        // 系统锁屏/熄屏时即使处于全屏也必须暂停，避免锁屏后继续播放
        if (previewVideo != null && previewVideo.isPlaying() && (screenOff || !handing)) {
            try {
                previewVideo.pause();
            } catch (Throwable ignored) {
            }
        }
        handler.removeCallbacks(previewTicker);
    }

    @Override
    protected void onDestroy() {
        if (playOverlay != null) {
            playOverlay.destroy();
            playOverlay = null;
        }
        if (fullscreenHost != null) {
            fullscreenHost.abort();
            fullscreenHost = null;
        }
        rotation.reset();
        dismissQuickSearch();
        if (parseHelper != null) {
            try {
                parseHelper.destroy();
            } catch (Throwable ignored) {
            }
            parseHelper = null;
        }
        try {
            EventBus.getDefault().unregister(this);
        } catch (Throwable ignored) {
        }
        handler.removeCallbacksAndMessages(null);
        savePreviewProgress();
        savePreviewHistory();
        handler.removeCallbacks(previewTicker);
        handler.removeCallbacks(previewNetSpeedTicker);
        playRequestSeq++;
        if (previewVideo != null && previewStateListener != null) {
            previewVideo.removeOnStateChangeListener(previewStateListener);
        }
        boolean handedToPlayer = (handingToPlayer || MobilePlayerShare.isHandingOff())
                && MobilePlayerShare.OWNER_PLAY.equals(MobilePlayerShare.getOwner());
        // 弹幕控制器与弹幕视图由 MobilePlayerShare 统一持有：交给全屏页时继续复用，
        // 真正离开影片时由 MobilePlayerShare.release() 统一销毁
        danmuController = null;
        danmuView = null;
        if (!handedToPlayer && previewVideo != null && MobilePlayerShare.peek() == previewVideo) {
            MobilePlayerShare.detach(previewVideo);
            MobilePlayerShare.release();
        }
        previewVideo = null;
        try {
            DLNACastManager.get().release(getApplicationContext());
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    private void showStatus(String text) {
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
        if (scrollContent != null) scrollContent.setVisibility(View.GONE);
    }

    private void showContent() {
        tvStatus.setVisibility(View.GONE);
        if (scrollContent != null) scrollContent.setVisibility(View.VISIBLE);
    }
}
