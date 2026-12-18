package com.luoqi.mobile.ui.fragment;

import android.content.DialogInterface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.tvbox.osc.api.ApiConfig;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.luoqi.mobile.R;
import com.luoqi.mobile.adapter.LiveChannelAdapter;
import com.luoqi.mobile.adapter.LiveGroupAdapter;
import com.luoqi.mobile.ui.MobileLivePlayActivity;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端直播页：左侧分组、右侧频道列表；点击频道进入全屏直播播放。
 */
public class MobileLiveFragment extends Fragment {
    private RecyclerView rvGroups;
    private RecyclerView rvChannels;
    private View liveContent;
    private TextView tvStatus;

    private LiveGroupAdapter groupAdapter;
    private LiveChannelAdapter channelAdapter;
    private final List<LiveChannelGroup> groups = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int selectedGroup = 0;
    private boolean loading = false;
    private boolean loadedOnce = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mobile_live, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        liveContent = view.findViewById(R.id.live_content);
        tvStatus = view.findViewById(R.id.tv_status);
        rvGroups = view.findViewById(R.id.rv_groups);
        rvChannels = view.findViewById(R.id.rv_channels);

        groupAdapter = new LiveGroupAdapter();
        rvGroups.setLayoutManager(new LinearLayoutManager(getContext()));
        rvGroups.setAdapter(groupAdapter);
        groupAdapter.setOnItemClickListener(new LiveGroupAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                if (position < 0 || position >= groups.size()) return;
                LiveChannelGroup group = groups.get(position);
                String password = group.getGroupPassword();
                if (!TextUtils.isEmpty(password)) {
                    showPasswordDialog(group, position, password);
                } else {
                    selectGroup(position, true);
                }
            }
        });

        channelAdapter = new LiveChannelAdapter();
        rvChannels.setLayoutManager(new LinearLayoutManager(getContext()));
        rvChannels.setAdapter(channelAdapter);
        channelAdapter.setOnItemClickListener(new LiveChannelAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(int position) {
                startActivity(MobileLivePlayActivity.createIntent(requireContext(), selectedGroup, position));
            }
        });

        View reload = view.findViewById(R.id.tv_live_reload);
        if (reload != null) reload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadLive(true);
            }
        });
        View liveSettings = view.findViewById(R.id.tv_live_settings);
        if (liveSettings != null) liveSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLiveSettings();
            }
        });
    }

    /** 直播偏好设置（与播放页设置项共用同一批 Hawk 键）。 */
    private void showLiveSettings() {
        final String[] options = {
                Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_TIME, false) ? "隐藏时间" : "显示时间",
                Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_NET_SPEED, false) ? "隐藏网速" : "显示网速",
                Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_RESOLUTION, false) ? "隐藏分辨率" : "显示分辨率",
                Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_CHANNEL_REVERSE, false) ? "关闭换台反转" : "开启换台反转",
                Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_CROSS_GROUP, false) ? "关闭跨组换台" : "开启跨组换台"
        };
        new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("直播设置")
                .setItems(options, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        switch (which) {
                            case 0:
                                com.orhanobut.hawk.Hawk.put(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_TIME,
                                        !com.orhanobut.hawk.Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_TIME, false));
                                break;
                            case 1:
                                com.orhanobut.hawk.Hawk.put(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_NET_SPEED,
                                        !com.orhanobut.hawk.Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_NET_SPEED, false));
                                break;
                            case 2:
                                com.orhanobut.hawk.Hawk.put(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_RESOLUTION,
                                        !com.orhanobut.hawk.Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_SHOW_RESOLUTION, false));
                                break;
                            case 3:
                                com.orhanobut.hawk.Hawk.put(com.github.tvbox.osc.util.HawkConfig.LIVE_CHANNEL_REVERSE,
                                        !com.orhanobut.hawk.Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_CHANNEL_REVERSE, false));
                                break;
                            case 4:
                                com.orhanobut.hawk.Hawk.put(com.github.tvbox.osc.util.HawkConfig.LIVE_CROSS_GROUP,
                                        !com.orhanobut.hawk.Hawk.get(com.github.tvbox.osc.util.HawkConfig.LIVE_CROSS_GROUP, false));
                                break;
                            default:
                                break;
                        }
                        MobileUi.toast(getContext(), "直播设置已保存");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!loadedOnce) {
            loadLive(false);
        } else if (ApiConfig.get().shouldReloadLiveConfig()) {
            loadLive(false);
        }
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden) {
            if (!loadedOnce) {
                loadLive(false);
            } else if (ApiConfig.get().shouldReloadLiveConfig()) {
                loadLive(false);
            }
        }
    }

    private void loadLive(boolean force) {
        if (loading) return;
        List<LiveChannelGroup> existing = ApiConfig.get().getChannelGroupList();
        if (!force && !existing.isEmpty() && !ApiConfig.get().shouldReloadLiveConfig()) {
            bindGroups();
            return;
        }
        loading = true;
        showStatus("正在加载直播源…");
        ApiConfig.get().loadLiveConfig(!force, new ApiConfig.LoadConfigCallback() {
            @Override
            public void success() {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        loading = false;
                        if (!isAdded() || getView() == null) return;
                        bindGroups();
                    }
                });
            }

            @Override
            public void notice(String msg) {
            }

            @Override
            public void error(final String msg) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        loading = false;
                        if (!isAdded() || getView() == null) return;
                        List<LiveChannelGroup> list = ApiConfig.get().getChannelGroupList();
                        if (!list.isEmpty()) {
                            bindGroups();
                        } else {
                            showStatus("直播源加载失败：" + (TextUtils.isEmpty(msg) ? "未知错误" : msg));
                        }
                    }
                });
            }
        });
    }

    private void bindGroups() {
        groups.clear();
        groups.addAll(ApiConfig.get().getChannelGroupList());
        if (groups.isEmpty()) {
            loadedOnce = false;
            showStatus("暂无直播源，请在「设置」中填写直播接口地址");
            return;
        }
        loadedOnce = true;
        int saved = ApiConfig.getLiveGroupIndex();
        if (saved < 0 || saved >= groups.size()) saved = 0;
        groupAdapter.setData(groups, saved);
        hideStatus();
        selectGroup(saved, false);
    }

    private void selectGroup(int index, boolean save) {
        if (index < 0 || index >= groups.size()) return;
        selectedGroup = index;
        groupAdapter.setSelectedIndex(index);
        LiveChannelGroup group = groups.get(index);
        List<LiveChannelItem> channels = group.getLiveChannels();
        channelAdapter.setData(channels);
        if (save) {
            ApiConfig.setLiveGroupIndex(index);
        }
    }

    private void showPasswordDialog(final LiveChannelGroup group, final int position, final String password) {
        final EditText editText = new EditText(requireContext());
        editText.setHint("请输入分组密码");
        editText.setSingleLine(true);
        new AlertDialog.Builder(requireContext())
                .setTitle(group.getGroupName())
                .setView(editText)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String input = editText.getText().toString().trim();
                        if (password.equals(input)) {
                            selectGroup(position, true);
                        } else {
                            MobileUi.toast(getContext(), "密码错误");
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showStatus(String text) {
        if (tvStatus == null) return;
        tvStatus.setText(text);
        tvStatus.setVisibility(View.VISIBLE);
        if (liveContent != null) liveContent.setVisibility(View.GONE);
    }

    private void hideStatus() {
        if (tvStatus == null) return;
        tvStatus.setVisibility(View.GONE);
        if (liveContent != null) liveContent.setVisibility(View.VISIBLE);
    }
}
