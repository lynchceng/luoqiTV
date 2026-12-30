package com.luoqi.mobile.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.bean.VodInfo;
import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 剧集网格适配器（详情页 / 播放页选集共用）。
 * dark=true 时固定使用深色样式（播放页底部选集面板始终为深色）。
 */
public class SeriesAdapter extends RecyclerView.Adapter<SeriesAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private final List<VodInfo.VodSeries> data = new ArrayList<>();
    private final boolean dark;
    private final float textSizeSp;
    private int selectedIndex = -1;
    private OnItemClickListener listener;

    public SeriesAdapter(boolean dark) {
        this(dark, 12f);
    }

    public SeriesAdapter(boolean dark, float textSizeSp) {
        this.dark = dark;
        this.textSizeSp = textSizeSp;
    }

    /** 供自适应网格跨度计算读取选集名称。 */
    public String getName(int position) {
        if (position < 0 || position >= data.size()) return "";
        VodInfo.VodSeries item = data.get(position);
        return item == null || item.name == null ? "" : item.name;
    }

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setData(List<VodInfo.VodSeries> list, int selectedIndex) {
        data.clear();
        if (list != null) data.addAll(list);
        this.selectedIndex = selectedIndex;
        notifyDataSetChanged();
    }

    public void setSelectedIndex(int index) {
        if (selectedIndex == index) return;
        selectedIndex = index;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_series, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        VodInfo.VodSeries series = data.get(position);
        boolean selected = position == selectedIndex;
        holder.tv.setTextSize(textSizeSp);
        holder.tv.setText(series.name == null ? "" : series.name);
        if (dark) {
            holder.tv.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_episode_dark_selected
                    : R.drawable.mobile_bg_episode_dark);
            holder.tv.setTextColor(selected ? 0xFF4C8DFF : 0xFFE8E8EC);
        } else {
            holder.tv.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_episode_selected
                    : R.drawable.mobile_bg_episode);
            holder.tv.setTextColor(ContextCompat.getColor(holder.tv.getContext(),
                    selected ? R.color.mobile_primary : R.color.mobile_detail_text_primary));
        }
        holder.tv.getPaint().setFakeBoldText(selected);
        holder.tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onItemClick(position);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView tv;

        VH(@NonNull View itemView) {
            super(itemView);
            tv = (TextView) itemView;
        }
    }
}
