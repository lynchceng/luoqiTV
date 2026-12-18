package com.github.tvbox.osc.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.luoqi.core.RouterIntent;

/**
 * 远程搜索广播（局域网遥控页面发送）。
 * 统一交给 RouterActivity 路由：TV 端打开 TV 搜索页，手机端打开手机搜索页。
 */
public class SearchReceiver extends BroadcastReceiver {
    public static String action = "android.content.movie.search.Action";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (action.equals(intent.getAction()) && intent.getExtras() != null) {
            String title = intent.getExtras().getString("title");
            RouterIntent.openSearch(context, title == null ? "" : title);
        }
    }
}
