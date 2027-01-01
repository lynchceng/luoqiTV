package com.luoqi.mobile.util;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Looper;
import android.text.TextUtils;

import com.github.tvbox.osc.bean.Subtitle;
import com.github.tvbox.osc.cache.CacheManager;
import com.github.tvbox.osc.subtitle.SubtitleLoadSuccessResult;
import com.github.tvbox.osc.subtitle.SubtitleLoader;
import com.github.tvbox.osc.subtitle.widget.SimpleSubtitleView;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.MD5;
import com.github.tvbox.osc.util.OkGoHelper;
import com.lzy.okgo.OkGo;
import com.lzy.okgo.callback.AbsCallback;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 手机端字幕：assrt 在线搜索 / 详情 / 直链解析，与 TV 端 SubtitleViewModel 使用同一个字幕源。
 */
public final class MobileSubtitleHelper {
    public interface Callback<T> {
        void onResult(T value);
    }

    private static final Pattern ONTHEFLY = Pattern.compile("onthefly\\(\"(\\d+)\",\"(\\d+)\",\"([\\s\\S]*)\"\\)");

    private MobileSubtitleHelper() {
    }

    public static void search(final String title, final Callback<List<Subtitle>> callback) {
        if (callback == null || TextUtils.isEmpty(title)) return;
        tryCandidates(title, MobileDanmuQuery.candidates(title), 0, callback);
    }

    /** 用户自定义关键字搜索（对齐 TV 端 SearchSubtitleDialog 的手动搜索）：按输入原样请求 assrt。 */
    public static void searchByKeyword(final String keyword, final Callback<List<Subtitle>> callback) {
        if (callback == null || TextUtils.isEmpty(keyword)) return;
        tryCandidates(keyword, java.util.Collections.singletonList(keyword.trim()), 0, callback);
    }

    /** 与弹幕一致：按清洗片名 → 去季名 → 原始名依次尝试，任一候选有结果即停止。 */
    private static void tryCandidates(final String original, final List<String> candidates,
                                      final int index, final Callback<List<Subtitle>> callback) {
        if (index >= candidates.size()) {
            callback.onResult(new ArrayList<Subtitle>());
            return;
        }
        final String keyword = candidates.get(index);
        try {
            OkGo.<String>get("https://secure.assrt.net/sub/")
                    .params("searchword", keyword)
                    .params("sort", "rank")
                    .params("page", 1)
                    .params("no_redir", "1")
                    .execute(new AbsCallback<String>() {
                        @Override
                        public void onSuccess(com.lzy.okgo.model.Response<String> response) {
                            List<Subtitle> result = new ArrayList<>();
                            try {
                                Document doc = Jsoup.parse(response.body());
                                Elements items = doc.select(".resultcard .sublist_box_title a.introtitle");
                                for (Element item : items) {
                                    String name = item.attr("title");
                                    String href = item.attr("href");
                                    if (TextUtils.isEmpty(href)) continue;
                                    if (!contains(name, keyword) && !contains(name, original)) continue;
                                    Subtitle one = new Subtitle();
                                    one.setName(name);
                                    one.setUrl("https://assrt.net" + href);
                                    one.setIsZip(true);
                                    result.add(one);
                                }
                            } catch (Throwable ignored) {
                            }
                            if (result.isEmpty()) {
                                tryCandidates(original, candidates, index + 1, callback);
                            } else {
                                callback.onResult(result);
                            }
                        }

                        @Override
                        public String convertResponse(Response response) throws Throwable {
                            return response.body() == null ? "" : response.body().string();
                        }

                        @Override
                        public void onError(com.lzy.okgo.model.Response<String> response) {
                            tryCandidates(original, candidates, index + 1, callback);
                        }
                    });
        } catch (Throwable t) {
            tryCandidates(original, candidates, index + 1, callback);
        }
    }

    public static void listFiles(final Subtitle subtitle, final Callback<List<Subtitle>> callback) {
        if (callback == null || subtitle == null) return;
        try {
            OkGo.<String>get(subtitle.getUrl()).execute(new AbsCallback<String>() {
                @Override
                public void onSuccess(com.lzy.okgo.model.Response<String> response) {
                    callback.onResult(parseDetail(response.body()));
                }

                @Override
                public String convertResponse(Response response) throws Throwable {
                    return response.body() == null ? "" : response.body().string();
                }

                @Override
                public void onError(com.lzy.okgo.model.Response<String> response) {
                    callback.onResult(new ArrayList<Subtitle>());
                }
            });
        } catch (Throwable t) {
            callback.onResult(new ArrayList<Subtitle>());
        }
    }

    private static List<Subtitle> parseDetail(String content) {
        List<Subtitle> result = new ArrayList<>();
        try {
            Document doc = Jsoup.parse(content == null ? "" : content);
            Elements items = doc.select("#detail-filelist .waves-effect");
            if (!items.isEmpty()) {
                for (Element item : items) {
                    String onclick = item.attr("onclick");
                    if (TextUtils.isEmpty(onclick)) continue;
                    Matcher matcher = ONTHEFLY.matcher(onclick);
                    if (!matcher.find()) continue;
                    String fileName = matcher.group(3);
                    if (!supported(fileName)) continue;
                    Subtitle one = new Subtitle();
                    Element name = item.selectFirst("#filelist-name");
                    one.setName(name == null ? fileName : name.text());
                    one.setUrl(String.format("https://secure.assrt.net/download/%s/-/%s/%s",
                            matcher.group(1), matcher.group(2), matcher.group(3)));
                    one.setIsZip(false);
                    result.add(one);
                }
                return result;
            }
            Element link = doc.selectFirst(".download a#btn_download");
            if (link == null) return result;
            String href = link.attr("href");
            if (!supported(href)) return result;
            Subtitle one = new Subtitle();
            String title = href.substring(href.lastIndexOf("/") + 1);
            try {
                one.setName(URLDecoder.decode(title, "UTF-8"));
            } catch (Throwable ignored) {
                one.setName(title);
            }
            one.setUrl("https://assrt.net" + href);
            one.setIsZip(false);
            result.add(one);
        } catch (Throwable ignored) {
        }
        return result;
    }

    /** 字幕下载接口会 302 到真实地址，取 location 后交给 SimpleSubtitleView 加载。 */
    public static void resolveUrl(final Subtitle subtitle, final Callback<String> callback) {
        if (callback == null || subtitle == null) return;
        try {
            Request request = new Request.Builder().url(subtitle.getUrl())
                    .header("Referer", "https://secure.assrt.net")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/94.0.0.0 Safari/537.36")
                    .build();
            OkHttpClient base = OkGoHelper.getDefaultClient();
            OkHttpClient.Builder builder = base != null ? base.newBuilder() : new OkHttpClient.Builder();
            builder.connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
                    .followRedirects(false).followSslRedirects(false);
            builder.build().newCall(request).enqueue(new okhttp3.Callback() {
                @Override
                public void onFailure(Call call, java.io.IOException e) {
                    post(callback, "");
                }

                @Override
                public void onResponse(Call call, Response response) {
                    String location = response.header("location");
                    response.close();
                    post(callback, TextUtils.isEmpty(location) ? subtitle.getUrl() : location);
                }
            });
        } catch (Throwable t) {
            callback.onResult(subtitle.getUrl());
        }
    }

    /** 把（本地或网络）字幕装载到播放页字幕视图，并缓存字幕路径。 */
    public static void load(final String path, final String cacheKey, final SimpleSubtitleView view, final Callback<String> callback) {
        if (TextUtils.isEmpty(path)) return;
        SubtitleLoader.loadSubtitle(path, new SubtitleLoader.Callback() {
            @Override
            public void onSuccess(SubtitleLoadSuccessResult result) {
                String finalPath = result == null || TextUtils.isEmpty(result.subtitlePath) ? path : result.subtitlePath;
                if (view != null) {
                    view.setVisibility(android.view.View.VISIBLE);
                    view.setSubtitlePath(finalPath);
                }
                if (!TextUtils.isEmpty(cacheKey)) {
                    try {
                        CacheManager.save(MD5.string2MD5(cacheKey), finalPath);
                    } catch (Throwable ignored) {
                    }
                }
                if (callback != null) callback.onResult(finalPath);
            }

            @Override
            public void onError(Exception exception) {
                if (callback != null) callback.onResult("");
            }
        });
    }

    /** 系统文件选择器返回的 Uri 复制到应用缓存，供本地字幕加载。 */
    public static String copyUriToCache(Activity activity, Uri uri) {
        if (activity == null || uri == null) return "";
        InputStream input = null;
        FileOutputStream output = null;
        try {
            input = activity.getContentResolver().openInputStream(uri);
            if (input == null) return "";
            File dir = new File(FileUtils.getExternalCachePath(), "subtitle");
            if (!dir.exists()) dir.mkdirs();
            String name = "local_" + System.currentTimeMillis() + ".srt";
            File file = new File(dir, name);
            output = new FileOutputStream(file);
            byte[] buffer = new byte[8192];
            int len;
            while ((len = input.read(buffer)) != -1) output.write(buffer, 0, len);
            return file.getAbsolutePath();
        } catch (Throwable ignored) {
            return "";
        } finally {
            try {
                if (input != null) input.close();
            } catch (Throwable ignored) {
            }
            try {
                if (output != null) output.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 扫描常用外置目录中的本地字幕文件（最近修改优先，最多 40 个）。
     * 用于全屏内紧凑右侧抽屉直接选择，避免调起 OEM 的大面积系统文件选择页。
     */
    public static List<File> findLocalSubtitles(Context ctx) {
        List<File> result = new ArrayList<File>();
        List<File> roots = new ArrayList<File>();
        try {
            roots.add(new File(FileUtils.getExternalCachePath(), "subtitle"));
            roots.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
            roots.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS));
            roots.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES));
            if (ctx != null) roots.add(ctx.getExternalFilesDir(null));
        } catch (Throwable ignored) {
        }
        for (File root : roots) {
            if (root == null || !root.exists() || !root.isDirectory()) continue;
            File[] children = root.listFiles();
            if (children == null) continue;
            Arrays.sort(children, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            for (File file : children) {
                if (file == null || !file.isFile() || !supported(file.getName())) continue;
                result.add(file);
                if (result.size() >= 40) return result;
            }
        }
        Collections.sort(result, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return result;
    }

    private static boolean contains(String name, String keyword) {
        if (TextUtils.isEmpty(name) || TextUtils.isEmpty(keyword)) return false;
        return name.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT));
    }

    private static boolean supported(String name) {
        if (TextUtils.isEmpty(name)) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".srt") || lower.endsWith(".ass") || lower.endsWith(".ssa")
                || lower.endsWith(".vtt") || lower.endsWith(".stl") || lower.endsWith(".ttml");
    }

    private static void post(final Callback<String> callback, final String value) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback.onResult(value);
        } else {
            MobileUi.post(new Runnable() {
                @Override
                public void run() {
                    callback.onResult(value);
                }
            });
        }
    }
}
