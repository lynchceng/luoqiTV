package com.luoqi.mobile.util;

import android.text.TextUtils;
import android.util.Xml;

import com.github.tvbox.osc.bean.Epginfo;
import com.github.tvbox.osc.util.EpgUtil;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.UA;
import com.orhanobut.hawk.Hawk;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.IOException;
import java.io.StringReader;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 手机端 EPG 获取与解析：支持 XMLTV 与常见的 JSON 节目单接口（{name}/{date} 模板）。
 * 查询策略对齐 TV 端：多候选频道名顺序重试 + 「未提供」哨兵识别 + 默认地址兜底 + 内存缓存。
 */
public final class MobileEpgHelper {
    public interface Callback {
        void onResult(List<Epginfo> list);
    }

    public static final String DEFAULT_EPG = "http://epg.51zmt.top:8000/api/diyp/?ch={name}&date={date}";

    private static final TimeZone GMT8 = TimeZone.getTimeZone("GMT+8:00");
    private static final int CACHE_MAX = 120;
    private static final Map<String, List<Epginfo>> CACHE = new HashMap<String, List<Epginfo>>();
    private static final String[] EPG_ARRAY_KEYS = {
            "epg_data", "data", "epg", "list", "programs", "programme", "result", "items"
    };
    private static final Pattern CCTV_PATTERN =
            Pattern.compile("(?i)^(CCTV\\d+(?:\\+|K)?)(?:[\\u4e00-\\u9fa5].*|$)");

    private MobileEpgHelper() {
    }

    public static String getConfiguredAddress() {
        String user = Hawk.get(HawkConfig.EPG_URL, "");
        if (user != null && user.trim().length() >= 5) return user.trim();
        return DEFAULT_EPG;
    }

    public static String dateKey(Date date) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(GMT8);
        return f.format(date == null ? new Date() : date);
    }

    public static void fetch(final String channelName, final Date date, final Callback callback) {
        if (callback == null) return;
        final String name = channelName == null ? "" : channelName.trim();
        if (name.isEmpty()) {
            callback.onResult(new ArrayList<Epginfo>());
            return;
        }
        final Date day = date == null ? new Date() : date;
        final String dayKey = dateKey(day);
        final String address = getConfiguredAddress();
        List<Epginfo> cached = getCache(address, name, dayKey);
        if (cached != null) {
            post(cached, callback);
            return;
        }
        final List<String> queryNames = buildQueryNames(name);
        requestQuery(address, DEFAULT_EPG.equals(address), queryNames, 0, name, day, dayKey, callback);
    }

    /** 按候选频道名依次请求；结果为空或「未提供」时自动尝试下一个候选名。 */
    private static void requestQuery(final String address, final boolean isDefaultAddress,
                                     final List<String> queryNames, final int index,
                                     final String channelName, final Date day, final String dayKey,
                                     final Callback callback) {
        if (queryNames.isEmpty() || index >= queryNames.size()) {
            // 自定义地址全部候选失败时，最后回退一次默认地址
            if (!isDefaultAddress) {
                List<String> defaultNames = buildQueryNames(channelName);
                requestQuery(DEFAULT_EPG, true, defaultNames, 0, channelName, day, dayKey, callback);
            } else {
                post(new ArrayList<Epginfo>(), callback);
            }
            return;
        }
        final String queryName = queryNames.get(index);
        final String url;
        try {
            url = buildUrl(address, queryName, dayKey);
        } catch (Throwable th) {
            requestQuery(address, isDefaultAddress, queryNames, index + 1,
                    channelName, day, dayKey, callback);
            return;
        }
        try {
            OkHttpClient base = OkGoHelper.getDefaultClient();
            OkHttpClient.Builder builder = base == null
                    ? new OkHttpClient.Builder() : base.newBuilder();
            builder.connectTimeout(8, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .writeTimeout(10, TimeUnit.SECONDS);
            OkHttpClient client = builder.build();
            Request request = new Request.Builder()
                    .url(url)
                    .header("User-Agent", UA.randomOne())
                    .build();
            client.newCall(request).enqueue(new okhttp3.Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    requestQuery(address, isDefaultAddress, queryNames, index + 1,
                            channelName, day, dayKey, callback);
                }

                @Override
                public void onResponse(Call call, Response response) {
                    List<Epginfo> result = new ArrayList<Epginfo>();
                    try {
                        if (response.body() != null) {
                            String body = response.body().string();
                            if (!TextUtils.isEmpty(body)) {
                                result = parse(body, channelName, day);
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                    if (response.isSuccessful() && !result.isEmpty()) {
                        putCache(address, channelName, dayKey, result);
                        post(result, callback);
                    } else {
                        requestQuery(address, isDefaultAddress, queryNames, index + 1,
                                channelName, day, dayKey, callback);
                    }
                }
            });
        } catch (Throwable th) {
            requestQuery(address, isDefaultAddress, queryNames, index + 1,
                    channelName, day, dayKey, callback);
        }
    }

    private static void post(final List<Epginfo> list, final Callback callback) {
        MobileUi.post(new Runnable() {
            @Override
            public void run() {
                callback.onResult(list);
            }
        });
    }

    private static String cacheKey(String address, String channelName, String dayKey) {
        return dayKey + "_" + address + "_" + normalizeName(channelName);
    }

    private static List<Epginfo> getCache(String address, String channelName, String dayKey) {
        synchronized (CACHE) {
            List<Epginfo> cached = CACHE.get(cacheKey(address, channelName, dayKey));
            return cached == null ? null : new ArrayList<Epginfo>(cached);
        }
    }

    private static void putCache(String address, String channelName, String dayKey, List<Epginfo> list) {
        if (list == null || list.isEmpty()) return;
        synchronized (CACHE) {
            if (CACHE.size() >= CACHE_MAX) CACHE.clear();
            CACHE.put(cacheKey(address, channelName, dayKey), new ArrayList<Epginfo>(list));
        }
    }

    private static String firstPartBeforeSpace(String name) {
        if (name == null) return "";
        int space = name.indexOf(' ');
        return space > 0 ? name.substring(0, space) : name;
    }

    /** 与 TV 端一致的 CCTV 频道名规格化：CCTV1 综合 / CCTV-1综合 → CCTV1。 */
    private static String normalizeEpgChannelName(String name) {
        if (name == null) return "";
        String trim = name.trim();
        String compact = trim.replace("-", "").replace(" ", "");
        Matcher cctvMatcher = CCTV_PATTERN.matcher(compact);
        if (cctvMatcher.matches()) {
            return cctvMatcher.group(1).toUpperCase(Locale.ROOT);
        }
        if (compact.toUpperCase(Locale.ROOT).startsWith("CCTV")) {
            return compact.toUpperCase(Locale.ROOT);
        }
        return trim;
    }

    private static String epgIdOf(String name) {
        if (TextUtils.isEmpty(name)) return "";
        try {
            EpgUtil.init();
            String[] info = EpgUtil.getEpgInfo(name);
            if (info != null && info.length > 1 && !TextUtils.isEmpty(info[1])) {
                return info[1].trim();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static void addQueryName(List<String> names, String name) {
        if (name == null) return;
        String trimmed = name.trim();
        if (trimmed.isEmpty() || names.contains(trimmed)) return;
        names.add(trimmed);
    }

    private static List<String> buildQueryNames(String channelName) {
        List<String> names = new ArrayList<String>();
        String first = firstPartBeforeSpace(channelName);
        String real = normalizeEpgChannelName(first);
        addQueryName(names, epgIdOf(first));
        addQueryName(names, epgIdOf(real));
        addQueryName(names, real);
        addQueryName(names, normalizeName(first));
        addQueryName(names, first);
        addQueryName(names, channelName);
        if (names.isEmpty()) names.add("");
        return names;
    }

    private static boolean isTemplateEpgAddress(String address) {
        return address != null && (address.contains("{name}") || address.contains("{date}"));
    }

    private static boolean isXmlEpgAddress(String address) {
        if (address == null) return false;
        String lower = address.toLowerCase(Locale.ROOT);
        int query = lower.indexOf("?");
        if (query >= 0) lower = lower.substring(0, query);
        return lower.endsWith(".xml");
    }

    private static String encodeEpgParam(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8").replace("+", "%20");
        } catch (Throwable th) {
            return value == null ? "" : value;
        }
    }

    private static String buildUrl(String address, String queryName, String dayKey) {
        if (isTemplateEpgAddress(address)) {
            return address.replace("{name}", encodeEpgParam(queryName)).replace("{date}", dayKey);
        }
        if (isXmlEpgAddress(address)) return address;
        String sep = address.contains("?") ? "&" : "?";
        return address + sep + "ch=" + encodeEpgParam(queryName) + "&date=" + dayKey;
    }

    public static List<Epginfo> parse(String body, String channelName, Date date) {
        List<Epginfo> list = new ArrayList<Epginfo>();
        if (TextUtils.isEmpty(body)) return list;
        String trim = body.trim();
        try {
            if (trim.startsWith("<")) {
                list = parseXml(trim, channelName, date);
            } else {
                list = parseJson(trim, date);
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(list, new Comparator<Epginfo>() {
            @Override
            public int compare(Epginfo left, Epginfo right) {
                return left.datestart - right.datestart;
            }
        });
        for (int i = 0; i < list.size(); i++) {
            list.get(i).index = i;
        }
        return list;
    }

    private static String normalizeName(String name) {
        if (name == null) return "";
        return name.replace(" ", "").replace("　", "").replace("-", "")
                .replace("_", "").toLowerCase(Locale.ROOT);
    }

    private static String cleanEpgTitle(String title) {
        if (title == null) return "";
        return title.replace(" --免费使用", "").replace("--免费使用", "").trim();
    }

    private static boolean isUnavailableEpgText(String text) {
        return text != null && (text.contains("未提供") || text.contains("暂无"));
    }

    // ---------------- XMLTV ----------------

    private static void addTarget(Set<String> targets, String name) {
        String normalized = normalizeName(name);
        if (!normalized.isEmpty()) targets.add(normalized);
    }

    private static List<Epginfo> parseXml(String xml, String channelName, Date date) throws Exception {
        Set<String> targets = new HashSet<String>();
        addTarget(targets, channelName);
        addTarget(targets, firstPartBeforeSpace(channelName));
        addTarget(targets, normalizeEpgChannelName(firstPartBeforeSpace(channelName)));
        Set<String> ids = new HashSet<String>();
        List<String[]> programmes = new ArrayList<String[]>();
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader(xml));
        int event = parser.getEventType();
        String currentId = null;
        String currentTitle = "";
        String currentStart = "";
        String currentStop = "";
        boolean inChannel = false;
        boolean inProgramme = false;
        while (event != XmlPullParser.END_DOCUMENT) {
            String tag = parser.getName();
            if (event == XmlPullParser.START_TAG) {
                if ("channel".equalsIgnoreCase(tag)) {
                    inChannel = true;
                    currentId = parser.getAttributeValue(null, "id");
                    if (currentId != null && targets.contains(normalizeName(currentId))) {
                        ids.add(currentId);
                    }
                } else if ("display-name".equalsIgnoreCase(tag) && inChannel) {
                    String text = parser.nextText();
                    if (currentId != null && targets.contains(normalizeName(text))) {
                        ids.add(currentId);
                    }
                } else if ("programme".equalsIgnoreCase(tag)) {
                    inProgramme = true;
                    currentId = parser.getAttributeValue(null, "channel");
                    currentStart = parser.getAttributeValue(null, "start");
                    currentStop = parser.getAttributeValue(null, "stop");
                    currentTitle = "";
                } else if ("title".equalsIgnoreCase(tag) && inProgramme) {
                    currentTitle = parser.nextText();
                }
            } else if (event == XmlPullParser.END_TAG) {
                if ("channel".equalsIgnoreCase(tag)) {
                    inChannel = false;
                } else if ("programme".equalsIgnoreCase(tag)) {
                    inProgramme = false;
                    boolean matched = (currentId != null && ids.contains(currentId))
                            || (currentId != null && targets.contains(normalizeName(currentId)));
                    String title = cleanEpgTitle(currentTitle);
                    if (matched && !TextUtils.isEmpty(title) && !isUnavailableEpgText(title)) {
                        programmes.add(new String[]{title, currentStart, currentStop});
                    }
                }
            }
            event = parser.next();
        }
        Date dayStart = getDayStart(date);
        Date dayEnd = new Date(dayStart.getTime() + 24 * 3600 * 1000L);
        List<Epginfo> list = new ArrayList<Epginfo>();
        for (String[] p : programmes) {
            Date start = parseXmlTime(p[1]);
            Date stop = parseXmlTime(p[2]);
            if (start == null) continue;
            if (stop == null || !stop.after(start)) stop = new Date(start.getTime() + 30 * 60 * 1000L);
            if (!start.before(dayEnd) || !stop.after(dayStart)) continue;
            addEpg(list, date, p[0], start, stop);
        }
        return list;
    }

    private static Date getDayStart(Date date) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(GMT8);
        return f.parse(f.format(date == null ? new Date() : date));
    }

    private static Date parseXmlTime(String value) {
        if (TextUtils.isEmpty(value)) return null;
        String v = value.trim();
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US);
            return f.parse(v);
        } catch (Throwable ignored) {
        }
        try {
            String digits = v.replaceAll("[^0-9]", "");
            if (digits.length() >= 14) {
                SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
                f.setTimeZone(GMT8);
                return f.parse(digits.substring(0, 14));
            } else if (digits.length() >= 12) {
                SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmm", Locale.US);
                f.setTimeZone(GMT8);
                return f.parse(digits.substring(0, 12));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ---------------- JSON ----------------

    private static JSONArray findJsonArray(JSONObject object) {
        for (String key : EPG_ARRAY_KEYS) {
            Object value = object.opt(key);
            if (value instanceof JSONArray) return (JSONArray) value;
        }
        for (String key : EPG_ARRAY_KEYS) {
            Object value = object.opt(key);
            if (value instanceof JSONObject) {
                JSONObject sub = (JSONObject) value;
                for (String subKey : EPG_ARRAY_KEYS) {
                    Object subValue = sub.opt(subKey);
                    if (subValue instanceof JSONArray) return (JSONArray) subValue;
                }
            }
        }
        return null;
    }

    private static List<Epginfo> parseJson(String body, Date date) throws Exception {
        List<Epginfo> list = new ArrayList<Epginfo>();
        JSONArray array;
        if (body.startsWith("[")) {
            array = new JSONArray(body);
        } else {
            JSONObject object = new JSONObject(body);
            String channelName = firstString(object, "channel_name", "channelName", "channel");
            if (isUnavailableEpgText(channelName)) return list;
            array = findJsonArray(object);
        }
        if (array == null) return list;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            String title = cleanEpgTitle(firstString(item, "title", "name", "program", "programName", "show"));
            String startText = firstString(item, "start", "starttime", "start_time", "startTime", "time", "begin");
            String endText = firstString(item, "end", "endtime", "end_time", "endTime", "stop", "finish");
            if (TextUtils.isEmpty(title) || isUnavailableEpgText(title)) continue;
            Date start = parseFlexibleTime(startText, date);
            Date stop = parseFlexibleTime(endText, date);
            if (start == null) continue;
            if (stop == null || !stop.after(start)) {
                stop = new Date(start.getTime() + (!TextUtils.isEmpty(endText)
                        ? 24 * 3600 * 1000L : 30 * 60 * 1000L));
            }
            addEpg(list, date, title, start, stop);
        }
        return list;
    }

    private static String firstString(JSONObject item, String... keys) {
        for (String key : keys) {
            if (item.has(key) && !item.isNull(key)) {
                String value = item.optString(key, "");
                if (!TextUtils.isEmpty(value)) return value.trim();
            }
        }
        return "";
    }

    private static Date parseFlexibleTime(String value, Date baseDate) {
        if (TextUtils.isEmpty(value)) return null;
        String v = value.trim();
        if (v.matches("\\d{10,13}")) {
            try {
                long num = Long.parseLong(v);
                if (v.length() <= 10) num *= 1000L;
                return new Date(num);
            } catch (Throwable ignored) {
            }
        }
        String[] patterns = {
                "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy/MM/dd HH:mm:ss",
                "yyyy/MM/dd HH:mm", "yyyyMMddHHmmss", "yyyyMMddHHmm", "HH:mm:ss", "HH:mm"
        };
        for (String pattern : patterns) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
                f.setTimeZone(GMT8);
                f.setLenient(false);
                Date d = f.parse(v);
                if (d != null) {
                    if (pattern.startsWith("HH")) {
                        String day = dateKey(baseDate);
                        SimpleDateFormat full = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
                        full.setTimeZone(GMT8);
                        return full.parse(day + " " + (pattern.equals("HH:mm") ? v + ":00" : v));
                    }
                    return d;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void addEpg(List<Epginfo> list, Date date, String title, Date start, Date stop) {
        try {
            SimpleDateFormat hhmm = new SimpleDateFormat("HH:mm", Locale.US);
            hhmm.setTimeZone(GMT8);
            String startStr = hhmm.format(start);
            String endStr = hhmm.format(stop);
            list.add(new Epginfo(date, title, date, startStr, endStr, list.size()));
        } catch (Throwable ignored) {
        }
    }
}
