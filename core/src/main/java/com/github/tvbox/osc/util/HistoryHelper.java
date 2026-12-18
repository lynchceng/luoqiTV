package com.github.tvbox.osc.util;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.orhanobut.hawk.Hawk;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public class HistoryHelper {
    private static final Integer[] hisNumArray = {30,50,100};
    private static final String API_LINE_SPLIT = "\t";

    public static String getHistoryNumName(int index){
        Integer value = getHisNum(index);
        return value + "条";
    }

    public static int getHisNum(int index){
        Integer value = null;
        if(index>=0 && index < hisNumArray.length){
            value = hisNumArray[index];
        }else{
            value = hisNumArray[0];
        }
        return value;
    }

    public static void setSearchHistory(String title){
        // 读取历史记录
        ArrayList<String> history = Hawk.get(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
        history.remove(title);
        history.add(0, title);
        // 保证最多只保留 30 条，超过的就删除最后一条
        if (history.size() > 30) {
            history.remove(history.size() - 1);
        }
        Hawk.put(HawkConfig.SEARCH_HISTORY, history);
    }

    public static void clearSearchHistory(){
        Hawk.put(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
    }

    public static void setLiveApiHistory(String value){
        ArrayList<String> history = Hawk.get(HawkConfig.LIVE_API_HISTORY, new ArrayList<String>());
        if (!history.contains(value)) {
            history.add(0, value);
        }
        if (history.size() > 30) {
            history.remove(30);
        }
        Hawk.put(HawkConfig.LIVE_API_HISTORY, history);
    }

    public static void setApiHistory(String value){
        ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
        if (!history.contains(value)) {
            history.add(0, value);
        }
        if (history.size() > 30) {
            history.remove(30);
        }
        Hawk.put(HawkConfig.API_HISTORY, history);
    }

    /**
     * B 方案: 历史里存的是一条条"单线", 格式为 "名称\tURL"(无名称时为纯 URL)。
     * 按 URL 去重并置顶, 这样同一条线路无论来自手动添加还是仓展开都只有一份。
     */
    public static void setApiLineHistory(String lineEntry) {
        if (lineEntry == null || lineEntry.trim().isEmpty()) return;
        String url = getApiLineUrl(lineEntry);
        if (url.isEmpty()) return;
        ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
        for (int i = history.size() - 1; i >= 0; i--) {
            if (url.equals(getApiLineUrl(history.get(i)))) {
                history.remove(i);
            }
        }
        history.add(0, lineEntry.trim());
        if (history.size() > 30) {
            history.remove(history.size() - 1);
        }
        Hawk.put(HawkConfig.API_HISTORY, history);
    }

    /** 按 URL 从历史中删除任意一条(包括当前生效项), 返回是否删除成功 */
    public static boolean removeApiHistoryByUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
        boolean removed = false;
        for (int i = history.size() - 1; i >= 0; i--) {
            if (url.equals(getApiLineUrl(history.get(i)))) {
                history.remove(i);
                removed = true;
            }
        }
        if (removed) Hawk.put(HawkConfig.API_HISTORY, history);
        return removed;
    }

    /** 历史中是否已有该 URL 对应的单线 */
    public static boolean hasApiLineInHistory(String url) {
        if (url == null || url.isEmpty()) return false;
        ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
        for (String entry : history) {
            if (url.equals(getApiLineUrl(entry))) return true;
        }
        return false;
    }

    public static String buildApiLine(String name, String url) {
        String lineName = name == null ? "" : name.trim();
        String lineUrl = url == null ? "" : url.trim();
        if (lineName.isEmpty()) {
            lineName = lineUrl;
        }
        return lineName + API_LINE_SPLIT + lineUrl;
    }

    public static String getApiLineName(String value) {
        if (value == null) return "";
        int splitIndex = value.indexOf(API_LINE_SPLIT);
        String name = splitIndex >= 0 ? value.substring(0, splitIndex) : value;
        return name.trim();
    }

    public static String getApiLineUrl(String value) {
        if (value == null) return "";
        int splitIndex = value.indexOf(API_LINE_SPLIT);
        String url = splitIndex >= 0 ? value.substring(splitIndex + API_LINE_SPLIT.length()) : value;
        return url.trim();
    }

    public static boolean isApiLineUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String trimUrl = url.trim();
        ArrayList<String> apiLines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
        for (String apiLine : apiLines) {
            if (trimUrl.equals(getApiLineUrl(apiLine))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isApiLineSource(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String source = Hawk.get(HawkConfig.API_LINE_SOURCE, "");
        return url.trim().equals(source);
    }

    public static boolean isApiLineHistory(String url) {
        return isApiLineSource(url) || isApiLineUrl(url);
    }

    public static void clearApiLineList() {
        Hawk.put(HawkConfig.API_LINE_LIST, new ArrayList<String>());
        Hawk.put(HawkConfig.API_LINE_SOURCE, "");
    }

    /**
     * 以 JSON 字符串持久化 仓地址 -> 线路列表 的映射, 避免 Hawk 直接存 Map 的泛型擦除问题。
     */
    public static HashMap<String, ArrayList<String>> getApiLineMap() {
        String json = Hawk.get(HawkConfig.API_LINE_MAP, "");
        HashMap<String, ArrayList<String>> map = new HashMap<>();
        if (json == null || json.isEmpty()) return map;
        try {
            Type type = new TypeToken<HashMap<String, ArrayList<String>>>() {}.getType();
            HashMap<String, ArrayList<String>> parsed = new Gson().fromJson(json, type);
            if (parsed != null) map.putAll(parsed);
        } catch (Throwable ignored) {
        }
        return map;
    }

    /** 记录某个仓地址对应的线路列表 */
    public static void putApiLineMap(String sourceUrl, ArrayList<String> lines) {
        if (sourceUrl == null || sourceUrl.isEmpty() || lines == null) return;
        HashMap<String, ArrayList<String>> map = getApiLineMap();
        map.put(sourceUrl, new ArrayList<>(lines));
        try {
            Hawk.put(HawkConfig.API_LINE_MAP, new Gson().toJson(map));
        } catch (Throwable ignored) {
        }
    }

    /** 查询某地址对应的线路列表; 空列表表示该地址不是仓或尚未加载过 */
    public static ArrayList<String> getApiLinesOf(String sourceUrl) {
        ArrayList<String> lines = getApiLineMap().get(sourceUrl);
        return lines == null ? new ArrayList<String>() : lines;
    }

    /** 该地址是否是一个已记录线路的仓地址 */
    public static boolean hasApiLines(String sourceUrl) {
        return !getApiLinesOf(sourceUrl).isEmpty();
    }

    /** 用户配置层面的"当前地址": 若生效的是仓内线路, 映射回其仓地址; 否则就是 API_URL 本身 */
    public static String getCurrentConfigAddress() {
        String current = Hawk.get(HawkConfig.API_URL, "");
        if (isApiLineUrl(current)) {
            return Hawk.get(HawkConfig.API_LINE_SOURCE, current);
        }
        return current;
    }
}
