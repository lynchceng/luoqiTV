package com.luoqi.mobile.util;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.ParseBean;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.VideoParseRuler;
import com.github.tvbox.osc.util.parser.SuperParse;
import com.lzy.okgo.OkGo;
import com.lzy.okgo.callback.AbsCallback;
import com.lzy.okgo.model.Response;
import com.orhanobut.hawk.Hawk;

import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 手机端解析：尊重设置中的「默认解析」配置，其余回退系统 WebView 嗅探。
 * 复用 core 的 VideoParseRuler / SuperParse / DefaultConfig，但完全独立于 TV 端解析控制器。
 */
public final class MobileParseHelper {
    private static final String TAG_PARSE_JSON = "mobile_parse_json";

    public interface Callback {
        void onResult(String url);
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView webView;
    private String webUrl;
    private Callback callback;
    private final Runnable timeout = new Runnable() {
        @Override
        public void run() {
            finish("");
        }
    };

    public MobileParseHelper(Context context) {
        this.context = context;
    }

    /** 读取手机端「默认解析」：按名称从配置解析列表匹配，空则返回 null（自动嗅探）。 */
    public static ParseBean getDefaultParseBean() {
        try {
            String name = MobilePrefs.getString(HawkConfig.DEFAULT_PARSE, "");
            if (TextUtils.isEmpty(name)) return null;
            List<ParseBean> list = ApiConfig.get().getParseBeanList();
            if (list != null) {
                for (ParseBean pb : list) {
                    if (name.equals(pb.getName())) return pb;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 按「默认解析」解析地址：
     * - bean == null：系统 WebView 自动嗅探（保持原行为）
     * - type 0 普通嗅探：WebView 打开 bean.getUrl() + webUrl 嗅探
     * - type 1 json 解析：OkGo 请求 bean.getUrl() + encode(webUrl)，解析返回 url
     * - type 2 json 扩展：SuperParse.doJsonJx
     * - 其他类型：回退 WebView 嗅探 webUrl
     */
    public void parseWithBean(final ParseBean bean, final String webUrl,
                              final HashMap<String, String> headers, final Callback cb) {
        this.webUrl = webUrl;
        this.callback = cb;
        if (TextUtils.isEmpty(webUrl)) {
            finish("");
            return;
        }
        if (bean == null) {
            parse(webUrl, cb);
            return;
        }
        try {
            switch (bean.getType()) {
                case 0:
                    sniff(TextUtils.isEmpty(bean.getUrl()) ? webUrl : bean.getUrl() + webUrl, cb);
                    break;
                case 1:
                    parseJsonApi(bean, webUrl, cb);
                    break;
                case 2:
                    parseJsonExt(bean, webUrl, cb);
                    break;
                default:
                    parse(webUrl, cb);
                    break;
            }
        } catch (Throwable t) {
            finish("");
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    public void parse(String url, Callback cb) {
        sniff(url, cb);
    }

    private void sniff(String url, Callback cb) {
        this.webUrl = url;
        this.callback = cb;
        if (TextUtils.isEmpty(url)) {
            finish("");
            return;
        }
        try {
            webView = new WebView(context.getApplicationContext());
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setDatabaseEnabled(true);
            settings.setLoadWithOverviewMode(true);
            settings.setUseWideViewPort(true);
            settings.setUserAgentString("Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/94.0.0.0 Mobile Safari/537.36");
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, String url) {
                    checkUrl(url);
                    return false;
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    if (request != null && request.getUrl() != null) checkUrl(request.getUrl().toString());
                    return false;
                }

                @Override
                public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                    checkUrl(url);
                    return null;
                }

                @Override
                public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    if (request != null && request.getUrl() != null) checkUrl(request.getUrl().toString());
                    return null;
                }

                @Override
                public void onPageFinished(WebView view, String url) {
                    super.onPageFinished(view, url);
                    checkUrl(url);
                }
            });
            main.removeCallbacks(timeout);
            main.postDelayed(timeout, 15000);
            webView.loadUrl(url);
        } catch (Throwable t) {
            finish("");
        }
    }

    /** type 1：json 接口解析。 */
    private void parseJsonApi(final ParseBean bean, final String rawUrl, final Callback cb) {
        String encoded;
        try {
            encoded = URLEncoder.encode(rawUrl, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            encoded = rawUrl;
        }
        String reqUrl = (bean.getUrl() == null ? "" : bean.getUrl()) + encoded;
        try {
            OkGo.<String>get(reqUrl).tag(TAG_PARSE_JSON)
                    .execute(new AbsCallback<String>() {
                        @Override
                        public String convertResponse(okhttp3.Response response) throws Throwable {
                            return response.body() == null ? "" : response.body().string();
                        }

                        @Override
                        public void onSuccess(Response<String> response) {
                            dispatchJsonResult(response.body(), cb);
                        }

                        @Override
                        public void onError(Response<String> response) {
                            super.onError(response);
                            finish("");
                        }
                    });
            main.removeCallbacks(timeout);
            main.postDelayed(timeout, 15000);
        } catch (Throwable t) {
            finish("");
        }
    }

    /** type 2：json 扩展解析（SuperParse）。 */
    private void parseJsonExt(final ParseBean bean, final String rawUrl, final Callback cb) {
        final ExecutorService pool = Executors.newSingleThreadExecutor();
        pool.execute(new Runnable() {
            @Override
            public void run() {
                String json = "";
                try {
                    LinkedHashMap<String, String> jxs = new LinkedHashMap<>();
                    List<ParseBean> list = ApiConfig.get().getParseBeanList();
                    if (list != null) {
                        for (ParseBean p : list) {
                            if (p.getType() == 1) jxs.put(p.getName(), p.mixUrl());
                        }
                    }
                    JSONObject result = SuperParse.doJsonJx(jxs, rawUrl);
                    if (result == null) result = ApiConfig.get().jsonExt(bean.getUrl(), jxs, rawUrl);
                    if (result != null) json = result.toString();
                } catch (Throwable ignored) {
                }
                final String finalJson = json;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        pool.shutdownNow();
                        dispatchJsonResult(finalJson, cb);
                    }
                });
            }
        });
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, 20000);
    }

    private void dispatchJsonResult(String json, final Callback cb) {
        try {
            if (TextUtils.isEmpty(json)) {
                finish("");
                return;
            }
            JSONObject jsonPlayData = new JSONObject(json);
            JSONObject playData = jsonPlayData.optJSONObject("data");
            if (playData == null) playData = jsonPlayData;
            String url = playData.optString("url", jsonPlayData.optString("url", ""));
            if (url.startsWith("//")) url = "http:" + url;
            boolean needSniff = false;
            if (url.startsWith("video://")) {
                url = url.substring(8);
                needSniff = true;
            }
            url = DefaultConfig.checkReplaceProxy(url);
            if (!url.startsWith("http") && !url.startsWith("data:application")) {
                finish("");
                return;
            }
            needSniff = needSniff || playData.optInt("parse", jsonPlayData.optInt("parse", 0)) == 1;
            if (needSniff) {
                sniff(url, cb);
            } else {
                finish(url);
            }
        } catch (Throwable t) {
            finish("");
        }
    }

    private void checkUrl(final String url) {
        if (TextUtils.isEmpty(url) || callback == null) return;
        if (url.equals(webUrl)) return;
        if (VideoParseRuler.checkIsVideoForParse(webUrl, url)) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    finish(url);
                }
            });
        }
    }

    /** json 扩展嗅探：调用 core 的 SuperParse。 */
    public void parseJson(LinkedHashMap<String, String> jsonJxs, String url, Callback cb) {
        try {
            org.json.JSONObject result = SuperParse.doJsonJx(jsonJxs, url);
            if (result != null && cb != null) {
                String parsed = result.optString("url", "");
                if (TextUtils.isEmpty(parsed)) parsed = result.optString("playUrl", "");
                cb.onResult(parsed);
                return;
            }
        } catch (Throwable ignored) {
        }
        if (cb != null) cb.onResult("");
    }

    private void finish(String url) {
        main.removeCallbacks(timeout);
        Callback cb = callback;
        callback = null;
        if (cb != null) cb.onResult(url == null ? "" : url);
        destroy();
    }

    public void destroy() {
        main.removeCallbacks(timeout);
        callback = null;
        try {
            OkGo.getInstance().cancelTag(TAG_PARSE_JSON);
        } catch (Throwable ignored) {
        }
        if (webView != null) {
            try {
                webView.stopLoading();
                webView.setWebViewClient(null);
                webView.destroy();
            } catch (Throwable ignored) {
            }
            webView = null;
        }
    }
}
