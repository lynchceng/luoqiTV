package com.luoqi.mobile.ui.fragment;

import android.content.DialogInterface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.cache.VodCollect;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.SimpleVodAdapter;
import com.luoqi.mobile.model.SimpleVod;
import com.luoqi.mobile.ui.MobileDetailActivity;
import com.luoqi.mobile.ui.MobileSearchActivity;
import com.luoqi.mobile.util.MobileUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端收藏夹：列表展示、点击进入详情、长按取消收藏、右上角清空。
 */
public class MobileCollectFragment extends Fragment {
    private SimpleVodAdapter adapter;
    private RecyclerView rvList;
    private TextView tvStatus;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mobile_collect, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        rvList = view.findViewById(R.id.rv_list);
        tvStatus = view.findViewById(R.id.tv_status);
        TextView tvClear = view.findViewById(R.id.tv_clear);

        adapter = new SimpleVodAdapter();
        rvList.setLayoutManager(new GridLayoutManager(getContext(), 3));
        rvList.setAdapter(adapter);
        adapter.setListener(new SimpleVodAdapter.Listener() {
            @Override
            public void onClick(SimpleVod item) {
                if (item == null) return;
                openDetail(item);
            }

            @Override
            public void onLongClick(final SimpleVod item) {
                if (item == null) return;
                new AlertDialog.Builder(requireContext())
                        .setTitle("取消收藏")
                        .setMessage(item.name == null ? "" : item.name)
                        .setPositiveButton("取消收藏", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (item.tag instanceof VodCollect) {
                                    RoomDataManger.deleteVodCollect(((VodCollect) item.tag).getId());
                                }
                                reload();
                            }
                        })
                        .setNegativeButton("返回", null)
                        .show();
            }
        });

        tvClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(requireContext())
                        .setTitle("清空收藏夹")
                        .setMessage("确定要清空全部收藏吗？")
                        .setPositiveButton("清空", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                RoomDataManger.deleteVodCollectAll();
                                reload();
                                MobileUi.toast(getContext(), "已清空收藏夹");
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
    }

    /** 打开收藏影片：原站点在当前配置线路中已失效时，改为按影片名搜索。 */
    private void openDetail(SimpleVod item) {
        if (item == null) return;
        if (TextUtils.isEmpty(item.id) || item.id.startsWith("msearch:")
                || ApiConfig.get().getSource(item.sourceKey) == null) {
            MobileUi.toast(getContext(), "原站点已失效，已为您搜索该影片");
            startActivity(MobileSearchActivity.createIntent(requireContext(), item.name == null ? "" : item.name));
            return;
        }
        startActivity(MobileDetailActivity.createIntent(requireContext(), item.sourceKey, item.id, item.name, item.pic));
    }

    @Override
    public void onResume() {
        super.onResume();
        reload();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) {
            reload();
        }
    }

    private void reload() {
        if (adapter == null) return;
        List<VodCollect> collects = RoomDataManger.getAllVodCollect();
        List<SimpleVod> items = new ArrayList<>();
        if (collects != null) {
            for (VodCollect collect : collects) {
                if (collect == null) continue;
                String sourceName = "";
                SourceBean bean = ApiConfig.get().getSource(collect.sourceKey);
                if (bean != null && !TextUtils.isEmpty(bean.getName())) {
                    sourceName = bean.getName();
                }
                String sub = TextUtils.isEmpty(sourceName) ? "已收藏" : (sourceName + " · 已收藏");
                SimpleVod item = new SimpleVod(collect.sourceKey, collect.vodId, collect.name, collect.pic, sub);
                item.tag = collect;
                items.add(item);
            }
        }
        adapter.setData(items);
        boolean empty = items.isEmpty();
        tvStatus.setText("还没有收藏影片");
        tvStatus.setVisibility(empty ? View.VISIBLE : View.GONE);
        rvList.setVisibility(empty ? View.GONE : View.VISIBLE);
    }
}
