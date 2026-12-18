package com.github.tvbox.osc.util;

import android.content.Context;
import android.widget.Toast;

import com.github.tvbox.osc.ui.adapter.SelectDialogAdapter;
import com.github.tvbox.osc.ui.dialog.SelectDialog;
import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;

/**
 * 线路选择对话框的公共实现。
 * 设置页“数据源与线路 - 线路选择”与首页工具栏“线路”按钮共用本类，
 * 保证弹出的选择框、选中项以及切换后的行为完全一致。
 */
public class ApiLineHelper {

    /** 线路切换完成后的回调，参数为新配置地址 */
    public interface OnLineChangedListener {
        void onChanged(String newApi, String oldApi);
    }

    /**
     * 弹出线路选择框。列表为空时仅提示，不弹窗。
     */
    public static void showApiLineDialog(Context context, OnLineChangedListener listener) {
        ArrayList<String> apiLines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
        if (apiLines.isEmpty()) {
            Toast.makeText(context, "线路列表为空", Toast.LENGTH_SHORT).show();
            return;
        }
        String current = Hawk.get(HawkConfig.API_URL, "");
        int idx = 0;
        for (int i = 0; i < apiLines.size(); i++) {
            if (current.equals(HistoryHelper.getApiLineUrl(apiLines.get(i)))) {
                idx = i;
                break;
            }
        }
        final SelectDialog<String> dialog = new SelectDialog<>(context);
        dialog.setTip("线路选择");
        dialog.setAdapter(new SelectDialogAdapter.SelectDialogInterface<String>() {
            @Override
            public void click(String value, int pos) {
                dialog.dismiss();
                String newApi = HistoryHelper.getApiLineUrl(value);
                String oldApi = Hawk.get(HawkConfig.API_URL, "");
                if (newApi.isEmpty()) return;
                Hawk.put(HawkConfig.API_URL, newApi);
                Hawk.put(HawkConfig.LIVE_API_URL, newApi);
                HistoryHelper.setLiveApiHistory(newApi);
                if (listener != null) listener.onChanged(newApi, oldApi);
            }

            @Override
            public String getDisplay(String val) {
                return HistoryHelper.getApiLineName(val);
            }
        }, SelectDialogAdapter.stringDiff, apiLines, idx);
        dialog.show();
    }
}
