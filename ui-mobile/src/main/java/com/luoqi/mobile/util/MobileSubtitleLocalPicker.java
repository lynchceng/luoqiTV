package com.luoqi.mobile.util;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Environment;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 手机端「导入本地字幕」应用内文件浏览面板：右侧抽屉样式（与全屏弹层风格一致）。
 * 不再限制固定目录，也不调起横屏下显示过大的系统文件选择页——
 * 从内部存储开始浏览目录、点选 srt/ass/ssa/vtt 等字幕文件即回传路径；
 * 目录跳转在面板内原地刷新，不再层层叠弹窗。
 */
public final class MobileSubtitleLocalPicker {
    public interface OnPickListener {
        void onPick(String path);
    }

    private static final int REQUEST_STORAGE = 2102;

    /** 授权后重新打开：Activity 在 onRequestPermissionsResult 中转发。 */
    private static OnPickListener pendingListener;
    /** 当前已打开的浏览面板：重新打开前先关闭，避免面板堆叠。 */
    private static AlertDialog currentDialog;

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
        closePanel();
        File root = Environment.getExternalStorageDirectory();
        openPanel(activity, root == null ? new File("/") : root, listener);
    }

    /** 由宿主 Activity.onRequestPermissionsResult 转发：授权成功后重新打开浏览面板。 */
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

    private static void closePanel() {
        try {
            if (currentDialog != null) currentDialog.dismiss();
        } catch (Throwable ignored) {
        }
        currentDialog = null;
    }

    private static boolean hasStoragePermission(Activity activity) {
        try {
            return ContextCompat.checkSelfPermission(activity,
                    Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 打开浏览面板：路径行 + 常用目录快捷行 + 目录/字幕文件列表（面板内导航）。 */
    private static void openPanel(final Activity activity, final File startDir, final OnPickListener listener) {
        final AlertDialog[] dialogRef = new AlertDialog[1];
        final LinearLayout[] listRef = new LinearLayout[1];
        LinearLayout content = MobileRightPanel.create(activity, "选择本地字幕", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileRightPanel.dismiss(dialogRef[0]);
            }
        });

        final TextView path = new TextView(activity);
        path.setTextSize(11);
        path.setTextColor(MobileRightPanel.COLOR_SUB);
        path.setSingleLine(true);
        path.setEllipsize(TextUtils.TruncateAt.START);
        path.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pathLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, MobileUi.dp(activity, 24));
        pathLp.bottomMargin = MobileUi.dp(activity, 4);
        path.setLayoutParams(pathLp);
        content.addView(path);

        // 常用目录快捷行
        LinearLayout quick = new LinearLayout(activity);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams quickLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quickLp.bottomMargin = MobileUi.dp(activity, 6);
        quick.setLayoutParams(quickLp);
        content.addView(quick);

        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        listRef[0] = list;

        addQuick(activity, quick, "内部存储", Environment.getExternalStorageDirectory(),
                path, listener, listRef);
        addQuick(activity, quick, "Download",
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                path, listener, listRef);
        addQuick(activity, quick, "Documents",
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                path, listener, listRef);
        addQuick(activity, quick, "Movies",
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                path, listener, listRef);

        currentDialog = MobileRightPanel.show(activity, MobileRightPanel.rootOf(content));
        dialogRef[0] = currentDialog;
        renderDir(activity, startDir, listener, listRef[0], path);
    }

    private static void addQuick(final Activity activity, LinearLayout quick, String label,
                                 final File target, final TextView path,
                                 final OnPickListener listener, final LinearLayout[] listRef) {
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextSize(11);
        tv.setTextColor(MobileRightPanel.COLOR_PRIMARY);
        tv.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(MobileRightPanel.COLOR_ROW);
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
                renderDir(activity, target, listener, listRef[0], path);
            }
        });
    }

    private static void renderDir(final Activity activity, final File dir,
                                  final OnPickListener listener, LinearLayout list, TextView pathView) {
        if (list == null) return;
        list.removeAllViews();
        if (pathView != null) pathView.setText(dir.getAbsolutePath());
        final File parent = dir.getParentFile();

        if (parent != null) {
            TextView up = MobileRightPanel.textRow(activity, "‹  返回上一级", MobileRightPanel.COLOR_SUB, false);
            up.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    renderDir(activity, parent, listener, list, pathView);
                }
            });
            list.addView(up);
        }

        List<File> dirs = new ArrayList<>();
        List<File> files = new ArrayList<>();
        File[] children = dir.listFiles();
        if (children == null) {
            list.addView(MobileRightPanel.textRow(activity, "无法读取该目录（可能无权限或不可访问）",
                    MobileRightPanel.COLOR_SUB, false));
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
            TextView row = MobileRightPanel.textRow(activity, d.getName() + " /", MobileRightPanel.COLOR_DIR, false);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    renderDir(activity, d, listener, list, pathView);
                }
            });
            list.addView(row);
        }
        for (final File f : files) {
            TextView row = MobileRightPanel.textRow(activity, f.getName(), MobileRightPanel.COLOR_TEXT, true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closePanel();
                    listener.onPick(f.getAbsolutePath());
                }
            });
            list.addView(row);
        }
        if (dirs.isEmpty() && files.isEmpty()) {
            list.addView(MobileRightPanel.textRow(activity, "此目录下没有字幕文件",
                    MobileRightPanel.COLOR_SUB, false));
        }
    }

    private static Comparator<File> alphaComparator() {
        return new Comparator<File>() {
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
}
