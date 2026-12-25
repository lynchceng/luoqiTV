package com.luoqi.mobile.adapter;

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
 * 直播分组适配器（左侧列表）：选中项深灰圆角底 + 琥珀色文字。
 */
public class LiveGroupAdapter extends RecyclerView.Adapter<LiveGroupAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private final List<LiveChannelGroup> data = new ArrayList<>();
    private int selectedIndex = -1;
    private OnItemClickListener listener;
    private boolean dark;

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    /** dark=true 用于深色半透明抽屉（文字改浅色、选中底改半透明金）。 */
    public void setDark(boolean dark) {
        if (this.dark == dark) return;
        this.dark = dark;
        notifyDataSetChanged();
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
        if (dark) {
            // 深色半透明抽屉：分组右对齐纯文字 + 选中金色高亮，对齐电视端样式
            holder.tv.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
            holder.tv.setBackgroundResource(selected ? R.drawable.mobile_bg_live_selected_dark : 0);
            holder.tv.setTextColor(selected ? 0xFF4C8DFF : 0xFFA6A6AE);
        } else {
            holder.tv.setGravity(android.view.Gravity.CENTER);
            holder.tv.setBackgroundResource(selected ? R.drawable.mobile_bg_live_selected : 0);
            holder.tv.setTextColor(ContextCompat.getColor(holder.tv.getContext(),
                    selected ? R.color.mobile_primary : R.color.mobile_text_secondary));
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
