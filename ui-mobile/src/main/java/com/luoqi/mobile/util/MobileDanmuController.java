package com.luoqi.mobile.util;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;

import com.github.tvbox.osc.api.DanmakuApi;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.player.danmu.Parser;
import com.github.tvbox.osc.util.DanmuHelper;
import xyz.doikki.videoplayer.player.VideoView;

import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import master.flame.danmaku.danmaku.model.BaseDanmaku;
import master.flame.danmaku.danmaku.model.IDisplayer;
import master.flame.danmaku.danmaku.model.DanmakuTimer;
import master.flame.danmaku.danmaku.model.android.DanmakuContext;
import master.flame.danmaku.ui.widget.DanmakuView;

/**
 * 手机端弹幕控制器：复用 core 的 Parser / DanmakuView / DanmakuContext，
 * 与 TV 端 DanmuLoadController 行为一致（按顺序加载、分批追加、seek 重载）。
 *
 * 说明：手机端详情页预览与全屏播放页共用同一个 DanmakuView 与同一个控制器
 * （由 MobilePlayerShare 持有并随播放器跨页面移动），因此全屏/退出全屏不会重建弹幕。
 *
 * 弹幕源获取（在线搜索）也统一收口到这里：
 * - 详情页预览、全屏播放页、切换内核、换集都只调用 requestDanmuSource()，不会互相打断搜索；
 * - 搜索被取消/超时/无回调时，看门狗会自动重试（有次数上限），不会出现"一次失败永久不再搜索"；
 * - 播放器 release 会销毁已准备的 DanmakuView，看门狗发现"控制器有源但视图未准备"会自动重新 prepare；
 * - 页面级隐藏（封面占位）通过 setPageHidden 控制，不影响加载状态。
 */
public class MobileDanmuController {
    public interface LoadCallback {
        void onFailed();
    }

    /** 看门狗轮询间隔：发现弹幕未启动/未准备/搜索丢失时自动补一次。 */
    private static final long WATCHDOG_INTERVAL_MS = 400L;
    /** 弹幕准备失败/被中断后的最小重试间隔，避免高频重复解析。 */
    private static final long REPREPARE_MIN_INTERVAL_MS = 2000L;
    /** 同一次弹幕源连续准备失败（解析为空/异常）的最大自动重试次数。 */
    private static final int MAX_PREPARE_RETRY = 3;
    /** 在线搜索超时时间：内置接口单次请求最长 20s 且带重试，这里只作为"回调丢失"的最后兜底。 */
    private static final long SEARCH_TIMEOUT_MS = 25000L;
    /** 同一集最多自动发起几次在线搜索。 */
    private static final int MAX_SEARCH_ATTEMPTS = 3;
    /** 搜索重试最小间隔。 */
    private static final long SEARCH_RETRY_MIN_INTERVAL_MS = 1500L;
    /** 自动重试用尽后的冷却时间：超过后再次被主动请求时允许重新搜索。 */
    private static final long SEARCH_COOLDOWN_MS = 10000L;
    /** 参考 CatTV：在线弹幕源只返回极少状态弹幕时视为占位，自动重试一次。 */
    private static final int PLACEHOLDER_MAX_COUNT = 2;
    private static final int PLACEHOLDER_MAX_RETRY = 1;
    private static final long PLACEHOLDER_RETRY_BASE_MS = 1200L;
    /** 单个候选片名的弹幕查询超时（参考 CatTV 分级超时，保证全部候选在看门狗超时前跑完）。 */
    private static final long CANDIDATE_TIMEOUT_MS = 5500L;
    /** 弹幕时间轴偏移上限（±60 秒），与播放进度叠加。 */
    private static final int DANMU_OFFSET_LIMIT_MS = 60000;
    private static final String KEY_DANMU_OFFSET = "mobile_danmu_offset_ms";

    private MyVideoView videoView;
    private final DanmakuView danmuView;
    private final DanmakuContext context;
    private final AtomicInteger seq = new AtomicInteger();
    private final Handler watchdog = new Handler(Looper.getMainLooper());
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private Runnable candidateTimeout;
    private int candidateSeq = 0;
    private ExecutorService executor;
    private String danmuText = "";
    private int startedSeq = -1;
    private boolean pendingPrepare;
    /** 正在进行中的准备批次号（-1 表示没有进行中的准备），避免旧批次结束时误清新批次状态。 */
    private int preparingSeq = -1;
    /** 同一次弹幕源连续准备失败的次数（达到上限后看门狗不再自动重试，等新的 check/搜索）。 */
    private int failedCount = 0;
    private long lastPrepareStartAt = 0L;
    private boolean destroyed;
    private boolean temporarilyClosed;
    private LoadCallback loadCallback;
    private volatile int seekGeneration;
    private volatile long pendingSeekPosition = -1;
    /** 已成功加载的弹幕条数，用于播放器内展示加载状态。 */
    private int danmuCount = 0;
    private int placeholderRetryCount = 0;
    private int offsetMs = MobilePrefs.getInt(KEY_DANMU_OFFSET, 0);

    // 在线搜索状态（统一收口，避免多个入口互相取消）
    private String searchName = "";
    private String searchEpisode = "";
    private String searchKey = "";
    private boolean searching = false;
    private long searchStartedAt = 0L;
    private int searchAttempts = 0;
    /** 页面级隐藏（如详情页展示封面占位）：只影响可见性，不影响加载。 */
    private boolean pageHidden = false;

    private final Runnable watchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            try {
                tick();
            } catch (Throwable ignored) {
            }
            if (!destroyed) watchdog.postDelayed(this, WATCHDOG_INTERVAL_MS);
        }
    };

    public MobileDanmuController(MyVideoView videoView, DanmakuView danmuView) {
        this.videoView = videoView;
        this.danmuView = danmuView;
        this.context = DanmakuContext.create();
        bind();
        applySettings(false);
    }

    /** 把本页弹幕视图绑定到共享播放器（跨页面移交播放器后，新页面需重新绑定自己的弹幕视图）。 */
    public void bind() {
        if (destroyed || videoView == null || danmuView == null) return;
        videoView.setDanmuView(danmuView);
        videoView.setDanmuSeekListener(new MyVideoView.DanmuSeekListener() {
            @Override
            public void onDanmuSeek(long position) {
                onSeek(position);
            }
        });
    }

    /**
     * 内核切换/卡死自愈重建共享播放器后，把已加载的弹幕控制器重新绑定到新的播放器实例，
     * 保留弹幕源、偏移与设置，避免重新搜索/重新加载弹幕。
     */
    public void rebindPlayer(MyVideoView newPlayer) {
        if (destroyed || newPlayer == null) return;
        if (videoView != null && videoView != newPlayer) {
            try {
                videoView.setDanmuView(null);
                videoView.setDanmuSeekListener(null);
            } catch (Throwable ignored) {
            }
        }
        videoView = newPlayer;
        bind();
    }

    public void applySettings() {
        applySettings(false);
    }

    public void applySettings(boolean reload) {
        if (danmuView == null) return;
        if (!DanmuHelper.isOpen()) {
            releaseView();
            return;
        }
        HashMap<Integer, Integer> maxLines = new HashMap<>();
        int line = DanmuHelper.getMaxLine();
        maxLines.put(BaseDanmaku.TYPE_FIX_TOP, line);
        maxLines.put(BaseDanmaku.TYPE_SCROLL_RL, line);
        maxLines.put(BaseDanmaku.TYPE_SCROLL_LR, line);
        maxLines.put(BaseDanmaku.TYPE_FIX_BOTTOM, line);
        context.setMaximumLines(maxLines)
                .setScrollSpeedFactor(DanmuHelper.getSpeed())
                .setDanmakuTransparency(DanmuHelper.getAlpha())
                .setScaleTextSize(DanmuHelper.getSizeScale());
        context.setDanmakuStyle(IDisplayer.DANMAKU_STYLE_STROKEN, 3).setDanmakuMargin(8);
        if (reload && !TextUtils.isEmpty(danmuText) && DanmuHelper.isOpen()) {
            pendingPrepare = false;
            failedCount = 0;
            prepare(danmuText);
        }
    }

    /** 当前是否已加载到弹幕源（含在线搜索结果）。 */
    public boolean hasDanmu() {
        return !TextUtils.isEmpty(danmuText);
    }

    public String getDanmuText() {
        return danmuText == null ? "" : danmuText;
    }

    /** 当前已解析的弹幕条数（0 表示尚未成功加载）。 */
    public int getDanmuCount() {
        return danmuCount;
    }

    /** 当前搜索的片名（供手动匹配弹幕源复用）。 */
    public String getSearchName() {
        return searchName == null ? "" : searchName;
    }

    /** 当前搜索的集数（供手动匹配弹幕源复用）。 */
    public String getSearchEpisode() {
        return searchEpisode == null ? "" : searchEpisode;
    }

    /** 当前弹幕时间轴偏移（毫秒）。 */
    public int getOffsetMs() {
        return offsetMs;
    }

    /** 参考 CatTV 的 ±500ms 步进偏移，实时作用到弹幕时钟。 */
    public void adjustOffset(int deltaMs) {
        if (destroyed) return;
        int next = Math.max(-DANMU_OFFSET_LIMIT_MS, Math.min(DANMU_OFFSET_LIMIT_MS, offsetMs + deltaMs));
        if (next == offsetMs) return;
        offsetMs = next;
        com.orhanobut.hawk.Hawk.put(KEY_DANMU_OFFSET, offsetMs);
        seq.incrementAndGet();
        startedSeq = -1;
        scheduleWatchdog();
    }

    public void resetOffset() {
        adjustOffset(-offsetMs);
    }

    /** 重新匹配失败时回退使用的旧弹幕源：避免"重新匹配后弹幕直接消失"。 */
    private String fallbackDanmu = "";

    /** 清空当前弹幕源并按片名/集数重新匹配（对应 CatTV 的「重新匹配」）。 */
    public void rematch() {
        if (destroyed) return;
        String n = searchName;
        String e = searchEpisode;
        String k = searchKey;
        // 记录旧源：当前源可能来自接口下发（danmaku 字段）或手动指定，
        // 这类源按片名重新搜索很可能搜不到，失败时必须回退，否则弹幕会消失
        fallbackDanmu = !TextUtils.isEmpty(danmuText) ? danmuText : MobilePlayerShare.getDanmuSource();
        reset();
        searchAttempts = 0;
        requestDanmuSource(n, e, k);
    }

    /** 重匹配搜索失败（候选词耗尽/重试次数用尽）时回退旧弹幕源。 */
    private void maybeUseFallback() {
        if (destroyed || !TextUtils.isEmpty(danmuText)) return;
        if (!DanmuHelper.isOpen() || temporarilyClosed) return;
        String fallback = fallbackDanmu;
        if (TextUtils.isEmpty(fallback)) fallback = MobilePlayerShare.getDanmuSource();
        if (!TextUtils.isEmpty(fallback)) {
            fallbackDanmu = "";
            check(fallback);
        }
    }

    /** 手动选择弹幕源后直接加载（对应 CatTV 的「搜索弹幕」结果选择）。 */
    public void useManualSource(String danmu) {
        if (destroyed || TextUtils.isEmpty(danmu)) return;
        danmuCount = 0;
        placeholderRetryCount = 0;
        searchAttempts = 0;
        searchStartedAt = SystemClock.uptimeMillis();
        searching = false;
        MobilePlayerShare.setDanmuSource(danmu);
        check(danmu);
    }

    /** 页面级显示/隐藏（封面占位时隐藏），不影响弹幕加载与搜索。 */
    public void setPageHidden(boolean hidden) {
        pageHidden = hidden;
        if (hidden) {
            if (danmuView != null) danmuView.setVisibility(View.GONE);
        } else {
            applyVisibility();
            // 页面恢复显示弹幕后立即兜底一次：未准备则重新准备，已准备则尝试启动
            if (!destroyed && danmuView != null && danmuView.getParent() != null) startIfReady();
        }
    }

    public void check(String danmu) {
        loadCallback = null;
        seekGeneration++;
        pendingSeekPosition = -1;
        temporarilyClosed = false;
        String next = TextUtils.isEmpty(danmu) ? "" : danmu.trim();
        failedCount = 0;
        danmuCount = 0;
        placeholderRetryCount = 0;
        // 同一个弹幕源且已准备完成：不重复解析，直接确保已启动即可（切全屏/退全屏走这里，零重载）
        if (!TextUtils.isEmpty(next) && TextUtils.equals(next, danmuText)
                && danmuView != null && danmuView.isPrepared()) {
            startIfReady();
            return;
        }
        danmuText = next;
        if (!TextUtils.isEmpty(next)) fallbackDanmu = "";
        releaseView();
        if (TextUtils.isEmpty(danmuText) || !DanmuHelper.isOpen()) {
            applyVisibility();
            return;
        }
        applyVisibility();
        if (!isVideoReady()) {
            pendingPrepare = true;
            scheduleWatchdog();
            return;
        }
        prepare(danmuText);
    }

    public void check(String danmu, LoadCallback callback) {
        loadCallback = callback;
        check(danmu);
    }

    /**
     * 请求获取弹幕源：已加载则直接确保准备/启动；未加载则按片名+集数在线搜索。
     * 详情页预览、全屏播放页、切换内核、换集都只走这一个入口，避免多个入口互相取消搜索。
     * 搜索由看门狗兜底重试（超时/被取消/无回调都会自动补搜），同一集最多自动尝试数次。
     */
    public void requestDanmuSource(String name, String episode, String key) {
        if (destroyed) return;
        String n = name == null ? "" : name.trim();
        if (TextUtils.isEmpty(n)) return;
        String k = key == null ? "" : key;
        long now = SystemClock.uptimeMillis();
        if (!TextUtils.equals(k, searchKey)) {
            cancelCandidates();
            searchKey = k;
            searchAttempts = 0;
            searching = false;
        } else if (searchAttempts >= MAX_SEARCH_ATTEMPTS && now - searchStartedAt > SEARCH_COOLDOWN_MS) {
            // 同一集自动重试次数用尽后进入冷却；页面再次主动请求（如进入全屏/切换内核/手动开启弹幕）时允许重新尝试
            searchAttempts = 0;
            searching = false;
        }
        searchName = n;
        searchEpisode = episode == null ? "" : episode.trim();
        if (!TextUtils.isEmpty(danmuText)) {
            // 已有弹幕源：只需确保准备/启动，不再重复搜索
            startIfReady();
            return;
        }
        if (searching && now - searchStartedAt < SEARCH_TIMEOUT_MS) {
            scheduleWatchdog();
            return;
        }
        if (searchAttempts >= MAX_SEARCH_ATTEMPTS) return;
        if (searchAttempts > 0 && now - searchStartedAt < SEARCH_RETRY_MIN_INTERVAL_MS) {
            scheduleWatchdog();
            return;
        }
        startSearch();
    }

    private void cancelCandidates() {
        candidateSeq++;
        cancelCandidateTimeout();
        DanmakuApi.cancel();
    }

    private void cancelCandidateTimeout() {
        if (candidateTimeout != null) {
            searchHandler.removeCallbacks(candidateTimeout);
            candidateTimeout = null;
        }
    }

    /** 参考 CatTV DanmuMatches：按清洗片名、去季名、原始片名依次尝试，任一命中即停止。 */
    private void startSearch() {
        if (destroyed || TextUtils.isEmpty(searchName)) return;
        searching = true;
        searchStartedAt = SystemClock.uptimeMillis();
        searchAttempts++;
        final String keyAtSearch = searchKey;
        final List<String> candidates = MobileDanmuQuery.candidates(searchName);
        final String episode = MobileDanmuQuery.episodeLabel(searchEpisode);
        final int mySeq = ++candidateSeq;
        runCandidate(candidates, episode, keyAtSearch, 0, mySeq);
        scheduleWatchdog();
    }

    private void runCandidate(final List<String> candidates, final String episode,
                              final String keyAtSearch, final int index, final int mySeq) {
        if (destroyed || mySeq != candidateSeq || !TextUtils.equals(keyAtSearch, searchKey)) return;
        cancelCandidateTimeout();
        if (index >= candidates.size()) {
            searching = false;
            // 重匹配失败：回退旧弹幕源，避免重新匹配后弹幕消失
            maybeUseFallback();
            return;
        }
        final String candidate = candidates.get(index);
        candidateTimeout = new Runnable() {
            @Override
            public void run() {
                if (destroyed || mySeq != candidateSeq || !TextUtils.equals(keyAtSearch, searchKey)) return;
                DanmakuApi.cancel();
                runCandidate(candidates, episode, keyAtSearch, index + 1, mySeq);
            }
        };
        searchHandler.postDelayed(candidateTimeout, CANDIDATE_TIMEOUT_MS);
        DanmakuApi.search(candidate, episode, new DanmakuApi.SearchCallback() {
            @Override
            public void onFound(String result) {
                if (destroyed || mySeq != candidateSeq || !TextUtils.equals(keyAtSearch, searchKey)) return;
                cancelCandidateTimeout();
                if (TextUtils.isEmpty(result)) {
                    runCandidate(candidates, episode, keyAtSearch, index + 1, mySeq);
                    return;
                }
                searching = false;
                searchAttempts = 0;
                MobilePlayerShare.setDanmuSource(result);
                check(result);
            }

            @Override
            public void onNotFound() {
                if (destroyed || mySeq != candidateSeq || !TextUtils.equals(keyAtSearch, searchKey)) return;
                cancelCandidateTimeout();
                runCandidate(candidates, episode, keyAtSearch, index + 1, mySeq);
            }
        });
    }

    /** 搜索兜底：搜索中但已超时、或未在搜索且还有重试机会时，自动重新发起。 */
    private void maybeRetrySearch() {
        if (destroyed || TextUtils.isEmpty(searchName)) return;
        if (!DanmuHelper.isOpen() || temporarilyClosed) return;
        if (searchAttempts >= MAX_SEARCH_ATTEMPTS) {
            // 重试次数用尽：回退旧弹幕源，避免重新匹配/搜索失败后弹幕一直消失
            maybeUseFallback();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (searching && now - searchStartedAt < SEARCH_TIMEOUT_MS) return;
        if (searchAttempts > 0 && now - searchStartedAt < SEARCH_RETRY_MIN_INTERVAL_MS) return;
        if (searching) {
            cancelCandidates();
            searching = false;
        }
        startSearch();
    }

    /**
     * 播放器就绪/开始播放时调用：保证弹幕被准备并开始滚动。
     * 若此前准备流程被中断（播放器 release、seek 等），这里会自动重新准备。
     */
    public void startIfReady() {
        if (destroyed || videoView == null || danmuView == null || !DanmuHelper.isOpen()) return;
        if (TextUtils.isEmpty(danmuText) || temporarilyClosed) return;
        if (pendingPrepare || (!danmuView.isPrepared() && !isPreparing())) {
            pendingPrepare = false;
            prepare(danmuText);
            return;
        }
        startIfReady(seq.get());
        scheduleWatchdog();
    }

    private void startIfReady(int current) {
        if (current != seq.get() || current == startedSeq || videoView == null || !videoView.isPlaying()
                || danmuView == null || !danmuView.isPrepared() || !DanmuHelper.isOpen() || pageHidden) return;
        long position = Math.max(0L, videoView.getCurrentPosition() + offsetMs);
        applyVisibility();
        danmuView.seekTo(position);
        danmuView.start(position);
        startedSeq = current;
    }

    /** 当前是否处于播放器内临时关闭弹幕的状态。 */
    public boolean isClosed() {
        return temporarilyClosed;
    }

    public boolean toggle() {
        if (temporarilyClosed) {
            temporarilyClosed = false;
            reloadForPlayback();
            startIfReady();
            return true;
        }
        temporarilyClosed = true;
        close();
        return false;
    }

    public void reloadForPlayback() {
        temporarilyClosed = false;
        seq.incrementAndGet();
        seekGeneration++;
        pendingSeekPosition = -1;
        startedSeq = -1;
        preparingSeq = -1;
        failedCount = 0;
        searching = false;
        searchAttempts = 0;
        releaseView();
        pendingPrepare = !TextUtils.isEmpty(danmuText) && DanmuHelper.isOpen();
        scheduleWatchdog();
    }

    public void reset() {
        cancelCandidates();
        seekGeneration++;
        pendingSeekPosition = -1;
        temporarilyClosed = false;
        danmuText = "";
        pendingPrepare = false;
        preparingSeq = -1;
        failedCount = 0;
        danmuCount = 0;
        placeholderRetryCount = 0;
        loadCallback = null;
        searching = false;
        searchAttempts = 0;
        searchKey = "";
        searchName = "";
        searchEpisode = "";
        seq.incrementAndGet();
        startedSeq = -1;
        releaseView();
    }

    public void close() {
        cancelCandidates();
        seq.incrementAndGet();
        seekGeneration++;
        pendingSeekPosition = -1;
        startedSeq = -1;
        pendingPrepare = false;
        preparingSeq = -1;
        failedCount = 0;
        danmuCount = 0;
        placeholderRetryCount = 0;
        searching = false;
        releaseView();
    }

    /** 仅释放本页弹幕视图与线程（保留给旧调用方，共享弹幕视图模式下不再用于页面切换）。 */
    public void releaseLocal() {
        seq.incrementAndGet();
        seekGeneration++;
        pendingSeekPosition = -1;
        startedSeq = -1;
        pendingPrepare = false;
        preparingSeq = -1;
        danmuText = "";
        loadCallback = null;
        try {
            if (danmuView != null) danmuView.release();
        } catch (Throwable ignored) {
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    public boolean isDestroyed() {
        return destroyed;
    }

    public void destroy() {
        destroyed = true;
        cancelCandidateTimeout();
        candidateSeq++;
        watchdog.removeCallbacksAndMessages(null);
        searchHandler.removeCallbacksAndMessages(null);
        reset();
        if (videoView != null) videoView.setDanmuSeekListener(null);
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void onSeek(long position) {
        pendingSeekPosition = Math.max(0, position);
        seekGeneration++;
        seq.incrementAndGet();
        startedSeq = -1;
        if (DanmuHelper.isOpen() && !TextUtils.isEmpty(danmuText) && !temporarilyClosed) {
            pendingPrepare = true;
            if (danmuView != null) danmuView.setVisibility(View.GONE);
            if (videoView != null && videoView.isPlaying()) {
                // 拖动/恢复进度后立即按新位置重新准备，不再依赖后续状态回调
                startIfReady();
                return;
            }
        }
        scheduleWatchdog();
    }

    private void scheduleWatchdog() {
        if (destroyed) return;
        watchdog.removeCallbacks(watchdogRunnable);
        watchdog.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS);
    }

    /**
     * 看门狗：只要开启了弹幕，就保证"有弹幕源 → 已准备 → 已启动"这条链路能自愈：
     * 1) 没有弹幕源 → 自动重试在线搜索（超时/被取消/无回调都能补）；
     * 2) 有弹幕源但未准备 → 自动重新 prepare（播放器 release 会销毁已准备的视图）；
     * 3) 已准备但未启动 → 播放中时自动 start；暂停时自动 resume。
     */
    private void tick() {
        if (destroyed || temporarilyClosed) return;
        if (videoView == null || danmuView == null) return;
        if (!DanmuHelper.isOpen()) return;
        if (TextUtils.isEmpty(danmuText)) {
            maybeRetrySearch();
            return;
        }
        if (pendingPrepare) {
            pendingPrepare = false;
            prepare(danmuText);
            return;
        }
        if (!danmuView.isPrepared()) {
            // 同一弹幕源连续失败达到上限后不再自动重试，等新的 check/搜索/seek
            if (failedCount >= MAX_PREPARE_RETRY) return;
            // 页面隐藏（封面占位）或视图尚未挂载时先不准备，等可见/挂载后再准备
            if (pageHidden || danmuView.getParent() == null) return;
            long now = SystemClock.uptimeMillis();
            if (!isPreparing() && now - lastPrepareStartAt > REPREPARE_MIN_INTERVAL_MS) {
                prepare(danmuText);
            }
            return;
        }
        if (videoView == null || !videoView.isPlaying()) return;
        if (startedSeq != seq.get()) {
            startIfReady(seq.get());
        } else if (danmuView.isPaused()) {
            danmuView.resume();
        }
    }

    private void prepare(final String source) {
        if (TextUtils.isEmpty(source) || danmuView == null || destroyed) return;
        pendingPrepare = false;
        lastPrepareStartAt = SystemClock.uptimeMillis();
        final int current = seq.incrementAndGet();
        preparingSeq = current;
        final int generation = seekGeneration;
        startedSeq = -1;
        if (executor == null || executor.isShutdown()) executor = Executors.newSingleThreadExecutor();
        final long basePosition = pendingSeekPosition >= 0 ? pendingSeekPosition
                : videoView == null ? 0 : Math.max(videoView.getCurrentPosition(), videoView.getPlaybackPosition());
        final long initial = Math.max(0L, basePosition + offsetMs);
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    final Parser parser = new Parser(source, new Parser.CancelChecker() {
                        @Override
                        public boolean isCancelled() {
                            return current != seq.get();
                        }
                    }, initial);
                    if (current != seq.get()) {
                        clearPreparing(current);
                        return;
                    }
                    final int count = parser.getDanmuCount();
                    danmuView.post(new Runnable() {
                        @Override
                        public void run() {
                            if (current != seq.get()) {
                                clearPreparing(current);
                                return;
                            }
                            try {
                                danmuView.release();
                                if (videoView != null) videoView.setDanmuView(danmuView);
                                if (count <= 0) {
                                    clearPreparing(current);
                                    failedCount++;
                                    danmuCount = 0;
                                    danmuView.setVisibility(View.GONE);
                                    notifyFailed(current);
                                    return;
                                }
                                // 参考 CatTV：在线源仅命中 1~2 条状态弹幕时视为占位数据，延迟重试一次
                                if (count <= PLACEHOLDER_MAX_COUNT
                                        && placeholderRetryCount < PLACEHOLDER_MAX_RETRY) {
                                    clearPreparing(current);
                                    placeholderRetryCount++;
                                    long delay = PLACEHOLDER_RETRY_BASE_MS * placeholderRetryCount;
                                    danmuView.postDelayed(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (destroyed || current != seq.get()) return;
                                            prepare(source);
                                        }
                                    }, delay);
                                    return;
                                }
                                placeholderRetryCount = 0;
                                failedCount = 0;
                                danmuCount = count;
                                danmuView.prepare(parser, context);
                                clearPreparing(current);
                                if (loadCallback != null && current == seq.get()) loadCallback = null;
                                applyVisibility();
                                startIfReady(current);
                                danmuView.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        startIfReady(current);
                                    }
                                }, 300);
                                danmuView.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        startIfReady(current);
                                    }
                                }, 1000);
                                appendRemaining(parser, current, generation);
                            } catch (Throwable t) {
                                clearPreparing(current);
                                failedCount++;
                                danmuCount = 0;
                                danmuView.setVisibility(View.GONE);
                                notifyFailed(current);
                            }
                        }
                    });
                }
            });
        } catch (Throwable t) {
            clearPreparing(current);
            failedCount++;
            danmuCount = 0;
            return;
        }
        scheduleWatchdog();
    }

    private boolean isPreparing() {
        return preparingSeq == seq.get();
    }

    private void clearPreparing(int current) {
        if (preparingSeq == current) preparingSeq = -1;
    }

    private void appendRemaining(final Parser parser, final int current, final int generation) {
        if (current != seq.get() || generation != seekGeneration || !DanmuHelper.isOpen()
                || danmuView == null || !parser.hasMoreDanmaku()) return;
        if (!danmuView.isPrepared()) {
            danmuView.postDelayed(new Runnable() {
                @Override
                public void run() {
                    appendRemaining(parser, current, generation);
                }
            }, 100);
            return;
        }
        if (executor == null || executor.isShutdown()) return;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                if (current != seq.get() || generation != seekGeneration || !DanmuHelper.isOpen()
                        || danmuView == null) return;
                List<BaseDanmaku> batch = parser.parseNextBatch();
                if (batch.isEmpty()) return;
                for (BaseDanmaku item : batch) {
                    if (current != seq.get() || generation != seekGeneration) return;
                    danmuView.addDanmaku(item);
                }
                danmuView.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        appendRemaining(parser, current, generation);
                    }
                }, 50);
            }
        });
    }

    private void notifyFailed(int current) {
        if (current != seq.get() || loadCallback == null) return;
        LoadCallback callback = loadCallback;
        loadCallback = null;
        callback.onFailed();
    }

    private boolean isVideoReady() {
        if (videoView == null) return false;
        int state = videoView.getCurrentPlayState();
        return state == VideoView.STATE_PREPARED || state == VideoView.STATE_BUFFERED || state == VideoView.STATE_PLAYING;
    }

    /** 依据"弹幕开关 + 是否已有弹幕源 + 页面是否可见 + 是否临时关闭"统一设置弹幕视图可见性。 */
    private void applyVisibility() {
        if (danmuView == null) return;
        boolean show = !pageHidden && !temporarilyClosed && DanmuHelper.isOpen()
                && !TextUtils.isEmpty(danmuText);
        danmuView.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void releaseView() {
        if (danmuView == null) return;
        try {
            danmuView.release();
        } catch (Throwable ignored) {
        }
        danmuView.setVisibility(View.GONE);
    }
}
