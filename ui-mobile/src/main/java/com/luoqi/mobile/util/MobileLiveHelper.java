package com.luoqi.mobile.util;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.util.live.TxtSubscribe;
import com.google.gson.JsonArray;
import com.lzy.okgo.OkGo;
import com.lzy.okgo.callback.AbsCallback;
import com.lzy.okgo.model.Response;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 手机端直播源加载工具：对齐 TV 端 LivePlayActivity 的配置加载逻辑。
 * <p>
 * core 的 ApiConfig.loadLiveApi 在解析直播配置（type 0/3 或 proxy://）时，只会生成一个
 * 名为 http://127.0.0.1:9978/proxy?... 的占位分组；TV 端会识别该占位分组并继续走
 * loadProxyLives：解码 ext，直连 txt/m3u 地址或调用 py/js 直播 spider，再通过
 * TxtSubscribe.parseToJsonArray + ApiConfig.loadLives 解析出真正的分组与频道。
 * 手机端此前缺少这一步，导致直播页只显示一条 URL、频道为空。
 */
public final class MobileLiveHelper {
    public interface Callback {
        void onSuccess(List<LiveChannelGroup> groups);

        void onError(String msg);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MobileLiveHelper() {
    }

    /** 是否为 core 生成的代理占位分组。 */
    public static boolean isProxyPlaceholder(List<LiveChannelGroup> groups) {
        if (groups == null || groups.size() != 1) return false;
        String name = groups.get(0) == null ? null : groups.get(0).getGroupName();
        return name != null && name.startsWith("http://127.0.0.1");
    }

    public static boolean hasUsableGroups(List<LiveChannelGroup> groups) {
        if (groups == null || groups.isEmpty()) return false;
        if (isProxyPlaceholder(groups)) return false;
        for (LiveChannelGroup group : groups) {
            if (group != null && group.getLiveChannels() != null && !group.getLiveChannels().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** 拉取直播配置并解析为可用分组（自动处理代理占位分组）。 */
    public static void load(boolean useCache, final Callback callback) {
        if (callback == null) return;
        ApiConfig.get().loadLiveConfig(useCache, new ApiConfig.LoadConfigCallback() {
            @Override
            public void success() {
                resolveLoadedGroups(callback);
            }

            @Override
            public void notice(String msg) {
            }

            @Override
            public void error(final String msg) {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        List<LiveChannelGroup> existing = ApiConfig.get().getChannelGroupList();
                        if (hasUsableGroups(existing)) {
                            callback.onSuccess(new ArrayList<>(existing));
                        } else {
                            callback.onError(TextUtils.isEmpty(msg) ? "直播配置加载失败" : msg);
                        }
                    }
                });
            }
        });
    }

    /** 处理 ApiConfig 当前分组：若为代理占位分组则继续加载代理直播源。 */
    public static void resolveLoadedGroups(final Callback callback) {
        if (callback == null) return;
        List<LiveChannelGroup> list = ApiConfig.get().getChannelGroupList();
        if (list == null || list.isEmpty()) {
            callback.onError("直播源为空");
            return;
        }
        if (isProxyPlaceholder(list)) {
            loadProxyLives(list.get(0).getGroupName(), callback);
            return;
        }
        callback.onSuccess(new ArrayList<>(list));
    }

    /** 对齐 TV 端 loadProxyLives：解码 proxy ext 后拉取直播列表并解析。 */
    public static void loadProxyLives(String proxyUrl, final Callback callback) {
        if (callback == null) return;
        if (TextUtils.isEmpty(proxyUrl)) {
            callback.onError("直播源地址为空");
            return;
        }
        String url = proxyUrl;
        if (url.startsWith("http://127.0.0.1")) {
            try {
                Uri parsedUrl = Uri.parse(url);
                String ext = parsedUrl.getQueryParameter("ext");
                if (TextUtils.isEmpty(ext)) {
                    callback.onError("直播代理地址缺少 ext 参数");
                    return;
                }
                url = new String(Base64.decode(ext, Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP), "UTF-8");
            } catch (Throwable th) {
                callback.onError("直播代理地址解析失败");
                return;
            }
        }
        if (!isValidLiveProxyUrl(url)) {
            callback.onError("直播源地址无效");
            return;
        }
        final String finalUrl = url.trim();
        if (finalUrl.contains(".py") || finalUrl.contains(".js")) {
            final ExecutorService outer = Executors.newSingleThreadExecutor();
            outer.execute(new Runnable() {
                @Override
                public void run() {
                    String content = null;
                    ExecutorService inner = Executors.newSingleThreadExecutor();
                    try {
                        Future<String> future = inner.submit(new Callable<String>() {
                            @Override
                            public String call() throws Exception {
                                return ApiConfig.get().getLiveCSP(finalUrl).liveContent(finalUrl);
                            }
                        });
                        content = future.get(ApiConfig.get().getLiveConnectTimeoutSeconds(), TimeUnit.SECONDS);
                    } catch (Throwable ignored) {
                    } finally {
                        try {
                            inner.shutdownNow();
                        } catch (Throwable ignored) {
                        }
                        try {
                            outer.shutdown();
                        } catch (Throwable ignored) {
                        }
                    }
                    finishParse(content, callback);
                }
            });
            return;
        }
        OkGo.<String>get(finalUrl).tag("mobile_live_proxy").execute(new AbsCallback<String>() {
            @Override
            public String convertResponse(okhttp3.Response response) throws Throwable {
                return response.body() == null ? "" : response.body().string();
            }

            @Override
            public void onSuccess(Response<String> response) {
                finishParse(response.body(), callback);
            }

            @Override
            public void onError(Response<String> response) {
                super.onError(response);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onError("直播源拉取失败");
                    }
                });
            }
        });
    }

    private static void finishParse(String content, final Callback callback) {
        if (TextUtils.isEmpty(content)) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    callback.onError("直播源内容为空");
                }
            });
            return;
        }
        try {
            JsonArray livesArray = TxtSubscribe.parseToJsonArray(content);
            ApiConfig.get().loadLives(livesArray);
            final List<LiveChannelGroup> list = ApiConfig.get().getChannelGroupList();
            final ArrayList<LiveChannelGroup> result = list == null ? new ArrayList<LiveChannelGroup>() : new ArrayList<>(list);
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    if (result.isEmpty()) {
                        callback.onError("直播源解析失败");
                    } else {
                        callback.onSuccess(result);
                    }
                }
            });
        } catch (Throwable th) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    callback.onError("直播源解析失败");
                }
            });
        }
    }

    private static boolean isValidLiveProxyUrl(String url) {
        if (TextUtils.isEmpty(url)) return false;
        String lower = url.trim().toLowerCase(Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("rtsp://") || lower.startsWith("rtmp://")
                || lower.startsWith("rtp://");
    }
}
