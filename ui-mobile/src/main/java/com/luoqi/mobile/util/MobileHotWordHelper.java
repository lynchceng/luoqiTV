package com.luoqi.mobile.util;

import android.text.TextUtils;

import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.UA;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 手机端热门搜索词获取：对齐 TV 端 SearchActivity 的热词逻辑。
 * 优先请求豆瓣热门剧集接口提取片名作为热词，失败或为空时用内置默认热词兜底，
 * 并在进程内缓存，避免每次进入搜索页重复请求。
 */
public final class MobileHotWordHelper {
    public interface Callback {
        void onResult(List<String> words);
    }

    private static final String HOT_SEARCH_URL =
            "https://movie.douban.com/j/search_subjects?type=tv&tag=%E7%83%AD%E9%97%A8&sort=recommend&page_limit=20&page_start=0";

    private static final int MAX_HOT_WORDS = 20;

    private static final String[] DEFAULT_HOT_WORDS = {
            "家业", "主角", "低智商犯罪", "苏超", "书卷一梦",
            "美人余", "藏海传", "长安的荔枝", "庆余年", "凡人修仙传",
            "云初令", "欢迎来龙餐馆", "八仙！", "给阿嬷的情书", "此刻的生活",
            "什么意思夫妇", "蜘蛛侠：崭新之日", "挽救计划", "两京十五日", "空枪"
    };

    private static volatile List<String> cached;
    private static boolean requested;

    private MobileHotWordHelper() {
    }

    /** 仅供本地联想匹配读取已缓存热词，不触发网络请求。 */
    public static List<String> getCachedWords() {
        List<String> hit = cached;
        return hit != null && !hit.isEmpty() ? hit : defaults();
    }

    public static void fetch(final Callback callback) {
        if (callback == null) return;
        List<String> hit = cached;
        if (hit != null && !hit.isEmpty()) {
            callback.onResult(withFallbacks(hit));
            return;
        }
        synchronized (MobileHotWordHelper.class) {
            if (cached != null && !cached.isEmpty()) {
                callback.onResult(withFallbacks(cached));
                return;
            }
            if (requested) {
                callback.onResult(defaults());
                return;
            }
            requested = true;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<String> result = withFallbacks(loadFromNet());
                final List<String> finalResult = result;
                cached = finalResult;
                MobileUi.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onResult(finalResult);
                    }
                });
            }
        }, "mobile-hot-words").start();
    }

    private static List<String> defaults() {
        List<String> list = new ArrayList<>();
        for (String word : DEFAULT_HOT_WORDS) list.add(word);
        return list;
    }

    /** 网络热词不足 20 条时用默认热词补齐，保证热搜榜始终展示满 20 个词条。 */
    private static List<String> withFallbacks(List<String> data) {
        List<String> result = data == null ? new ArrayList<String>() : new ArrayList<>(data);
        for (String word : DEFAULT_HOT_WORDS) {
            if (result.size() >= MAX_HOT_WORDS) break;
            if (!TextUtils.isEmpty(word) && !result.contains(word)) {
                result.add(word);
            }
        }
        return result.size() > MAX_HOT_WORDS
                ? new ArrayList<>(result.subList(0, MAX_HOT_WORDS)) : result;
    }

    private static List<String> loadFromNet() {
        List<String> data = new ArrayList<>();
        try {
            OkHttpClient client = OkGoHelper.getDefaultClient();
            if (client == null) client = new OkHttpClient();
            Request request = new Request.Builder()
                    .url(HOT_SEARCH_URL)
                    .header("User-Agent", UA.randomOne())
                    .build();
            Response response = client.newCall(request).execute();
            try {
                if (response.body() != null) {
                    String body = response.body().string();
                    if (!TextUtils.isEmpty(body)) {
                        JsonArray subjects = JsonParser.parseString(body)
                                .getAsJsonObject().getAsJsonArray("subjects");
                        if (subjects != null) {
                            for (JsonElement ele : subjects) {
                                try {
                                    JsonObject obj = ele.getAsJsonObject();
                                    if (obj.has("title") && !obj.get("title").isJsonNull()) {
                                        addHotWord(data, obj.get("title").getAsString());
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    }
                }
            } finally {
                response.close();
            }
        } catch (Throwable ignored) {
        }
        return data;
    }

    private static void addHotWord(List<String> data, String title) {
        String word = cleanHotWord(title);
        if (!TextUtils.isEmpty(word) && !data.contains(word)) {
            data.add(word);
        }
    }

    private static String cleanHotWord(String title) {
        if (TextUtils.isEmpty(title)) return "";
        return title.trim().replaceAll("<|>|《|》|-", "").split(" ")[0];
    }
}
