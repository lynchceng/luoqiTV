package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.ui.adapter.ApiAddressAdapter;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.orhanobut.hawk.Hawk;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;

/**
 * 单栏线路选择框(B 方案)。
 * 历史中每一条都是一个独立"单线"(名称\tURL): 单线地址, 或仓地址展开后的线路。
 * 不再区分"仓 / 线路"父子关系: 点击任意一条即切换生效, 任意一条都可删除。
 */
public class ApiSelectorDialog extends BaseDialog {

    public interface OnConfigChangedListener {
        void onChanged(String newApi, String oldApi);
    }

    private ApiAddressAdapter addressAdapter;
    private OnConfigChangedListener listener;

    public ApiSelectorDialog(@NonNull @NotNull Context context) {
        super(context, R.style.CustomDialogStyleDim);
        setContentView(R.layout.dialog_api_selector);
    }

    public void setListener(OnConfigChangedListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addressAdapter = new ApiAddressAdapter();
        addressAdapter.setCallback(new ApiAddressAdapter.Callback() {
            @Override
            public void onClickLine(String lineEntry) {
                String url = HistoryHelper.getApiLineUrl(lineEntry);
                if (url.isEmpty()) return;
                // 点击单线即生效: 退出可能存在的"线路模式", 避免状态误判
                HistoryHelper.clearApiLineList();
                // 传入完整条目(名称\tURL), 切换后历史里仍显示线路名而不是裸 URL
                applyConfig(url, lineEntry);
            }

            @Override
            public void onDelete(String lineEntry) {
                deleteLine(lineEntry);
            }
        });

        com.owen.tvrecyclerview.widget.TvRecyclerView listAddress = findViewById(R.id.listAddress);
        listAddress.setAdapter(addressAdapter);

        reload();
    }

    /** 读取单线历史并刷新列表; 当前生效项定位为焦点 */
    private void reload() {
        ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
        String current = Hawk.get(HawkConfig.API_URL, "");
        int idx = 0;
        for (int i = 0; i < history.size(); i++) {
            if (current.equals(HistoryHelper.getApiLineUrl(history.get(i)))) {
                idx = i;
                break;
            }
        }
        addressAdapter.setData(history, current, idx);
        com.owen.tvrecyclerview.widget.TvRecyclerView listAddress = findViewById(R.id.listAddress);
        listAddress.setSelectedPosition(idx);
    }

    /**
     * 应用配置: 写入 API_URL / LIVE_API_URL, 通知外部刷新。
     * @param newApi 生效的 URL
     * @param lineEntry 完整历史条目(名称\tURL); 手动输入时与 newApi 相同。
     *                  写历史时用它而非裸 URL, 避免切换后名称丢失。
     */
    private void applyConfig(String newApi, String lineEntry) {
        if (newApi == null || newApi.isEmpty()) return;
        String oldApi = Hawk.get(HawkConfig.API_URL, "");
        if (!oldApi.equals(newApi)) {
            Hawk.put(HawkConfig.API_URL, newApi);
            Hawk.put(HawkConfig.LIVE_API_URL, newApi);
            HistoryHelper.setLiveApiHistory(newApi);
            // 确保被启用的线路也作为一条单线存在于历史中(保留名称)
            HistoryHelper.setApiLineHistory(lineEntry == null || lineEntry.isEmpty() ? newApi : lineEntry);
        }
        dismiss();
        if (listener != null) listener.onChanged(newApi, oldApi);
    }

    /** 删除任意一条线路: 若删的是当前生效项, 自动切换到剩余的第一条; 删空则清掉全部生效配置 */
    private void deleteLine(String lineEntry) {
        String url = HistoryHelper.getApiLineUrl(lineEntry);
        String current = Hawk.get(HawkConfig.API_URL, "");
        boolean isCurrent = url.equals(current);
        HistoryHelper.removeApiHistoryByUrl(url);

        ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
        if (history.isEmpty()) {
            // 历史已删空: 清掉生效地址与内存残留, 避免播放器仍加载最后一次的线路
            Hawk.put(HawkConfig.API_URL, "");
            Hawk.put(HawkConfig.LIVE_API_URL, "");
            HistoryHelper.clearApiLineList();
            ApiConfig.get().clearConfigForEmptyHistory();
            reload();
            Toast.makeText(getContext(), "已删除全部线路，请在配置地址中添加", Toast.LENGTH_SHORT).show();
            if (listener != null) listener.onChanged("", current);
            return;
        }

        if (isCurrent) {
            String nextEntry = history.get(0);
            String nextUrl = HistoryHelper.getApiLineUrl(nextEntry);
            HistoryHelper.clearApiLineList();
            Hawk.put(HawkConfig.API_URL, nextUrl);
            Hawk.put(HawkConfig.LIVE_API_URL, nextUrl);
            HistoryHelper.setLiveApiHistory(nextUrl);
            reload();
            if (listener != null) listener.onChanged(nextUrl, current);
        } else {
            reload();
        }
    }
}
