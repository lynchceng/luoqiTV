package com.luoqi.mobile.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.bean.Epginfo;
import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/** 手机端 EPG 节目单适配器。 */
public class EpgAdapter extends RecyclerView.Adapter<EpgAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position, Epginfo item);
    }

    private final List<Epginfo> data = new ArrayList<>();
    private OnItemClickListener listener;
    private boolean dark;

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    /** dark=true 用于深色半透明抽屉（卡片与文字改深色主题配色）。 */
    public void setDark(boolean dark) {
        if (this.dark == dark) return;
        this.dark = dark;
        notifyDataSetChanged();
    }

    public void setData(List<Epginfo> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_epg, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        final Epginfo item = data.get(position);
        holder.time.setText(item.start == null ? "" : (item.start + (item.end == null ? "" : "-" + item.end)));
        holder.title.setText(item.title == null ? "" : item.title);
        long startMs = item.startdateTime == null ? 0 : item.startdateTime.getTime();
        long endMs = item.enddateTime == null ? 0 : item.enddateTime.getTime();
        long now = System.currentTimeMillis();
        boolean playing = startMs > 0 && endMs > 0 && now >= startMs && now <= endMs;
        boolean past = endMs > 0 && now > endMs;
        if (dark) {
            holder.itemView.setBackgroundResource(R.drawable.mobile_bg_channel_dark);
            holder.time.setTextColor(0xFF4C8DFF);
            holder.title.setTextColor(playing ? 0xFF4C8DFF : 0xFFE8E8EC);
            holder.action.setTextColor(0xFF4C8DFF);
        } else {
            holder.itemView.setBackgroundResource(R.drawable.mobile_bg_card);
            holder.time.setTextColor(holder.itemView.getResources().getColor(R.color.mobile_primary));
            holder.title.setTextColor(playing
                    ? holder.itemView.getResources().getColor(R.color.mobile_primary)
                    : holder.itemView.getResources().getColor(R.color.mobile_text_primary));
            holder.action.setTextColor(holder.itemView.getResources().getColor(R.color.mobile_primary));
        }
        holder.action.setText(playing ? "正在播放" : (past ? "回看" : "预约"));
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onItemClick(position, item);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView time;
        TextView title;
        TextView action;

        VH(@NonNull View itemView) {
            super(itemView);
            time = itemView.findViewById(R.id.tv_time);
            title = itemView.findViewById(R.id.tv_title);
            action = itemView.findViewById(R.id.tv_action);
        }
    }
}
