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
import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.cache.RoomDataManger;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.SimpleVodAdapter;
import com.luoqi.mobile.model.SimpleVod;
import com.luoqi.mobile.ui.MobileDetailActivity;
import com.luoqi.mobile.ui.MobileSearchActivity;
import com.luoqi.mobile.util.MobileUi;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端观看历史：列表展示、点击继续观看、长按删除单条、右上角清空。
 */
public class MobileHistoryFragment extends Fragment {
    private SimpleVodAdapter adapter;
    private RecyclerView rvList;
    private TextView tvStatus;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mobile_history, container, false);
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
                        .setTitle("删除观看历史")
                        .setMessage(item.name == null ? "" : item.name)
                        .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (item.tag instanceof VodInfo) {
                                    RoomDataManger.deleteVodRecord(item.sourceKey, (VodInfo) item.tag);
                                }
                                reload();
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });

        tvClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(requireContext())
                        .setTitle("清空观看历史")
                        .setMessage("确定要清空全部观看历史吗？")
                        .setPositiveButton("清空", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                RoomDataManger.deleteVodRecordAll();
                                reload();
                                MobileUi.toast(getContext(), "已清空观看历史");
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
    }

    /** 打开历史影片：原站点在当前配置线路中已失效时，改为按影片名搜索。 */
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
        List<VodInfo> records = RoomDataManger.getAllVodRecord(100);
        List<SimpleVod> items = new ArrayList<>();
        if (records != null) {
            for (VodInfo info : records) {
                if (info == null) continue;
                String sub = TextUtils.isEmpty(info.playNote) ? "" : ("看到：" + info.playNote);
                if (TextUtils.isEmpty(sub) && !TextUtils.isEmpty(info.note)) {
                    sub = info.note;
                }
                SimpleVod item = new SimpleVod(info.sourceKey, info.id, info.name, info.pic, sub);
                item.tag = info;
                items.add(item);
            }
        }
        adapter.setData(items);
        boolean empty = items.isEmpty();
        tvStatus.setText("暂无观看历史");
        tvStatus.setVisibility(empty ? View.VISIBLE : View.GONE);
        rvList.setVisibility(empty ? View.GONE : View.VISIBLE);
    }
}
