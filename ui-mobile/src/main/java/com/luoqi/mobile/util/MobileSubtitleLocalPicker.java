package com.luoqi.mobile.util;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.luoqi.mobile.R;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 手机端「导入本地字幕」应用内文件浏览器：
 * 不再限制固定目录，也不再调起横屏下显示过大的系统文件选择页，
 * 以紧凑深色弹窗从内部存储开始浏览，点选 srt/ass/ssa/vtt 等字幕文件即回传路径。
 */
public final class MobileSubtitleLocalPicker {
    public interface OnPickListener {
        void onPick(String path);
    }

    private static final int COLOR_BG = 0xF21E222B;
    private static final int COLOR_ROW = 0xFF2B303A;
    private static final int COLOR_TEXT = 0xFFE8E8EC;
    private static final int COLOR_SUB = 0xFF9AA0AC;
    private static final int COLOR_DIR = 0xFFE8B45A;
    private static final int COLOR_PRIMARY = 0xFF4C8DFF;
    private static final int REQUEST_STORAGE = 2102;

    /** 授权后重新打开：Activity 在 onRequestPermissionsResult 中转发。 */
    private static OnPickListener pendingListener;
    /** 当前已打开的浏览弹窗：目录跳转前先关闭，避免弹窗层层堆叠。 */
    private static AlertDialog currentDialog;

    private static void closeCurrent() {
        try {
            if (currentDialog != null) currentDialog.dismiss();
        } catch (Throwable ignored) {
        }
        currentDialog = null;
    }

    private MobileSubtitleLocalPicker() {
    }

    public static void show(final Activity activity, final OnPickListener listener) {
        if (activity == null || activity.isFinishing() || listener == null) return;
        if (!hasStoragePermission(activity)) {
            pendingListener = listener;
            try {
                ActivityCompat.requestPermissions(activity,
                        new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            } catch (Throwable t) {
                MobileUi.toast(activity, "无法申请存储权限，请在系统设置中授予");
            }
            MobileUi.toast(activity, "请授予存储权限以浏览本地字幕文件");
            return;
        }
        pendingListener = null;
        closeCurrent();
        File root = Environment.getExternalStorageDirectory();
        showBrowser(activity, root == null ? new File("/") : root, listener);
    }

    /** 由宿主 Activity.onRequestPermissionsResult 转发：授权成功后重新打开浏览弹窗。 */
    public static void onPermissionResult(Activity activity, int requestCode,
                                          String[] permissions, int[] grantResults) {
        if (requestCode != REQUEST_STORAGE || pendingListener == null) return;
        boolean granted = false;
        if (grantResults != null) {
            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_GRANTED) {
                    granted = true;
                    break;
                }
            }
        }
        OnPickListener listener = pendingListener;
        pendingListener = null;
        if (granted && activity != null && !activity.isFinishing()) {
            show(activity, listener);
        } else {
            MobileUi.toast(activity, "未授予存储权限，无法浏览本地字幕");
        }
    }

    private static boolean hasStoragePermission(Activity activity) {
        try {
            return ContextCompat.checkSelfPermission(activity,
                    Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void showBrowser(final Activity activity, final File dir, final OnPickListener listener) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = MobileUi.dp(activity, 14);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_BG);
        bg.setCornerRadius(MobileUi.dp(activity, 14));
        root.setBackgroundDrawable(bg);

        TextView title = new TextView(activity);
        title.setText("选择本地字幕");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(14);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        final TextView path = new TextView(activity);
        path.setText(dir.getAbsolutePath());
        path.setTextSize(11);
        path.setTextColor(COLOR_SUB);
        path.setSingleLine(true);
        path.setEllipsize(TextUtils.TruncateAt.START);
        path.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pathLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 26));
        pathLp.topMargin = MobileUi.dp(activity, 6);
        path.setLayoutParams(pathLp);
        root.addView(path);

        // 常用目录快捷跳转
        LinearLayout quick = new LinearLayout(activity);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams quickLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quickLp.topMargin = MobileUi.dp(activity, 4);
        quick.setLayoutParams(quickLp);
        root.addView(quick);
        addQuick(activity, quick, "内部存储", Environment.getExternalStorageDirectory(), dir, listener);
        addQuick(activity, quick, "Download", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), dir, listener);
        addQuick(activity, quick, "Documents", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), dir, listener);
        addQuick(activity, quick, "Movies", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), dir, listener);

        final ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0);
        scrollLp.weight = 1;
        scrollLp.topMargin = MobileUi.dp(activity, 8);
        scroll.setLayoutParams(scrollLp);
        root.addView(scroll);

        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min(MobileUi.dp(activity, 420), (int) (screenH * 0.72f)));
        root.setLayoutParams(rootLp);

        render(activity, dir, listener, list, path);
        closeCurrent();
        currentDialog = MobileUi.centerDialog(activity, root);
    }

    private static void addQuick(final Activity activity, LinearLayout quick, String label,
                                 final File target, final File current, final OnPickListener listener) {
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextSize(11);
        tv.setTextColor(COLOR_PRIMARY);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_ROW);
        bg.setCornerRadius(MobileUi.dp(activity, 7));
        tv.setBackgroundDrawable(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, MobileUi.dp(activity, 26), 1f);
        lp.rightMargin = MobileUi.dp(activity, 6);
        tv.setLayoutParams(lp);
        quick.addView(tv);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (target == null || !target.exists() || !target.isDirectory()) {
                    MobileUi.toast(activity, "目录不存在");
                    return;
                }
                if (TextUtils.equals(target.getAbsolutePath(), current.getAbsolutePath())) return;
                closeCurrent();
                showBrowser(activity, target, listener);
            }
        });
    }

    private static void render(final Activity activity, final File dir,
                               final OnPickListener listener, final LinearLayout list, TextView pathView) {
        list.removeAllViews();
        if (pathView != null) pathView.setText(dir.getAbsolutePath());
        final File parent = dir.getParentFile();

        if (parent != null) {
            TextView up = row(activity, "返回上一级", COLOR_SUB, false);
            up.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeCurrent();
                    showBrowser(activity, parent, listener);
                }
            });
            list.addView(up);
        }

        List<File> dirs = new ArrayList<>();
        List<File> files = new ArrayList<>();
        File[] children = dir.listFiles();
        if (children == null) {
            TextView empty = row(activity, "无法读取该目录（可能无权限或不可访问）", COLOR_SUB, false);
            list.addView(empty);
            return;
        }
        for (File child : children) {
            if (child == null || child.getName().startsWith(".")) continue;
            if (child.isDirectory()) dirs.add(child);
            else if (isSubtitleFile(child.getName())) files.add(child);
        }
        Collections.sort(dirs, alphaComparator());
        Collections.sort(files, alphaComparator());

        for (final File d : dirs) {
            TextView row = row(activity, d.getName() + " /", COLOR_DIR, false);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeCurrent();
                    showBrowser(activity, d, listener);
                }
            });
            list.addView(row);
        }
        for (final File f : files) {
            TextView row = row(activity, f.getName(), COLOR_TEXT, true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeCurrent();
                    listener.onPick(f.getAbsolutePath());
                }
            });
            list.addView(row);
        }
        if (dirs.isEmpty() && files.isEmpty()) {
            list.addView(row(activity, "此目录下没有字幕文件", COLOR_SUB, false));
        }
    }

    private static java.util.Comparator<File> alphaComparator() {
        return new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().toLowerCase(Locale.ROOT)
                        .compareTo(b.getName().toLowerCase(Locale.ROOT));
            }
        };
    }

    private static boolean isSubtitleFile(String name) {
        if (TextUtils.isEmpty(name)) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".srt") || lower.endsWith(".ass") || lower.endsWith(".ssa")
                || lower.endsWith(".vtt") || lower.endsWith(".stl") || lower.endsWith(".ttml");
    }

    private static TextView row(Activity activity, String text, int color, boolean selectable) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(color);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(MobileUi.dp(activity, 12), 0, MobileUi.dp(activity, 12), 0);
        tv.setBackgroundResource(selectable ? R.drawable.mobile_bg_panel_item_selected
                : R.drawable.mobile_bg_panel_item);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 38));
        lp.bottomMargin = MobileUi.dp(activity, 5);
        tv.setLayoutParams(lp);
        return tv;
    }
}
