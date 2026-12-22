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
 * 通用标签适配器：
 * STYLE_TEXT 纯文字 Tab（首页分类，选中白色加粗、未选中灰色，无背景）；
 * STYLE_CHIP 胶囊按钮（选中蓝色、未选中深灰）；
 * STYLE_DETAIL_CHIP 详情页/播放页线路标签（选中金色文字、未选中浅底）。
 */
public class ChipAdapter extends RecyclerView.Adapter<ChipAdapter.VH> {
    public static final int STYLE_TEXT = 0;
    public static final int STYLE_CHIP = 1;
    public static final int STYLE_DETAIL_CHIP = 2;
    /** 播放页线路标签：固定深色（播放页底部面板始终为深色）。 */
    public static final int STYLE_PLAYER_CHIP = 3;

    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private final List<String> data = new ArrayList<>();
    private final int style;
    private int selectedIndex = -1;
    private OnItemClickListener listener;

    public ChipAdapter(int style) {
        this.style = style;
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
        float density = holder.tv.getResources().getDisplayMetrics().density;
        if (style == STYLE_TEXT) {
            holder.tv.setBackgroundResource(0);
            int pad = (int) (2 * density);
            holder.tv.setPadding(pad, 0, pad, 0);
            holder.tv.setTextSize(selected ? 16 : 15);
            holder.tv.setTextColor(ContextCompat.getColor(holder.tv.getContext(),
                    selected ? R.color.mobile_text_primary : R.color.mobile_text_secondary));
        } else if (style == STYLE_DETAIL_CHIP) {
            holder.tv.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_detail_chip_selected
                    : R.drawable.mobile_bg_detail_chip);
            int pad = (int) (14 * density);
            holder.tv.setPadding(pad, 0, pad, 0);
            holder.tv.setTextSize(13);
            holder.tv.setTextColor(ContextCompat.getColor(holder.tv.getContext(),
                    selected ? R.color.mobile_detail_gold : R.color.mobile_detail_text_primary));
        } else if (style == STYLE_PLAYER_CHIP) {
            holder.tv.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_episode_dark_selected
                    : R.drawable.mobile_bg_episode_dark);
            int pad = (int) (14 * density);
            holder.tv.setPadding(pad, 0, pad, 0);
            holder.tv.setTextSize(13);
            holder.tv.setTextColor(selected ? 0xFFF5C451 : 0xFFE8E8EC);
        } else {
            holder.tv.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_chip_selected
                    : R.drawable.mobile_bg_chip_dark);
            int pad = (int) (14 * density);
            holder.tv.setPadding(pad, 0, pad, 0);
            holder.tv.setTextSize(13);
            holder.tv.setTextColor(ContextCompat.getColor(holder.tv.getContext(),
                    selected ? R.color.mobile_white : R.color.mobile_panel_text));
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
