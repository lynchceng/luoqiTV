package com.luoqi.mobile.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.bean.LiveChannelItem;
import com.luoqi.mobile.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 直播频道适配器（右侧列表）。
 */
public class LiveChannelAdapter extends RecyclerView.Adapter<LiveChannelAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private final List<LiveChannelItem> data = new ArrayList<>();
    private OnItemClickListener listener;

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setData(List<LiveChannelItem> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mobile_live_channel, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, final int position) {
        LiveChannelItem item = data.get(position);
        holder.tv.setText(item.getChannelName() == null ? "" : item.getChannelName());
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
