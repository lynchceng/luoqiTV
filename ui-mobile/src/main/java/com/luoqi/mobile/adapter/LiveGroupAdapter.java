package com.luoqi.mobile.adapter;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 直播分组适配器（左侧列表）。
 */
public class LiveGroupAdapter extends RecyclerView.Adapter<LiveGroupAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private final List<LiveChannelGroup> data = new ArrayList<>();
    private int selectedIndex = -1;
    private OnItemClickListener listener;

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setData(List<LiveChannelGroup> list, int selectedIndex) {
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
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_live_group, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        LiveChannelGroup group = data.get(position);
        boolean selected = position == selectedIndex;
        holder.tv.setText(group.getGroupName() == null ? "" : group.getGroupName());
        holder.tv.setBackgroundColor(selected ? Color.WHITE : Color.TRANSPARENT);
        holder.tv.setTextColor(ContextCompat.getColor(holder.tv.getContext(),
                selected ? R.color.mobile_primary : R.color.mobile_text_secondary));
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
