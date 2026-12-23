package com.luoqi.mobile.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.util.ImgUtil;
import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileLiveLogoHelper;
import com.luoqi.mobile.util.MobileUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 直播频道适配器：单列列表（台标/序号回退 + 频道名 + 频道序号）。
 * 台标解析逻辑对齐 TV 端，由 {@link MobileLiveLogoHelper} 统一处理。
 */
public class LiveChannelAdapter extends RecyclerView.Adapter<LiveChannelAdapter.VH> {
    public interface OnItemClickListener {
        void onItemClick(int position);
    }

    private final List<LiveChannelItem> data = new ArrayList<>();
    private OnItemClickListener listener;
    private String logoPattern = "";
    private int selectedIndex = -1;
    private boolean dark;

    public void setOnItemClickListener(OnItemClickListener listener) {
        this.listener = listener;
    }

    /** dark=true 用于深色半透明抽屉（文字改浅色、卡片改半透明底）。 */
    public void setDark(boolean dark) {
        if (this.dark == dark) return;
        this.dark = dark;
        notifyDataSetChanged();
    }

    /** 当前直播源的 logo 模板配置（为空表示未配置，"false" 表示禁用）。 */
    public void setLogoPattern(String pattern) {
        String next = pattern == null ? "" : pattern;
        if (next.equals(logoPattern)) return;
        this.logoPattern = next;
        notifyDataSetChanged();
    }

    public void setSelectedIndex(int index) {
        if (selectedIndex == index) return;
        selectedIndex = index;
        notifyDataSetChanged();
    }

    public void setData(List<LiveChannelItem> list) {
        data.clear();
        if (list != null) data.addAll(list);
        if (selectedIndex >= data.size()) selectedIndex = -1;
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

        int num = item.getChannelNum();
        if (num > 0) {
            holder.tvSub.setText("频道 " + num);
            holder.tvSub.setVisibility(View.VISIBLE);
        } else {
            String source = item.getSourceName();
            if (TextUtils.isEmpty(source)) {
                holder.tvSub.setVisibility(View.GONE);
            } else {
                holder.tvSub.setText(source);
                holder.tvSub.setVisibility(View.VISIBLE);
            }
        }

        String logo = MobileLiveLogoHelper.resolveLogo(item, logoPattern);
        if (TextUtils.isEmpty(logo)) {
            holder.ivLogo.setImageDrawable(null);
            holder.ivLogo.setVisibility(View.INVISIBLE);
            holder.tvFallback.setVisibility(View.VISIBLE);
            holder.tvFallback.setText(MobileLiveLogoHelper.fallbackText(item));
        } else {
            holder.tvFallback.setVisibility(View.GONE);
            holder.ivLogo.setVisibility(View.VISIBLE);
            int radius = MobileUi.dp(holder.itemView.getContext(), 4);
            ImgUtil.load(MobileUi.safeUrl(logo), holder.ivLogo, radius, 0, 0, name, ImageView.ScaleType.FIT_CENTER);
        }

        boolean selected = position == selectedIndex;
        if (dark) {
            holder.itemView.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_live_selected_dark
                    : R.drawable.mobile_bg_channel_dark);
            holder.tv.setTextColor(selected ? 0xFFF5C451 : 0xFFE8E8EC);
            holder.tvSub.setTextColor(0xFFB8BAC4);
            holder.tvFallback.setTextColor(0xFFE8E8EC);
            holder.logoBox.setBackgroundResource(R.drawable.mobile_bg_logo_box_dark);
        } else {
            holder.itemView.setBackgroundResource(selected
                    ? R.drawable.mobile_bg_live_selected
                    : R.drawable.mobile_bg_channel);
            holder.tv.setTextColor(ContextCompat.getColor(holder.itemView.getContext(),
                    selected ? R.color.mobile_primary : R.color.mobile_text_primary));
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
        TextView tvSub;
        TextView tvFallback;
        ImageView ivLogo;
        View logoBox;

        VH(@NonNull View itemView) {
            super(itemView);
            tv = itemView.findViewById(R.id.tv_name);
            tvSub = itemView.findViewById(R.id.tv_sub);
            tvFallback = itemView.findViewById(R.id.tv_fallback);
            ivLogo = itemView.findViewById(R.id.iv_logo);
            logoBox = itemView.findViewById(R.id.logo_box);
        }
    }
}
