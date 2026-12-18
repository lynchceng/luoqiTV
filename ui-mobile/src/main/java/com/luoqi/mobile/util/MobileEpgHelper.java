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

import java.io.StringReader;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 手机端 EPG 获取与解析：支持 XMLTV 与常见的 JSON 节目单接口（{name}/{date} 模板）。
 */
public final class MobileEpgHelper {
    public interface Callback {
        void onResult(List<Epginfo> list);
    }

    public static final String DEFAULT_EPG = "http://epg.51zmt.top:8000/api/diyp/?ch={name}&date={date}";

    private static final TimeZone GMT8 = TimeZone.getTimeZone("GMT+8:00");

    private MobileEpgHelper() {
    }

    public static String getConfiguredAddress() {
        String user = Hawk.get(HawkConfig.EPG_URL, "");
        if (user != null && user.trim().length() >= 5) return user.trim();
        return DEFAULT_EPG;
    }

    public static String dateKey(Date date) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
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
        String address = getConfiguredAddress();
        String queryName = buildQueryName(name);
        String url = buildUrl(address, queryName, day);
        try {
            OkHttpClient client = OkGoHelper.getDefaultClient();
            if (client == null) client = new OkHttpClient();
            Request request = new Request.Builder()
                    .url(url)
                    .header("User-Agent", UA.randomOne())
                    .build();
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, java.io.IOException e) {
                    post(new ArrayList<Epginfo>(), callback);
                }

                @Override
                public void onResponse(Call call, Response response) {
                    List<Epginfo> result = new ArrayList<>();
                    try {
                        if (response.body() != null) {
                            String body = response.body().string();
                            if (!TextUtils.isEmpty(body)) {
                                result = parse(body, name, day);
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (response.body() != null) response.body().close();
                    }
                    post(result, callback);
                }
            });
        } catch (Throwable th) {
            callback.onResult(new ArrayList<Epginfo>());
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

    private static String buildQueryName(String channelName) {
        String first = channelName;
        int space = first.indexOf(' ');
        if (space > 0) first = first.substring(0, space);
        try {
            EpgUtil.init();
            String[] info = EpgUtil.getEpgInfo(first);
            if (info != null && info.length > 1 && !TextUtils.isEmpty(info[1])) {
                return info[1];
            }
        } catch (Throwable ignored) {
        }
        return normalizeName(first);
    }

    private static String buildUrl(String address, String queryName, Date date) {
        String encodedName;
        try {
            encodedName = URLEncoder.encode(queryName, "UTF-8");
        } catch (Throwable th) {
            encodedName = queryName;
        }
        String day = dateKey(date);
        if (address.contains("{name}") || address.contains("{date}")) {
            return address.replace("{name}", encodedName).replace("{date}", day);
        }
        String sep = address.contains("?") ? "&" : "?";
        return address + sep + "ch=" + encodedName + "&date=" + day;
    }

    public static List<Epginfo> parse(String body, String channelName, Date date) {
        List<Epginfo> list = new ArrayList<>();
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
        return name.replace(" ", "").replace("　", "").replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
    }

    // ---------------- XMLTV ----------------

    private static List<Epginfo> parseXml(String xml, String channelName, Date date) throws Exception {
        String target = normalizeName(channelName);
        Set<String> ids = new HashSet<>();
        List<String[]> programmes = new ArrayList<>();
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
                    if (currentId != null && target.equals(normalizeName(currentId))) {
                        ids.add(currentId);
                    }
                } else if ("display-name".equalsIgnoreCase(tag) && inChannel) {
                    String text = parser.nextText();
                    if (currentId != null && target.equals(normalizeName(text))) {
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
                            || (currentId != null && target.equals(normalizeName(currentId)));
                    if (matched && !TextUtils.isEmpty(currentTitle)) {
                        programmes.add(new String[]{currentTitle, currentStart, currentStop});
                    }
                }
            }
            event = parser.next();
        }
        List<Epginfo> list = new ArrayList<>();
        for (String[] p : programmes) {
            Date start = parseXmlTime(p[1]);
            Date stop = parseXmlTime(p[2]);
            if (start == null) continue;
            if (stop == null || !stop.after(start)) stop = new Date(start.getTime() + 30 * 60 * 1000L);
            addEpg(list, date, p[0], start, stop);
        }
        return list;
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
            if (digits.length() >= 12) {
                SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
                f.setTimeZone(GMT8);
                return f.parse(digits.substring(0, 14));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ---------------- JSON ----------------

    private static List<Epginfo> parseJson(String body, Date date) throws Exception {
        List<Epginfo> list = new ArrayList<>();
        JSONArray array = null;
        if (body.startsWith("[")) {
            array = new JSONArray(body);
        } else {
            JSONObject object = new JSONObject(body);
            String[] keys = {"data", "epg", "list", "programs", "programme", "result", "items"};
            for (String key : keys) {
                if (object.has(key)) {
                    Object value = object.opt(key);
                    if (value instanceof JSONArray) {
                        array = (JSONArray) value;
                        break;
                    } else if (value instanceof JSONObject) {
                        JSONObject sub = (JSONObject) value;
                        for (String subKey : keys) {
                            if (sub.opt(subKey) instanceof JSONArray) {
                                array = sub.optJSONArray(subKey);
                                break;
                            }
                        }
                        if (array != null) break;
                    }
                }
            }
        }
        if (array == null) return list;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            String title = firstString(item, "title", "name", "program", "programName", "show");
            String startText = firstString(item, "start", "starttime", "start_time", "startTime", "time", "begin");
            String endText = firstString(item, "end", "endtime", "end_time", "endTime", "stop", "finish");
            if (TextUtils.isEmpty(title)) continue;
            Date start = parseFlexibleTime(startText);
            Date stop = parseFlexibleTime(endText);
            if (start == null) continue;
            if (stop == null || !stop.after(start)) stop = new Date(start.getTime() + 30 * 60 * 1000L);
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

    private static Date parseFlexibleTime(String value) {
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
                        // 仅时间：以当天（GMT+8）为基准
                        SimpleDateFormat dayFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                        dayFmt.setTimeZone(GMT8);
                        String day = dayFmt.format(new Date());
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
