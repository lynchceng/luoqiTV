package com.luoqi.mobile.util;

import android.text.TextUtils;

import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.UA;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 手机端搜索框「猜你想搜」联想词：对齐 TV 端 SearchActivity 的智能联想接口，
 * 取回最多 20 条相关词条；网络失败或不足时用搜索历史与热词本地匹配补齐。
 * 仅用于 ui-mobile，不改动 TV 端或 core。
 */
public final class MobileSuggestHelper {
    public interface Callback {
        void onResult(List<String> words);
    }

    private static final String SUGGEST_URL =
            "https://tv.aiseet.atianqi.com/i-tvbin/qtv_video/search/get_search_smart_box";
    private static final int MAX_SUGGEST = 20;
    private static final int SUGGEST_TIMEOUT_SEC = 2;

    private static final AtomicInteger SEQUENCE = new AtomicInteger(0);
    private static volatile int activeSeq = 0;
    private static volatile Call activeCall;

    private MobileSuggestHelper() {
    }

    /** 取消上一条在途联想请求，参考 CatTV 的 suggestJob.cancel()。 */
    public static void cancel() {
        activeSeq = SEQUENCE.incrementAndGet();
        Call call = activeCall;
        if (call != null) call.cancel();
        activeCall = null;
    }

    public static void fetch(final String keyword, final Callback callback) {
        if (callback == null) return;
        final String key = keyword == null ? "" : keyword.trim();
        if (TextUtils.isEmpty(key)) {
            callback.onResult(new ArrayList<String>());
            return;
        }
        cancel();
        final int seq = activeSeq;
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (seq != activeSeq) return;
                List<String> words = loadFromNet(key, seq);
                if (seq != activeSeq) return;
                if (words.size() < MAX_SUGGEST) {
                    appendLocalMatches(words, key, MAX_SUGGEST - words.size());
                }
                final List<String> result = trim(words, MAX_SUGGEST);
                MobileUi.post(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != activeSeq) return;
                        callback.onResult(result);
                    }
                });
            }
        }, "mobile-suggest").start();
    }

    private static List<String> loadFromNet(String key, int seq) {
        List<String> data = new ArrayList<>();
        OkHttpClient base = OkGoHelper.getDefaultClient();
        OkHttpClient.Builder builder = base == null ? new OkHttpClient.Builder() : base.newBuilder();
        OkHttpClient client = builder
                .connectTimeout(SUGGEST_TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(SUGGEST_TIMEOUT_SEC, TimeUnit.SECONDS)
                .writeTimeout(SUGGEST_TIMEOUT_SEC, TimeUnit.SECONDS)
                .build();
        HttpUrl url = HttpUrl.parse(SUGGEST_URL)
                .newBuilder()
                .addQueryParameter("format", "json")
                .addQueryParameter("page_num", "0")
                .addQueryParameter("page_size", String.valueOf(MAX_SUGGEST))
                .addQueryParameter("key", key)
                .build();
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", UA.randomOne())
                .build();
        Response response = null;
        Call call = client.newCall(request);
        activeCall = call;
        try {
            response = call.execute();
            if (seq != activeSeq) return data;
            if (response.body() == null) return data;
            String body = response.body().string();
            if (TextUtils.isEmpty(body)) return data;
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonArray groups = root.getAsJsonObject("data")
                    .getAsJsonObject("search_data")
                    .getAsJsonArray("vecGroupData");
            if (groups == null || groups.size() == 0) return data;
            JsonArray items = groups.get(0).getAsJsonObject().getAsJsonArray("group_data");
            if (items == null) return data;
            for (JsonElement ele : items) {
                try {
                    String word = ele.getAsJsonObject()
                            .getAsJsonObject("dtReportInfo")
                            .getAsJsonObject("reportData")
                            .get("keyword_txt").getAsString();
                    addWord(data, word);
                    if (data.size() >= MAX_SUGGEST) break;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (activeCall == call) activeCall = null;
            if (response != null) response.close();
        }
        return data;
    }

    /** 网络结果不足时用搜索历史 + 热词按相关度补齐，只保留与关键词有关的词条。 */
    private static void appendLocalMatches(List<String> out, String key, int limit) {
        if (limit <= 0) return;
        List<String> pool = new ArrayList<>();
        try {
            ArrayList<String> history = Hawk.get(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
            if (history != null) pool.addAll(history);
        } catch (Throwable ignored) {
        }
        List<String> hot = MobileHotWordHelper.getCachedWords();
        if (hot != null) pool.addAll(hot);
        List<String> matched = new ArrayList<>();
        final String lowerKey = key.toLowerCase();
        for (String raw : pool) {
            String word = clean(raw);
            if (TextUtils.isEmpty(word) || out.contains(word) || matched.contains(word)) continue;
            int score = matchScore(word.toLowerCase(), lowerKey);
            if (score > 0) matched.add(word);
        }
        Collections.sort(matched, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int diff = matchScore(b.toLowerCase(), lowerKey) - matchScore(a.toLowerCase(), lowerKey);
                return diff != 0 ? diff : a.compareTo(b);
            }
        });
        for (String word : matched) {
            if (out.size() >= MAX_SUGGEST || limit <= 0) break;
            out.add(word);
            limit--;
        }
    }

    private static int matchScore(String word, String key) {
        if (word.equals(key)) return 4;
        if (word.startsWith(key) || key.startsWith(word)) return 3;
        if (word.contains(key) || key.contains(word)) return 2;
        int hits = 0;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c != ' ' && word.indexOf(c) >= 0) hits++;
        }
        return key.length() >= 2 && hits >= Math.min(2, key.length()) ? 1 : 0;
    }

    private static void addWord(List<String> out, String raw) {
        String word = clean(raw);
        if (!TextUtils.isEmpty(word) && !out.contains(word) && out.size() < MAX_SUGGEST) {
            out.add(word);
        }
    }

    private static String clean(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String word = raw.trim().replace("\n", " ").replace("\r", " ");
        return word.length() > 60 ? word.substring(0, 60) : word;
    }

    private static List<String> trim(List<String> data, int max) {
        if (data == null) return new ArrayList<String>();
        return data.size() > max ? new ArrayList<>(data.subList(0, max)) : data;
    }
}
