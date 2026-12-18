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

import com.github.tvbox.osc.cache.RoomDataManger;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.ImgUtil;
import com.github.tvbox.osc.viewmodel.SourceViewModel;
import com.luoqi.core.DeviceMode;
import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileConfig;
import com.luoqi.mobile.util.MobileUi;
import com.orhanobut.hawk.Hawk;

/**
 * 手机端设置页：接口地址、直播地址、界面模式、播放器与缓存清理。
 */
public class MobileSettingsFragment extends Fragment {
    private EditText etApiUrl;
    private EditText etLiveUrl;
    private TextView tvUiMode;
    private TextView tvPlayer;
    private TextView tvVersion;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mobile_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        etApiUrl = view.findViewById(R.id.et_api_url);
        etLiveUrl = view.findViewById(R.id.et_live_url);
        tvUiMode = view.findViewById(R.id.tv_ui_mode);
        tvPlayer = view.findViewById(R.id.tv_player);
        tvVersion = view.findViewById(R.id.tv_version);

        etApiUrl.setText(Hawk.get(HawkConfig.API_URL, ""));
        etLiveUrl.setText(Hawk.get(HawkConfig.LIVE_API_URL, ""));
        updateUiMode();
        updatePlayer();
        tvVersion.setText("洛奇TV 手机版  版本 " + DefaultConfig.getAppVersionName(requireContext()));

        view.findViewById(R.id.btn_save_api).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveApiUrl();
            }
        });
        view.findViewById(R.id.btn_save_live).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveLiveUrl();
            }
        });
        view.findViewById(R.id.btn_ui_mode).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseUiMode();
            }
        });
        view.findViewById(R.id.btn_player).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choosePlayer();
            }
        });
        view.findViewById(R.id.btn_clear_img).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ImgUtil.clearCache();
                MobileUi.toast(getContext(), "图片缓存已清理");
            }
        });
        view.findViewById(R.id.btn_clear_history).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmClear("清空观看历史", "确定要清空全部观看历史吗？", new Runnable() {
                    @Override
                    public void run() {
                        RoomDataManger.deleteVodRecordAll();
                        MobileUi.toast(getContext(), "观看历史已清空");
                    }
                });
            }
        });
        view.findViewById(R.id.btn_clear_collect).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmClear("清空收藏夹", "确定要清空全部收藏吗？", new Runnable() {
                    @Override
                    public void run() {
                        RoomDataManger.deleteVodCollectAll();
                        MobileUi.toast(getContext(), "收藏夹已清空");
                    }
                });
            }
        });
        view.findViewById(R.id.btn_clear_cache).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                RoomDataManger.deleteCacheAll();
                FileUtils.cleanPlayerCache();
                MobileUi.toast(getContext(), "播放缓存已清理");
            }
        });
    }

    private void saveApiUrl() {
        String url = etApiUrl.getText().toString().trim();
        if (TextUtils.isEmpty(url)) {
            MobileUi.toast(getContext(), "请输入接口地址");
            return;
        }
        Hawk.put(HawkConfig.API_URL, url);
        HistoryHelper.setApiHistory(url);
        SourceViewModel.clearRuntimeCache();
        MobileConfig.reset();
        MobileUi.toast(getContext(), "接口地址已保存，返回首页将自动重新加载");
    }

    private void saveLiveUrl() {
        String url = etLiveUrl.getText().toString().trim();
        Hawk.put(HawkConfig.LIVE_API_URL, url);
        if (!TextUtils.isEmpty(url)) {
            HistoryHelper.setLiveApiHistory(url);
        }
        MobileUi.toast(getContext(), "直播地址已保存");
    }

    private void chooseUiMode() {
        final int[] values = {DeviceMode.MODE_AUTO, DeviceMode.MODE_TV, DeviceMode.MODE_MOBILE};
        final String[] labels = {"自动识别（推荐）", "强制 TV 模式", "强制手机模式"};
        int current = Hawk.get(HawkConfig.UI_MODE, DeviceMode.MODE_AUTO);
        int checked = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == current) checked = i;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle("界面模式")
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        Hawk.put(HawkConfig.UI_MODE, values[which]);
                        DeviceMode.clearCache();
                        updateUiMode();
                        MobileUi.toast(getContext(), "已切换为「" + labels[which] + "」，重新打开应用后生效");
                    }
                })
                .show();
    }

    private void choosePlayer() {
        final int[] values = {2, 1};
        final String[] labels = {"ExoPlayer（推荐）", "IJKPlayer"};
        int current = Hawk.get(HawkConfig.PLAY_TYPE, 2);
        int checked = current == 1 ? 1 : 0;
        new AlertDialog.Builder(requireContext())
                .setTitle("默认播放器")
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        Hawk.put(HawkConfig.PLAY_TYPE, values[which]);
                        updatePlayer();
                        MobileUi.toast(getContext(), "已切换为「" + labels[which] + "」");
                    }
                })
                .show();
    }

    private void updateUiMode() {
        if (tvUiMode != null) {
            tvUiMode.setText(DeviceMode.getModeName(requireContext()));
        }
    }

    private void updatePlayer() {
        if (tvPlayer != null) {
            int type = Hawk.get(HawkConfig.PLAY_TYPE, 2);
            tvPlayer.setText(type == 1 ? "IJKPlayer" : "ExoPlayer");
        }
    }

    private void confirmClear(String title, String message, final Runnable action) {
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        action.run();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
