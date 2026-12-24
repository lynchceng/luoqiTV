package com.luoqi.mobile.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 搜索页左侧搜索源筛选列表（第一项固定为「全部显示」）。
 * 选中项高亮边框。
 */
public class SourceFilterAdapter extends RecyclerView.Adapter<SourceFilterAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private final List<String> data = new ArrayList<>();
    private int selectedIndex = 0;
    private OnItemClickListener listener;

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setData(List<String> list, int selectedIndex) {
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
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_source_filter, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        String item = data.get(position);
        boolean selected = position == selectedIndex;
        holder.tv.setText(item == null ? "" : item);
        holder.itemView.setBackgroundResource(selected
                ? R.drawable.mobile_bg_source_selected : R.drawable.mobile_bg_source_item);
        holder.tv.setTextColor(ContextCompat.getColor(holder.tv.getContext(),
                selected ? R.color.mobile_primary : R.color.mobile_text_secondary));
        holder.tv.getPaint().setFakeBoldText(selected);

        holder.itemView.setOnClickListener(new View.OnClickListener() {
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
            tv = itemView.findViewById(R.id.tv_source_name);
        }
    }
}
