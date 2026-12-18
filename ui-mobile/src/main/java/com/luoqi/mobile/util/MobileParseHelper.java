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

import com.github.tvbox.osc.util.VideoParseRuler;
import com.github.tvbox.osc.util.parser.SuperParse;

import java.util.HashMap;
import java.util.LinkedHashMap;

/**
 * 手机端网页解析嗅探：用系统 WebView 打开需要解析的页面，拦截视频地址请求。
 * 复用 core 的 VideoParseRuler 做地址判定，SuperParse 做 json 扩展嗅探。
 */
public final class MobileParseHelper {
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

    @SuppressLint("SetJavaScriptEnabled")
    public void parse(String url, Callback cb) {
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
