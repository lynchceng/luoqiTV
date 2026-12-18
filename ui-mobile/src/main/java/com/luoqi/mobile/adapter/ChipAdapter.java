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
 * 通用文字标签适配器：分类 Tab、播放线路、直播分组等。
 */
public class ChipAdapter extends RecyclerView.Adapter<ChipAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private final List<String> data = new ArrayList<>();
    private final boolean dark;
    private int selectedIndex = -1;
    private OnItemClickListener listener;

    public ChipAdapter(boolean dark) {
        this.dark = dark;
    }

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setData(List<String> list) {
        data.clear();
        if (list != null) data.addAll(list);
        selectedIndex = -1;
        notifyDataSetChanged();
    }

    public List<String> getData() {
        return data;
    }

    public void setSelectedIndex(int index) {
        if (selectedIndex == index) return;
        selectedIndex = index;
        notifyDataSetChanged();
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_chip, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        final String item = data.get(position);
        boolean selected = position == selectedIndex;
        holder.tv.setText(item == null ? "" : item);
        holder.tv.setBackgroundResource(selected
                ? R.drawable.mobile_bg_chip_selected
                : (dark ? R.drawable.mobile_bg_chip_dark : R.drawable.mobile_bg_chip));
        int colorRes = selected ? R.color.mobile_white : (dark ? R.color.mobile_panel_text : R.color.mobile_text_primary);
        holder.tv.setTextColor(ContextCompat.getColor(holder.tv.getContext(), colorRes));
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
