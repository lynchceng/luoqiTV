package com.luoqi.mobile.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.util.ImgUtil;
import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 直播频道适配器：卡片式频道网格（台标/首字头像 + 频道名）。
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
        String name = item.getChannelName() == null ? "" : item.getChannelName();
        holder.tv.setText(name);
        holder.tvAvatar.setText(TextUtils.isEmpty(name) ? "?" : name.substring(0, 1));
        String logo = item.getChannelLogo();
        if (TextUtils.isEmpty(logo)) {
            holder.ivLogo.setImageDrawable(null);
            holder.ivLogo.setVisibility(View.GONE);
        } else {
            holder.ivLogo.setVisibility(View.VISIBLE);
            int radius = MobileUi.dp(holder.itemView.getContext(), 8);
            ImgUtil.load(MobileUi.safeUrl(logo), holder.ivLogo, radius, 0, 0, name, ImageView.ScaleType.CENTER_CROP);
        }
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
        TextView tvAvatar;
        ImageView ivLogo;

        VH(@NonNull View itemView) {
            super(itemView);
            tv = itemView.findViewById(R.id.tv_name);
            tvAvatar = itemView.findViewById(R.id.tv_avatar);
            ivLogo = itemView.findViewById(R.id.iv_logo);
        }
    }
}
