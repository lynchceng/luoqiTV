package com.luoqi.mobile.util;

import android.content.Context;
import android.text.TextUtils;

import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;

import java.util.ArrayList;

/**
 * 手机端直播地址历史：复用 core 的 LIVE_API_HISTORY 存储，
 * 对齐点播「接口历史 / 线路」的选择、切换与删除交互。
 */
public final class MobileLiveApiHistory {
    private MobileLiveApiHistory() {
    }

    /** 当前生效的直播接口地址，与 ApiConfig.loadLiveConfig 的优先级一致。 */
    public static String currentUrl() {
        String url = Hawk.get(HawkConfig.LIVE_API_URL, "");
        if (TextUtils.isEmpty(url)) url = Hawk.get(HawkConfig.API_URL, "");
        return url == null ? "" : url.trim();
    }

    public static ArrayList<String> getHistory() {
        ArrayList<String> history = Hawk.get(HawkConfig.LIVE_API_HISTORY, new ArrayList<String>());
        return history == null ? new ArrayList<String>() : history;
    }

    /** 应用一条直播地址：保存、置顶历史、广播即时重载事件。 */
    public static void apply(Context ctx, String url, Runnable onChanged) {
        String target = url == null ? "" : url.trim();
        Hawk.put(HawkConfig.LIVE_API_URL, target);
        if (!TextUtils.isEmpty(target)) HistoryHelper.setLiveApiHistory(target);
        EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_LIVE_API_URL_CHANGE, target));
        if (ctx != null) {
            MobileUi.toast(ctx, TextUtils.isEmpty(target) ? "已清空直播地址" : "直播地址已切换，正在重新加载");
        }
        if (onChanged != null) onChanged.run();
    }

    /** 删除一条历史；若删除的是当前生效地址，自动切到下一条（或清空）。返回 true 表示需关闭弹窗。 */
    public static boolean delete(Context ctx, String url, Runnable onChanged) {
        String target = url == null ? "" : url.trim();
        ArrayList<String> history = getHistory();
        history.remove(target);
        Hawk.put(HawkConfig.LIVE_API_HISTORY, history);

        if (!target.equals(currentUrl())) {
            if (ctx != null) MobileUi.toast(ctx, "已删除该直播地址");
            if (onChanged != null) onChanged.run();
            return false;
        }
        if (history.isEmpty()) {
            apply(ctx, "", onChanged);
            if (ctx != null) MobileUi.toast(ctx, "已删除全部直播地址");
            return true;
        }
        apply(ctx, history.get(0), onChanged);
        if (ctx != null) MobileUi.toast(ctx, "已切换至第一条直播地址");
        return true;
    }

    /** 弹出直播地址历史列表：点击切换，右侧删除。 */
    public static void show(final Context ctx, final Runnable onChanged) {
        if (ctx == null) return;
        final ArrayList<String> history = getHistory();
        if (history.isEmpty()) {
            MobileUi.toast(ctx, "暂无直播地址历史");
            return;
        }
        String current = currentUrl();
        int checked = 0;
        for (int i = 0; i < history.size(); i++) {
            if (current.equals(history.get(i))) {
                checked = i;
                break;
            }
        }
        MobileUi.singleChoiceWithDelete(ctx, "直播地址历史", history, checked,
                new MobileUi.OnSelectDelete() {
                    @Override
                    public void onSelect(int which) {
                        if (which < 0 || which >= history.size()) return;
                        apply(ctx, history.get(which), onChanged);
                    }

                    @Override
                    public boolean onDelete(int which) {
                        if (which < 0 || which >= history.size()) return false;
                        return delete(ctx, history.get(which), onChanged);
                    }
                });
    }
}
