package com.luoqi.mobile.util;

import android.text.TextUtils;

import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.UA;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import com.orhanobut.hawk.Hawk;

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
            "https://movie.douban.com/j/new_search_subjects?sort=U&range=0,10&tags=&playable=1&start=0&year_range=";
    private static final String DOUBAN_REFERER = "https://movie.douban.com/";
    private static final String KEY_HOT_CACHE = "mobile_hot_words_cache";
    private static final String KEY_HOT_DAY = "mobile_hot_words_day";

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
        // 参考 CatTV：按天持久化热词，跨重启秒开搜索页，不重复请求
        List<String> daily = loadDailyCache();
        if (daily != null && !daily.isEmpty()) {
            cached = daily;
            callback.onResult(withFallbacks(daily));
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
                List<String> net = loadFromNet();
                if (net.isEmpty()) {
                    MobileUi.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(defaults());
                        }
                    });
                    return;
                }
                final List<String> finalResult = withFallbacks(net);
                cached = finalResult;
                saveDailyCache(finalResult);
                MobileUi.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onResult(finalResult);
                    }
                });
            }
        }, "mobile-hot-words").start();
    }

    private static String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
    }

    private static List<String> loadDailyCache() {
        try {
            if (!todayKey().equals(Hawk.get(KEY_HOT_DAY, ""))) return null;
            ArrayList<String> words = Hawk.get(KEY_HOT_CACHE, new ArrayList<String>());
            if (words == null || words.isEmpty()) return null;
            return new ArrayList<String>(words);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void saveDailyCache(List<String> words) {
        try {
            Hawk.put(KEY_HOT_CACHE, new ArrayList<String>(words));
            Hawk.put(KEY_HOT_DAY, todayKey());
        } catch (Throwable ignored) {
        }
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
        int year = Calendar.getInstance().get(Calendar.YEAR);
        try {
            OkHttpClient client = OkGoHelper.getDefaultClient();
            if (client == null) client = new OkHttpClient();
            Request request = new Request.Builder()
                    .url(HOT_SEARCH_URL + year + "," + year)
                    .header("User-Agent", UA.randomOne())
                    .header("Referer", DOUBAN_REFERER)
                    .build();
            Response response = client.newCall(request).execute();
            try {
                if (response.body() != null) {
                    String body = response.body().string();
                    if (!TextUtils.isEmpty(body)) {
                        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
                        parseHotTitles(data, root.getAsJsonArray("data"));
                        parseHotTitles(data, root.getAsJsonArray("subjects"));
                    }
                }
            } finally {
                response.close();
            }
        } catch (Throwable ignored) {
        }
        return data;
    }

    private static void parseHotTitles(List<String> out, JsonArray subjects) {
        if (subjects == null) return;
        for (JsonElement ele : subjects) {
            try {
                JsonObject obj = ele.getAsJsonObject();
                if (obj.has("title") && !obj.get("title").isJsonNull()) {
                    addHotWord(out, obj.get("title").getAsString());
                }
            } catch (Throwable ignored) {
            }
        }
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
