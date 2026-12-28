package com.luoqi.mobile.util;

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
 */
public class MobileDanmuController {
    public interface LoadCallback {
        void onFailed();
    }

    private final MyVideoView videoView;
    private final DanmakuView danmuView;
    private final DanmakuContext context;
    private final AtomicInteger seq = new AtomicInteger();
    private ExecutorService executor;
    private String danmuText = "";
    private int startedSeq = -1;
    private boolean pendingPrepare;
    private boolean temporarilyClosed;
    private LoadCallback loadCallback;
    private volatile int seekGeneration;
    private volatile long pendingSeekPosition = -1;

    public MobileDanmuController(MyVideoView videoView, DanmakuView danmuView) {
        this.videoView = videoView;
        this.danmuView = danmuView;
        this.context = DanmakuContext.create();
        bind();
        applySettings(false);
    }

    /** 把本页弹幕视图绑定到共享播放器（跨页面移交播放器后，新页面需重新绑定自己的弹幕视图）。 */
    public void bind() {
        if (videoView == null || danmuView == null) return;
        videoView.setDanmuView(danmuView);
        videoView.setDanmuSeekListener(new MyVideoView.DanmuSeekListener() {
            @Override
            public void onDanmuSeek(long position) {
                onSeek(position);
            }
        });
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
            prepare(danmuText);
        }
    }

    /** 当前是否已加载到弹幕源（含在线搜索结果）。 */
    public boolean hasDanmu() {
        return !TextUtils.isEmpty(danmuText);
    }

    public void check(String danmu) {
        DanmakuApi.cancel();
        loadCallback = null;
        seekGeneration++;
        pendingSeekPosition = -1;
        temporarilyClosed = false;
        danmuText = TextUtils.isEmpty(danmu) ? "" : danmu.trim();
        releaseView();
        if (TextUtils.isEmpty(danmuText) || !DanmuHelper.isOpen()) {
            if (danmuView != null) danmuView.setVisibility(View.GONE);
            return;
        }
        if (danmuView != null) danmuView.setVisibility(View.VISIBLE);
        if (!isVideoReady()) {
            pendingPrepare = true;
            return;
        }
        prepare(danmuText);
    }

    public void check(String danmu, LoadCallback callback) {
        loadCallback = callback;
        check(danmu);
    }

    public void startIfReady() {
        if (pendingPrepare && !TextUtils.isEmpty(danmuText) && DanmuHelper.isOpen()
                && videoView != null && videoView.isPlaying()) {
            pendingPrepare = false;
            prepare(danmuText);
            return;
        }
        startIfReady(seq.get());
    }

    private void startIfReady(int current) {
        if (current != seq.get() || current == startedSeq || videoView == null || !videoView.isPlaying()
                || danmuView == null || !danmuView.isPrepared() || !DanmuHelper.isOpen()) return;
        long position = videoView.getCurrentPosition();
        danmuView.setVisibility(View.VISIBLE);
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
        releaseView();
        pendingPrepare = !TextUtils.isEmpty(danmuText) && DanmuHelper.isOpen();
    }

    public void reset() {
        DanmakuApi.cancel();
        seekGeneration++;
        pendingSeekPosition = -1;
        temporarilyClosed = false;
        danmuText = "";
        pendingPrepare = false;
        loadCallback = null;
        seq.incrementAndGet();
        startedSeq = -1;
        releaseView();
    }

    public void close() {
        DanmakuApi.cancel();
        seq.incrementAndGet();
        seekGeneration++;
        pendingSeekPosition = -1;
        startedSeq = -1;
        pendingPrepare = false;
        releaseView();
    }

    /** 仅释放本页弹幕视图与线程（播放器已移交给其他页面时使用），不动播放器绑定与全局搜索。 */
    public void releaseLocal() {
        seq.incrementAndGet();
        seekGeneration++;
        pendingSeekPosition = -1;
        startedSeq = -1;
        pendingPrepare = false;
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

    public void destroy() {
        // 播放器已被其他页面接管（例如全屏页返回详情页）：只释放本页弹幕视图与线程，
        // 不清播放器绑定、不清 seek 监听、不取消全局弹幕搜索，避免影响接管页面正在加载的弹幕
        boolean takenOver = videoView != null && danmuView != null
                && videoView.getDanmuView() != null && videoView.getDanmuView() != danmuView;
        if (takenOver) {
            seq.incrementAndGet();
            seekGeneration++;
            pendingSeekPosition = -1;
            startedSeq = -1;
            pendingPrepare = false;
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
            return;
        }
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
        if (DanmuHelper.isOpen() && !TextUtils.isEmpty(danmuText)) {
            pendingPrepare = true;
            if (danmuView != null) danmuView.setVisibility(View.GONE);
        }
    }

    private void prepare(final String source) {
        if (TextUtils.isEmpty(source) || danmuView == null) return;
        pendingPrepare = false;
        final int current = seq.incrementAndGet();
        final int generation = seekGeneration;
        startedSeq = -1;
        if (executor == null || executor.isShutdown()) executor = Executors.newSingleThreadExecutor();
        final long initial = pendingSeekPosition >= 0 ? pendingSeekPosition
                : videoView == null ? 0 : Math.max(videoView.getCurrentPosition(), videoView.getPlaybackPosition());
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final Parser parser = new Parser(source, new Parser.CancelChecker() {
                    @Override
                    public boolean isCancelled() {
                        return current != seq.get();
                    }
                }, initial);
                if (current != seq.get()) return;
                final int count = parser.getDanmuCount();
                danmuView.post(new Runnable() {
                    @Override
                    public void run() {
                        if (current != seq.get()) return;
                        try {
                            danmuView.release();
                            if (videoView != null) videoView.setDanmuView(danmuView);
                            if (count <= 0) {
                                notifyFailed(current);
                                return;
                            }
                            danmuView.prepare(parser, context);
                            if (loadCallback != null && current == seq.get()) loadCallback = null;
                            danmuView.setVisibility(DanmuHelper.isOpen() ? View.VISIBLE : View.GONE);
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
                            danmuView.setVisibility(View.GONE);
                            notifyFailed(current);
                        }
                    }
                });
            }
        });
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

    private void releaseView() {
        if (danmuView == null) return;
        try {
            danmuView.release();
        } catch (Throwable ignored) {
        }
        danmuView.setVisibility(View.GONE);
    }
}
