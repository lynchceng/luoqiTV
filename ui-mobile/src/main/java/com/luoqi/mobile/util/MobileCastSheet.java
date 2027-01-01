package com.luoqi.mobile.util;

import android.app.Activity;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.github.tvbox.osc.dlna.CastDevice;
import com.github.tvbox.osc.dlna.CastVideo;
import com.github.tvbox.osc.dlna.DLNACastManager;
import com.luoqi.mobile.R;

import org.fourthline.cling.android.AndroidUpnpService;
import org.fourthline.cling.controlpoint.ActionCallback;
import org.fourthline.cling.controlpoint.ControlPoint;
import org.fourthline.cling.model.action.ActionInvocation;
import org.fourthline.cling.model.message.UpnpResponse;
import org.fourthline.cling.model.meta.RemoteDevice;
import org.fourthline.cling.model.meta.RemoteService;
import org.fourthline.cling.model.types.UDAServiceType;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * 手机端投屏弹层：参考 CatTV CastSheet 的「搜索中 → 设备列表 → 投屏遥控」形态，
 * 样式沿用当前手机端底部设置弹层（mobile_bg_sheet_*），仅作用于 ui-mobile。
 * 设备发现与投屏推送复用 core DLNACastManager；遥控命令通过 Cling ControlPoint 发出，
 * 不修改 core / player / ui-tv。
 */
public final class MobileCastSheet {
    public interface OnReturnPosition {
        void onReturnPosition(long positionMs);
    }

    private interface CommandCallback {
        void onResult(String value);
    }

    private static final long SEARCH_FINISH_MS = 12000L;
    private static final long CLOCK_INTERVAL_MS = 3000L;
    private static final UDAServiceType AV_TRANSPORT = new UDAServiceType("AVTransport", 1);
    private static final UDAServiceType RENDERING_CONTROL = new UDAServiceType("RenderingControl", 1);

    private MobileCastSheet() {
    }

    public static AlertDialog show(final Activity activity, final String title,
                                   final String url, final HashMap<String, String> headers,
                                   final long position, final OnReturnPosition onReturnPosition) {
        if (activity == null || activity.isFinishing()) return null;
        if (TextUtils.isEmpty(url)) {
            MobileUi.toast(activity, "当前没有可投屏的地址");
            return null;
        }
        View root;
        try {
            root = android.view.LayoutInflater.from(activity).inflate(R.layout.dialog_mobile_cast, null, false);
        } catch (Throwable t) {
            MobileUi.toast(activity, "无法打开投屏面板");
            return null;
        }
        final AlertDialog dialog = MobileUi.centerDialog(activity, root);
        if (dialog == null) return null;
        View handle = root.findViewById(R.id.cast_sheet_handle);
        if (handle != null) handle.setVisibility(View.GONE);

        final Handler handler = new Handler(Looper.getMainLooper());
        final DLNACastManager manager = DLNACastManager.get();
        final TextView tvTitle = root.findViewById(R.id.tv_cast_title);
        final TextView tvHint = root.findViewById(R.id.tv_cast_hint);
        final View llSearching = root.findViewById(R.id.ll_cast_searching);
        final ProgressBar pb = root.findViewById(R.id.pb_cast);
        final View tvEmpty = root.findViewById(R.id.tv_cast_empty);
        final LinearLayout llDevices = root.findViewById(R.id.ll_cast_devices);
        final LinearLayout llRemote = root.findViewById(R.id.ll_cast_remote);
        final View llActions = root.findViewById(R.id.ll_cast_actions);
        final TextView tvClock = root.findViewById(R.id.tv_cast_clock);
        final TextView tvVolume = root.findViewById(R.id.tv_cast_volume);
        final SeekBar sbVolume = root.findViewById(R.id.sb_cast_volume);
        final View btnRefresh = root.findViewById(R.id.btn_cast_refresh);
        final View btnCancel = root.findViewById(R.id.btn_cast_cancel);

        if (!TextUtils.isEmpty(title)) tvTitle.setText(title);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss(dialog);
            }
        });

        // 限制弹层最大高度，避免横屏或设备列表较长时遮挡过多画面
        final ScrollView scroll = root.findViewById(R.id.cast_sheet_scroll);
        root.post(new Runnable() {
            @Override
            public void run() {
                try {
                    int screenH = activity.getResources().getDisplayMetrics().heightPixels;
                    int max = (int) (screenH * (screenH > activity.getResources().getDisplayMetrics().widthPixels ? 0.70f : 0.76f));
                    if (root.getHeight() > max) {
                        scroll.getLayoutParams().height = max;
                        scroll.requestLayout();
                    }
                } catch (Throwable ignored) {
                }
            }
        });

        final Runnable[] finishCheck = new Runnable[1];
        final Runnable[] clockTick = new Runnable[1];
        final long[] remoteClockMs = {0L};
        final boolean[] closed = {false};

        final Runnable renderDevices = new Runnable() {
            @Override
            public void run() {
                if (closed[0]) return;
                if (llRemote.getVisibility() == View.VISIBLE) return;
                List<CastDevice> devices;
                try {
                    devices = manager.getDevices();
                } catch (Throwable t) {
                    devices = new ArrayList<CastDevice>();
                }
                llDevices.removeAllViews();
                if (devices == null || devices.isEmpty()) {
                    llDevices.setVisibility(View.GONE);
                    llSearching.setVisibility(View.GONE);
                    tvEmpty.setVisibility(View.VISIBLE);
                    return;
                }
                tvEmpty.setVisibility(View.GONE);
                llSearching.setVisibility(View.GONE);
                llDevices.setVisibility(View.VISIBLE);
                for (final CastDevice device : devices) {
                    TextView item = new TextView(activity);
                    item.setText(device.getDisplayName());
                    item.setTextSize(13f);
                    item.setGravity(Gravity.CENTER_VERTICAL);
                    item.setSingleLine(true);
                    item.setEllipsize(TextUtils.TruncateAt.END);
                    item.setTextColor(activity.getResources().getColor(R.color.mobile_sheet_text_primary));
                    item.setBackgroundResource(R.drawable.mobile_bg_sheet_button);
                    int pad = MobileUi.dp(activity, 12);
                    item.setPadding(pad, 0, pad, 0);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 44));
                    lp.bottomMargin = MobileUi.dp(activity, 8);
                    item.setLayoutParams(lp);
                    item.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            performCast(activity, manager, device, url, title, headers, position,
                                    dialog, root, tvTitle, tvHint, tvVolume, sbVolume,
                                    llSearching, tvEmpty, llDevices, llRemote, llActions,
                                    clockTick, remoteClockMs, onReturnPosition);
                        }
                    });
                    llDevices.addView(item);
                }
            }
        };

        final Runnable startSearch = new Runnable() {
            @Override
            public void run() {
                if (closed[0]) return;
                llRemote.setVisibility(View.GONE);
                tvHint.setText("请将手机与电视连接到同一 Wi-Fi");
                llSearching.setVisibility(View.VISIBLE);
                pb.setVisibility(View.VISIBLE);
                tvEmpty.setVisibility(View.GONE);
                llDevices.setVisibility(View.GONE);
                llActions.setVisibility(View.VISIBLE);
                try {
                    manager.init(activity.getApplicationContext());
                    manager.setDeviceListener(new DLNACastManager.DeviceListener() {
                        @Override
                        public void onDeviceChanged() {
                            MobileUi.post(renderDevices);
                        }
                    });
                    manager.search();
                } catch (Throwable t) {
                    MobileUi.toast(activity, "无法启动设备搜索，请检查 Wi-Fi 连接");
                }
                handler.removeCallbacks(finishCheck[0]);
                handler.postDelayed(finishCheck[0], SEARCH_FINISH_MS);
            }
        };

        finishCheck[0] = new Runnable() {
            @Override
            public void run() {
                if (closed[0] || llRemote.getVisibility() == View.VISIBLE) return;
                pb.setVisibility(View.GONE);
                llSearching.setVisibility(View.GONE);
                if (llDevices.getChildCount() == 0) tvEmpty.setVisibility(View.VISIBLE);
            }
        };

        clockTick[0] = new Runnable() {
            @Override
            public void run() {
                if (closed[0] || llRemote.getVisibility() != View.VISIBLE) return;
                final CastDevice active = (CastDevice) llRemote.getTag();
                if (active == null) return;
                command(active, "GetPositionInfo", 0L, new CommandCallback() {
                    @Override
                    public void onResult(String value) {
                        if (closed[0] || llRemote.getVisibility() != View.VISIBLE) return;
                        long ms = parseTime(value);
                        if (ms > 0) remoteClockMs[0] = ms;
                        String text = ms > 0 ? ("电视进度 " + formatTime(ms)) : "正在读取电视进度";
                        tvClock.setText(text);
                        handler.postDelayed(clockTick[0], CLOCK_INTERVAL_MS);
                    }
                });
            }
        };

        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSearch.run();
            }
        });

        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                closed[0] = true;
                handler.removeCallbacksAndMessages(null);
                try {
                    manager.setDeviceListener(null);
                } catch (Throwable ignored) {
                }
            }
        });
        startSearch.run();
        return dialog;
    }

    @SuppressWarnings("unchecked")
    private static void performCast(final Activity activity, final DLNACastManager manager,
                                    final CastDevice device, final String url, final String title,
                                    final HashMap<String, String> headers, final long position,
                                    final AlertDialog dialog, final View root,
                                    final TextView tvTitle, final TextView tvHint,
                                    final TextView tvVolume, final SeekBar sbVolume,
                                    final View llSearching, final View tvEmpty, final View llDevices,
                                    final LinearLayout llRemote, final View llActions,
                                    final Runnable[] clockTick,
                                    final long[] remoteClockMs, final OnReturnPosition onReturnPosition) {
        CastVideo video = new CastVideo(url, TextUtils.isEmpty(title) ? "" : title, headers, position);
        try {
            manager.cast(device, video, new DLNACastManager.CastCallback() {
                @Override
                public void onResult(boolean success, String msg) {
                    if (activity.isFinishing()) return;
                    if (!success) {
                        MobileUi.toast(activity, TextUtils.isEmpty(msg) ? "投屏失败" : ("投屏失败：" + msg));
                        return;
                    }
                    MobileUi.toast(activity, "投屏成功");
                    if (findUpnpService() == null) {
                        MobileUi.toast(activity, "可在电视端控制播放或停止投屏");
                        dismiss(dialog);
                        return;
                    }
                    llRemote.setTag(device);
                    tvTitle.setText(device.getDisplayName());
                    tvHint.setText("正在投屏中");
                    llSearching.setVisibility(View.GONE);
                    tvEmpty.setVisibility(View.GONE);
                    llDevices.setVisibility(View.GONE);
                    llActions.setVisibility(View.GONE);
                    llRemote.setVisibility(View.VISIBLE);
                    remoteClockMs[0] = position;

                    bindRemoteButton(activity, root, R.id.btn_cast_pause, device, "Pause", 0L, remoteClockMs);
                    bindRemoteButton(activity, root, R.id.btn_cast_play, device, "Play", 0L, remoteClockMs);
                    bindRemoteButton(activity, root, R.id.btn_cast_back, device, "Seek", -30000L, remoteClockMs);
                    bindRemoteButton(activity, root, R.id.btn_cast_forward, device, "Seek", 30000L, remoteClockMs);

                    root.findViewById(R.id.btn_cast_stop).setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            command(device, "Stop", 0L, new CommandCallback() {
                                @Override
                                public void onResult(String value) {
                                    if (value == null) {
                                        MobileUi.toast(activity, "电视未响应或不支持停止操作");
                                        return;
                                    }
                                    if (onReturnPosition != null && remoteClockMs[0] > 0) {
                                        onReturnPosition.onReturnPosition(remoteClockMs[0]);
                                    }
                                    dismiss(dialog);
                                }
                            });
                        }
                    });

                    sbVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                        @Override
                        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                            tvVolume.setText("电视音量 " + progress + "%");
                        }

                        @Override
                        public void onStartTrackingTouch(SeekBar seekBar) {
                        }

                        @Override
                        public void onStopTrackingTouch(SeekBar seekBar) {
                            command(device, "SetVolume", seekBar.getProgress(), null);
                        }
                    });
                    clockTick[0].run();
                }
            });
        } catch (Throwable t) {
            MobileUi.toast(activity, "投屏失败，请稍后重试");
        }
    }

    private static void bindRemoteButton(final Activity activity, View root, int viewId, final CastDevice device,
                                         final String op, final long deltaMs, final long[] remoteClockMs) {
        View view = root.findViewById(viewId);
        if (view == null) return;
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long value = deltaMs;
                if ("Seek".equals(op)) {
                    long current = remoteClockMs[0];
                    if (current <= 0) {
                        MobileUi.toast(activity, "暂未获取到电视进度");
                        return;
                    }
                    value = Math.max(0L, current + deltaMs);
                }
                command(device, op, value, new CommandCallback() {
                    @Override
                    public void onResult(String result) {
                        if (result == null) MobileUi.toast(activity, "电视未响应或不支持此操作");
                    }
                });
            }
        });
    }

    private static void dismiss(AlertDialog dialog) {
        try {
            if (dialog != null) dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    /** 按字段类型而非名称查找 core DLNACastManager 持有的 Cling 服务，规避混淆改名风险。 */
    private static AndroidUpnpService findUpnpService() {
        try {
            for (Field field : DLNACastManager.class.getDeclaredFields()) {
                if (AndroidUpnpService.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    return (AndroidUpnpService) field.get(DLNACastManager.get());
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static RemoteService findService(AndroidUpnpService upnp, CastDevice device, UDAServiceType type) {
        if (upnp == null || device == null) return null;
        for (org.fourthline.cling.model.meta.Device item : upnp.getRegistry().getDevices(new org.fourthline.cling.model.types.UDADeviceType("MediaRenderer", 1))) {
            if (!(item instanceof RemoteDevice)) continue;
            RemoteDevice remote = (RemoteDevice) item;
            if (!TextUtils.equals(remote.getIdentity().getUdn().getIdentifierString(), device.getId())) continue;
            return remote.findService(type);
        }
        return null;
    }

    private static void command(final CastDevice device, final String op, final long value,
                                final CommandCallback done) {
        AndroidUpnpService upnp = findUpnpService();
        final ControlPoint control = upnp == null ? null : upnp.getControlPoint();
        RemoteService transport = findService(upnp, device, AV_TRANSPORT);
        if (control == null || transport == null) {
            postResult(done, null);
            return;
        }
        try {
            RemoteService service = "SetVolume".equals(op)
                    ? findService(upnp, device, RENDERING_CONTROL) : transport;
            if (service == null || service.getAction(op) == null) {
                postResult(done, null);
                return;
            }
            ActionInvocation invocation = new ActionInvocation(service.getAction(op));
            invocation.setInput("InstanceID", "0");
            if ("Play".equals(op)) {
                invocation.setInput("Speed", "1");
            } else if ("Seek".equals(op)) {
                invocation.setInput("Unit", "REL_TIME");
                invocation.setInput("Target", formatTime(Math.max(0L, value)));
            } else if ("SetVolume".equals(op)) {
                invocation.setInput("Channel", "Master");
                invocation.setInput("DesiredVolume", String.valueOf(Math.max(0, Math.min(100, (int) value))));
            } else if (!"GetPositionInfo".equals(op) && !"Pause".equals(op) && !"Stop".equals(op)) {
                postResult(done, null);
                return;
            }
            control.execute(new ActionCallback(invocation) {
                @Override
                public void success(ActionInvocation invocation) {
                    if ("GetPositionInfo".equals(op)) {
                        try {
                            Object out = invocation.getOutput("RelTime").getValue();
                            postResult(done, out == null ? null : out.toString());
                        } catch (Throwable t) {
                            postResult(done, null);
                        }
                    } else {
                        postResult(done, "ok");
                    }
                }

                @Override
                public void failure(ActionInvocation invocation, UpnpResponse operation, String defaultMsg) {
                    postResult(done, null);
                }
            });
        } catch (Throwable t) {
            postResult(done, null);
        }
    }

    private static void postResult(final CommandCallback done, final String value) {
        if (done == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            done.onResult(value);
        } else {
            MobileUi.post(new Runnable() {
                @Override
                public void run() {
                    done.onResult(value);
                }
            });
        }
    }

    private static String formatTime(long ms) {
        if (ms <= 0) return "00:00:00";
        long s = ms / 1000;
        return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
    }

    private static long parseTime(String text) {
        if (TextUtils.isEmpty(text)) return 0L;
        String value = text.trim();
        int dot = value.indexOf('.');
        if (dot > 0) value = value.substring(0, dot);
        String[] parts = value.split(":");
        if (parts.length != 3) return 0L;
        try {
            long h = Long.parseLong(parts[0]);
            long m = Long.parseLong(parts[1]);
            long s = Long.parseLong(parts[2]);
            if (m > 59 || s > 59) return 0L;
            return (h * 3600 + m * 60 + s) * 1000L;
        } catch (Throwable ignored) {
            return 0L;
        }
    }
}
