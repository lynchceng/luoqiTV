package com.github.tvbox.osc.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.graphics.Color;
import android.graphics.Typeface;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.orhanobut.hawk.Hawk;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;

/**
 * 单栏线路选择列表。
 * 每条历史是一个"单线"(名称\tURL), 显示线路名(无名称则显示 URL);
 * 当前生效项高亮, 且所有项(含当前项)均可删除。
 */
public class ApiAddressAdapter extends RecyclerView.Adapter<ApiAddressAdapter.ViewHolder> {

    public interface Callback {
        /** 点击某条线路, 立即切换生效 */
        void onClickLine(String lineEntry);
        /** 删除某条线路 */
        void onDelete(String lineEntry);
    }

    private final ArrayList<String> data = new ArrayList<>();
    private String currentAddress = "";
    private int selected = 0;
    private Callback callback;

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public void setData(ArrayList<String> list, String currentAddress, int selected) {
        data.clear();
        if (list != null) data.addAll(list);
        this.currentAddress = currentAddress == null ? "" : currentAddress;
        this.selected = selected;
        notifyDataSetChanged();
    }

    public ArrayList<String> getData() {
        return data;
    }

    public int getSelected() {
        return selected;
    }

    public void setSelected(int selected) {
        this.selected = selected;
    }

    class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvAddress;
        ImageView tvDel;
        View selectedMarker;

        ViewHolder(@NonNull @NotNull View itemView) {
            super(itemView);
            tvAddress = itemView.findViewById(R.id.tvAddress);
            tvDel = itemView.findViewById(R.id.tvDel);
            selectedMarker = itemView.findViewById(R.id.selectedMarker);
        }
    }

    @NonNull
    @NotNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull @NotNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_api_selector_address, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull @NotNull ViewHolder holder, final int position) {
        final String entry = data.get(position);
        String url = HistoryHelper.getApiLineUrl(entry);
        // 显示线路名; 无名称(纯 URL)时显示 URL 本身
        String name = HistoryHelper.getApiLineName(entry);
        holder.tvAddress.setText(name);
        boolean isCurrent = url.equals(Hawk.get(HawkConfig.API_URL, ""));
        boolean isSelected = position == selected;
        // 生效项 = 左侧青竖条; 焦点项 = 蓝底+青描边(selector)+青字, 二者语义分离
        holder.selectedMarker.setVisibility(isCurrent ? View.VISIBLE : View.INVISIBLE);
        // 生效项用青色文字突出; 焦点项同样用青色以适配蓝色焦点背景
        holder.tvAddress.setTextColor((isCurrent || isSelected) ? 0xff02f8e1 : Color.WHITE);
        holder.tvAddress.setTypeface(Typeface.defaultFromStyle((isCurrent || isSelected) ? Typeface.BOLD : Typeface.NORMAL));

        holder.tvAddress.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selected = position;
                notifyItemRangeChanged(0, data.size());
                if (callback != null) callback.onClickLine(entry);
            }
        });
        holder.tvAddress.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus && position != selected) {
                    selected = position;
                    notifyItemRangeChanged(0, data.size());
                }
            }
        });

        // 所有线路均可删除(含当前生效项), 删除当前项后由 Dialog 切换到下一条
        holder.tvDel.setVisibility(View.VISIBLE);
        holder.tvDel.setFocusable(true);
        holder.tvDel.setClickable(true);
        holder.tvDel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (callback != null) callback.onDelete(entry);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }
}
