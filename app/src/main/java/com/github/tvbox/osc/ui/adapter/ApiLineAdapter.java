package com.github.tvbox.osc.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.graphics.Color;
import android.graphics.Typeface;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.util.HistoryHelper;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;

/**
 * 双栏配置选择框 - 右栏线路(只读可选)。
 * 线路来自某个地址对应的仓库解析结果, 不提供删除。
 */
public class ApiLineAdapter extends RecyclerView.Adapter<ApiLineAdapter.ViewHolder> {

    public interface Callback {
        void onClickLine(String lineUrl);
    }

    private final ArrayList<String> data = new ArrayList<>();
    private final ArrayList<String> urls = new ArrayList<>();
    private String currentUrl = "";
    private Callback callback;

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public void setData(ArrayList<String> lines, String currentUrl) {
        data.clear();
        urls.clear();
        if (lines != null) {
            for (String line : lines) {
                data.add(HistoryHelper.getApiLineName(line));
                urls.add(HistoryHelper.getApiLineUrl(line));
            }
        }
        this.currentUrl = currentUrl == null ? "" : currentUrl;
        notifyDataSetChanged();
    }

    class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvLine;
        View selectedMarker;

        ViewHolder(@NonNull @NotNull View itemView) {
            super(itemView);
            tvLine = itemView.findViewById(R.id.tvLine);
            selectedMarker = itemView.findViewById(R.id.selectedMarker);
        }
    }

    @NonNull
    @NotNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull @NotNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_api_selector_line, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull @NotNull ViewHolder holder, final int position) {
        String name = data.get(position);
        String url = urls.get(position);
        holder.tvLine.setText(name);
        boolean isCurrent = url.equals(currentUrl);
        // 生效项 = 左侧青竖条; 焦点态由背景 selector 提供蓝底+青描边, 二者语义分离
        holder.selectedMarker.setVisibility(isCurrent ? View.VISIBLE : View.INVISIBLE);
        // 焦点背景是蓝色(#CC1890FF), 文字用青色(#02F8E1)才看得清
        holder.tvLine.setTextColor(isCurrent ? 0xff02f8e1 : Color.WHITE);
        holder.tvLine.setTypeface(Typeface.defaultFromStyle(isCurrent ? Typeface.BOLD : Typeface.NORMAL));
        holder.tvLine.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (callback != null) callback.onClickLine(url);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }
}
