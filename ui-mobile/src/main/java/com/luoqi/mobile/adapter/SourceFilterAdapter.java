package com.luoqi.mobile.adapter;

import android.graphics.drawable.GradientDrawable;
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
 * 每个源前带彩色圆形首字图标，选中项高亮边框。
 */
public class SourceFilterAdapter extends RecyclerView.Adapter<SourceFilterAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private static final int[] ICON_COLORS = {
            0xFFE57373, 0xFFF06292, 0xFFBA68C8, 0xFF9575CD, 0xFF7986CB,
            0xFF64B5F6, 0xFF4DB6AC, 0xFF81C784, 0xFFFFB74D, 0xFFA1887F
    };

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

        String name = item == null ? "" : item.trim();
        String first = name.isEmpty() ? "?" : name.substring(0, 1);
        holder.icon.setText(first);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(colorFor(name));
        holder.icon.setBackgroundDrawable(bg);

        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onItemClick(position);
            }
        });
    }

    private int colorFor(String name) {
        if ("全部显示".equals(name)) return 0xFF4C8DFF;
        int hash = name == null ? 0 : Math.abs(name.hashCode());
        return ICON_COLORS[hash % ICON_COLORS.length];
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView icon;
        TextView tv;

        VH(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.iv_source_icon);
            tv = itemView.findViewById(R.id.tv_source_name);
        }
    }
}
