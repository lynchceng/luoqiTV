package com.github.tvbox.osc.receiver;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import com.github.tvbox.osc.api.ApiConfig;
import com.luoqi.core.RouterIntent;

public class PushReceiver extends BroadcastReceiver {
    public static String action = "android.content.movie.push.Action";

    public static void send(Context context, String url) {
        if (context == null || TextUtils.isEmpty(url)) return;
        Intent intent = new Intent();
        intent.setAction(action);
        intent.setPackage(context.getPackageName());
        intent.setComponent(new ComponentName(context, PushReceiver.class));
        intent.putExtra("url", url);
        context.sendBroadcast(intent);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!action.equals(intent.getAction()) || intent.getExtras() == null) return;
        String url = intent.getExtras().getString("url");
        if (TextUtils.isEmpty(url) || ApiConfig.get().getSource("push_agent") == null) return;
        // 统一走壳工程路由，由 RouterActivity 按设备形态打开 TV 或手机详情页
        RouterIntent.openDetail(context, "push_agent", url, "", "");
    }
}
