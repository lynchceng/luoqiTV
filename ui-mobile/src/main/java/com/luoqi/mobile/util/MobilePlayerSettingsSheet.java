package com.luoqi.mobile.util;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.PlayerHelper;
import com.luoqi.mobile.R;
import com.orhanobut.hawk.Hawk;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import xyz.doikki.videoplayer.player.VideoView;

/**
 * 底部「播放设置」弹层（详情页「设置」与播放页「设置」共用，样式参考影视详情设置面板）：
 * 播放器（IJK硬解 / IJK软解 / EXO）、画面缩放、倍速播放、片头/片尾/重播/刷新；
 * 播放页额外展示更多功能（弹幕/字幕/音轨/解析/清晰度/投屏/外部播放器/上一集/下一集）。
 */
public final class MobilePlayerSettingsSheet {
    public interface Listener {
        void onPlayerChanged(int option);

        void onScaleChanged(int scale);

        void onSpeedChanged(float speed);

        void onAction(int action);
    }

    public static final int ACTION_INTRO = 1;
    public static final int ACTION_OUTRO = 2;
    public static final int ACTION_REPLAY = 3;
    public static final int ACTION_REFRESH = 4;
    public static final int ACTION_DANMU = 11;
    public static final int ACTION_SUBTITLE = 12;
    public static final int ACTION_TRACK = 13;
    public static final int ACTION_PARSE = 14;
    public static final int ACTION_QUALITY = 15;
    public static final int ACTION_CAST = 16;
    public static final int ACTION_EXTERNAL = 17;
    public static final int ACTION_PREV = 18;
    public static final int ACTION_NEXT = 19;

    /** 播放器选项：0=IJK硬解 1=IJK软解 2=EXO。 */
    private static final String[] PLAYER_LABELS = {"IJK硬解", "IJK软解", "EXO"};
    private static final float[] SPEED_VALUES = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f};
    private static final String[] SPEED_LABELS = {"0.5", "0.75", "1.0", "1.25", "1.5", "1.75", "2.0", "3.0"};
    private static final String KEY_SPEED = "mobile_play_speed";
    private static final String[] EXTRA_LABELS = {"弹幕", "字幕", "音轨", "解析", "清晰度", "投屏", "外部播放器", "上一集", "下一集"};
    private static final int[] EXTRA_ACTIONS = {
            ACTION_DANMU, ACTION_SUBTITLE, ACTION_TRACK, ACTION_PARSE, ACTION_QUALITY,
            ACTION_CAST, ACTION_EXTERNAL, ACTION_PREV, ACTION_NEXT
    };

    private static final int DARK_SHEET = 0xFF1E222B;
    private static final int DARK_GROUP = 0xFF2B303A;
    private static final int DARK_TEXT = 0xFFE8E8EC;
    private static final int DARK_PRIMARY = 0xFF4C8DFF;

    private MobilePlayerSettingsSheet() {
    }

    /* ==================== 配置读写 ==================== */

    public static int getPlayerOption() {
        int type = MobilePrefs.getInt(HawkConfig.PLAY_TYPE, 2);
        if (type == 1) {
            String codec = MobilePrefs.getString(HawkConfig.IJK_CODEC, "硬解码");
            return "软解码".equals(codec) ? 1 : 0;
        }
        return 2;
    }

    public static String getPlayerLabel() {
        int opt = getPlayerOption();
        if (opt == 0) return "IJK硬";
        if (opt == 1) return "IJK软";
        return "Exo";
    }

    public static void applyPlayerOption(int option) {
        if (option == 0) {
            Hawk.put(HawkConfig.PLAY_TYPE, 1);
            Hawk.put(HawkConfig.IJK_CODEC, "硬解码");
        } else if (option == 1) {
            Hawk.put(HawkConfig.PLAY_TYPE, 1);
            Hawk.put(HawkConfig.IJK_CODEC, "软解码");
        } else {
            Hawk.put(HawkConfig.PLAY_TYPE, 2);
        }
    }

    public static int getScale() {
        return MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0);
    }

    public static void setScale(int scale) {
        Hawk.put(HawkConfig.PLAY_SCALE, scale);
    }

    /** 规避 player 模块 MATCH_PARENT 的 MeasureSpec 缺陷：手机端用「裁剪」等价实现铺满。 */
    public static int safeScale(int scale) {
        return scale == VideoView.SCREEN_SCALE_MATCH_PARENT
                ? VideoView.SCREEN_SCALE_CENTER_CROP
                : scale;
    }

    /**
     * 全屏播放页生效比例：
     * - 未设置 / 默认（0）保持视频原始宽高比自适应（SCREEN_SCALE_DEFAULT），
     *   能铺满的视频（比例与屏幕一致的）自然铺满，比例不一致的保留正常黑边，不再默认裁剪/拉伸；
     * - 仅当用户显式选择「填充」（MATCH_PARENT）时用裁剪等价铺满，规避 player 模块 MeasureSpec 缺陷。
     */
    public static int playerScale(int savedScale) {
        if (savedScale == VideoView.SCREEN_SCALE_MATCH_PARENT) {
            return VideoView.SCREEN_SCALE_CENTER_CROP;
        }
        if (savedScale < 0 || savedScale > VideoView.SCREEN_SCALE_CENTER_CROP) {
            return VideoView.SCREEN_SCALE_DEFAULT;
        }
        return savedScale;
    }

    /**
     * 手机端直播播放器配置：使用 LIVE_PLAY_TYPE（直播默认播放器）而非 PLAY_TYPE。
     * core 的单参 PlayerHelper.updateCfg(VideoView) 只读取 PLAY_TYPE，会导致
     * 「直播默认播放器」设置无效；此处显式读取 LIVE_PLAY_TYPE / IJK_CODEC / PLAY_RENDER
     * 构造 cfg 并调用双参 updateCfg，仅影响手机端直播预览与全屏页。
     */
    public static void applyLivePlayerCfg(VideoView liveVideo) {
        try {
            JSONObject cfg = new JSONObject();
            int pl = MobilePrefs.getInt(HawkConfig.LIVE_PLAY_TYPE,
                    MobilePrefs.getInt(HawkConfig.PLAY_TYPE, 2));
            if (pl == 0) pl = 2; // 0 非有效内核，回退 EXO
            cfg.put("pl", pl);
            cfg.put("ijk", MobilePrefs.getString(HawkConfig.IJK_CODEC, "硬解码"));
            cfg.put("pr", MobilePrefs.getInt(HawkConfig.PLAY_RENDER, 0));
            cfg.put("sc", MobilePrefs.getInt(HawkConfig.LIVE_PLAY_SCALE, 0));
            PlayerHelper.updateCfg(liveVideo, cfg);
        } catch (Throwable t) {
            PlayerHelper.updateCfg(liveVideo);
        }
    }

    public static float[] getSpeedValues() {
        return SPEED_VALUES.clone();
    }

    public static String[] getSpeedLabels() {
        return SPEED_LABELS.clone();
    }

    public static float getSpeed() {
        try {
            float value = MobilePrefs.getFloat(KEY_SPEED, 1.0f);
            return value <= 0f ? 1.0f : value;
        } catch (Throwable t) {
            return 1.0f;
        }
    }

    public static void setSpeed(float speed) {
        Hawk.put(KEY_SPEED, speed <= 0f ? 1.0f : speed);
    }

    /** 把当前播放器/缩放配置写回影片的 playerCfg，保证播放页按最新设置播放。 */
    public static void syncVodPlayerCfg(VodInfo info) {
        if (info == null) return;
        try {
            JSONObject cfg = new JSONObject();
            if (!TextUtils.isEmpty(info.playerCfg)) {
                JSONObject saved = new JSONObject(info.playerCfg);
                Iterator<String> keys = saved.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    cfg.put(key, saved.get(key));
                }
            }
            cfg.put("pl", MobilePrefs.getInt(HawkConfig.PLAY_TYPE, 2));
            cfg.put("ijk", MobilePrefs.getString(HawkConfig.IJK_CODEC, "硬解码"));
            cfg.put("sc", safeScale(MobilePrefs.getInt(HawkConfig.PLAY_SCALE, 0)));
            info.playerCfg = cfg.toString();
        } catch (Throwable ignored) {
        }
    }

    /* ==================== 弹层 ==================== */

    public static AlertDialog show(final Activity activity, boolean forceDark, boolean withExtraActions,
                                   final Listener listener) {
        return showInternal(activity, forceDark, withExtraActions, listener, false);
    }

    /** 播放页使用：右侧半透明面板展示播放设置，避免底部弹层在横屏时遮挡大半画面。 */
    public static AlertDialog showSide(final Activity activity, final Listener listener) {
        return showInternal(activity, true, true, listener, true);
    }

    private static AlertDialog showInternal(final Activity activity, boolean forceDark, boolean withExtraActions,
                                            final Listener listener, final boolean rightSide) {
        if (activity == null || activity.isFinishing()) return null;
        View root;
        try {
            root = LayoutInflater.from(activity).inflate(R.layout.dialog_mobile_player_settings, null, false);
        } catch (Throwable t) {
            MobileUi.toast(activity, "无法打开设置面板");
            return null;
        }
        final AlertDialog dialog = rightSide
                ? MobileUi.rightPanel(activity, root)
                : MobileUi.bottomSheet(activity, root);
        if (dialog == null) return null;

        final int colorNormal = forceDark ? DARK_TEXT : ContextCompat.getColor(activity, R.color.mobile_sheet_text_primary);
        final int colorSelected = forceDark ? DARK_PRIMARY : ContextCompat.getColor(activity, R.color.mobile_primary);
        final int groupBg = forceDark ? DARK_GROUP : ContextCompat.getColor(activity, R.color.mobile_sheet_option_bg);

        if (forceDark) {
            applyDark(activity, root, rightSide);
        }
        if (rightSide) {
            ViewGroup rootGroup = (ViewGroup) root;
            if (rootGroup.getChildCount() > 0) {
                rootGroup.getChildAt(0).setVisibility(View.GONE);
            }
            View scroll = root.findViewById(R.id.sheet_scroll);
            if (scroll != null && scroll.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) scroll.getLayoutParams();
                slp.height = 0;
                slp.weight = 1;
                scroll.setLayoutParams(slp);
            }
        }

        // 播放器
        final LinearLayout llPlayer = root.findViewById(R.id.ll_player_types);
        final List<TextView> playerViews = new ArrayList<>();
        int playerSelected = getPlayerOption();
        for (int i = 0; i < PLAYER_LABELS.length; i++) {
            final int index = i;
            TextView tv = buildOption(activity, PLAYER_LABELS[i], i == playerSelected, colorNormal, colorSelected, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, MobileUi.dp(activity, 38));
            lp.weight = 1;
            tv.setLayoutParams(lp);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyPlayerOption(index);
                    refreshSelection(playerViews, index, colorNormal, colorSelected);
                    if (listener != null) listener.onPlayerChanged(index);
                }
            });
            playerViews.add(tv);
            llPlayer.addView(tv);
        }

        // 画面缩放
        final LinearLayout llScales = root.findViewById(R.id.ll_scales);
        final List<TextView> scaleViews = new ArrayList<>();
        int scaleSelected = getScale();
        if (scaleSelected < 0 || scaleSelected > 5) scaleSelected = 0;
        for (int i = 0; i <= 5; i++) {
            final int index = i;
            String label = com.github.tvbox.osc.util.PlayerHelper.getScaleName(i);
            TextView tv = buildOption(activity, label, i == scaleSelected, colorNormal, colorSelected, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, MobileUi.dp(activity, 38));
            lp.weight = 1;
            tv.setLayoutParams(lp);
            tv.setTextSize(12);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setScale(index);
                    refreshSelection(scaleViews, index, colorNormal, colorSelected);
                    if (listener != null) listener.onScaleChanged(index);
                }
            });
            scaleViews.add(tv);
            llScales.addView(tv);
        }

        // 倍速
        final LinearLayout llSpeeds = root.findViewById(R.id.ll_speeds);
        final List<TextView> speedViews = new ArrayList<>();
        final float currentSpeed = getSpeed();
        int speedSelected = 2;
        for (int i = 0; i < SPEED_VALUES.length; i++) {
            if (Math.abs(SPEED_VALUES[i] - currentSpeed) < 0.01f) {
                speedSelected = i;
                break;
            }
        }
        for (int i = 0; i < SPEED_VALUES.length; i++) {
            final int index = i;
            TextView tv = buildOption(activity, SPEED_LABELS[i], i == speedSelected, colorNormal, colorSelected, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, MobileUi.dp(activity, 38));
            lp.leftMargin = MobileUi.dp(activity, 2);
            lp.rightMargin = MobileUi.dp(activity, 2);
            tv.setMinWidth(MobileUi.dp(activity, 52));
            tv.setLayoutParams(lp);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setSpeed(SPEED_VALUES[index]);
                    refreshSelection(speedViews, index, colorNormal, colorSelected);
                    if (listener != null) listener.onSpeedChanged(SPEED_VALUES[index]);
                }
            });
            speedViews.add(tv);
            llSpeeds.addView(tv);
        }

        // 片头 / 片尾 / 重播 / 刷新
        bindAction(root.findViewById(R.id.btn_intro), ACTION_INTRO, dialog, listener);
        bindAction(root.findViewById(R.id.btn_outro), ACTION_OUTRO, dialog, listener);
        bindAction(root.findViewById(R.id.btn_replay), ACTION_REPLAY, dialog, listener);
        bindAction(root.findViewById(R.id.btn_refresh), ACTION_REFRESH, dialog, listener);

        // 更多功能（仅播放页）
        View llExtra = root.findViewById(R.id.ll_extra);
        if (withExtraActions) {
            llExtra.setVisibility(View.VISIBLE);
            LinearLayout llExtraActions = root.findViewById(R.id.ll_extra_actions);
            for (int i = 0; i < EXTRA_LABELS.length; i++) {
                final int action = EXTRA_ACTIONS[i];
                TextView tv = new TextView(activity);
                tv.setText(EXTRA_LABELS[i]);
                tv.setTextSize(13);
                tv.setSingleLine(true);
                tv.setGravity(Gravity.CENTER);
                tv.setTextColor(colorNormal);
                tv.setPadding(MobileUi.dp(activity, 14), 0, MobileUi.dp(activity, 14), 0);
                tv.setBackgroundDrawable(roundBg(activity, groupBg, 10));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, MobileUi.dp(activity, 38));
                lp.rightMargin = MobileUi.dp(activity, 8);
                tv.setLayoutParams(lp);
                tv.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss(dialog);
                        if (listener != null) listener.onAction(action);
                    }
                });
                llExtraActions.addView(tv);
            }
        } else {
            llExtra.setVisibility(View.GONE);
        }

        // 限制弹层最大高度，避免小屏设备内容超出屏幕（右侧面板已铺满高度，无需处理）
        if (!rightSide) {
            final View scroll = root.findViewById(R.id.sheet_scroll);
            root.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
                        int max = (int) (screenH * 0.82f);
                        if (root.getHeight() > max && scroll != null) {
                            scroll.getLayoutParams().height = max - MobileUi.dp(activity, 30);
                            scroll.requestLayout();
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        return dialog;
    }

    private static void bindAction(View view, final int action, final AlertDialog dialog, final Listener listener) {
        if (view == null) return;
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss(dialog);
                if (listener != null) listener.onAction(action);
            }
        });
    }

    private static void dismiss(AlertDialog dialog) {
        try {
            if (dialog != null) dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    private static TextView buildOption(Context context, String text, boolean selected,
                                        int colorNormal, int colorSelected, int heightDp) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, MobileUi.dp(context, 38)));
        applyOptionState(tv, selected, colorNormal, colorSelected);
        return tv;
    }

    private static void applyOptionState(TextView tv, boolean selected, int colorNormal, int colorSelected) {
        tv.setTextColor(selected ? colorSelected : colorNormal);
        tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        if (selected) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0x334C8DFF);
            bg.setStroke(MobileUi.dp(tv.getContext(), 1.5f), colorSelected);
            bg.setCornerRadius(MobileUi.dp(tv.getContext(), 8));
            tv.setBackgroundDrawable(bg);
        } else {
            tv.setBackgroundDrawable(null);
        }
    }

    private static void refreshSelection(List<TextView> views, int selected, int colorNormal, int colorSelected) {
        for (int i = 0; i < views.size(); i++) {
            applyOptionState(views.get(i), i == selected, colorNormal, colorSelected);
        }
    }

    private static GradientDrawable roundBg(Context context, int color, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(MobileUi.dp(context, radiusDp));
        return bg;
    }

    private static void applyDark(Activity activity, View root, boolean rightSide) {
        GradientDrawable sheet = new GradientDrawable();
        float r = MobileUi.dp(activity, 20);
        if (rightSide) {
            sheet.setColor(0xE61E222B);
            sheet.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        } else {
            sheet.setColor(DARK_SHEET);
            sheet.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        }
        root.setBackgroundDrawable(sheet);

        View handle = null;
        ViewGroup rootGroup = (ViewGroup) root;
        if (rootGroup.getChildCount() > 0) handle = rootGroup.getChildAt(0);
        if (handle != null) {
            GradientDrawable hb = new GradientDrawable();
            hb.setColor(0xFF4A4A55);
            hb.setCornerRadius(MobileUi.dp(activity, 2));
            handle.setBackgroundDrawable(hb);
        }

        int[] groups = {R.id.ll_player_types, R.id.ll_scales, R.id.ll_speeds};
        for (int id : groups) {
            View v = root.findViewById(id);
            if (v != null) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(DARK_GROUP);
                g.setCornerRadius(MobileUi.dp(activity, 12));
                v.setBackgroundDrawable(g);
            }
        }
        int[] buttons = {R.id.btn_intro, R.id.btn_outro, R.id.btn_replay, R.id.btn_refresh};
        for (int id : buttons) {
            View v = root.findViewById(id);
            if (v != null) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(DARK_GROUP);
                g.setCornerRadius(MobileUi.dp(activity, 10));
                v.setBackgroundDrawable(g);
                if (v instanceof TextView) ((TextView) v).setTextColor(DARK_TEXT);
            }
        }
        int[] titles = {R.id.tv_section_player, R.id.tv_section_scale, R.id.tv_section_speed, R.id.tv_section_extra};
        for (int id : titles) {
            View v = root.findViewById(id);
            if (v instanceof TextView) ((TextView) v).setTextColor(DARK_TEXT);
        }
    }
}
