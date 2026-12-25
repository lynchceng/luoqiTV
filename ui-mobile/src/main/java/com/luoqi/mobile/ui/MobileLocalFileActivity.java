package com.luoqi.mobile.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileUi;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 手机端本地配置文件选择器：浏览 /sdcard/TVBox 目录，选择文件后把 Uri 返回给设置页。
 */
public class MobileLocalFileActivity extends BaseMobileActivity {
    public static final String EXTRA_LIVE = "live";

    private LinearLayout fileContainer;
    private File currentDir;
    private File rootDir;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_local_file);
        fileContainer = findViewById(R.id.file_container);
        findViewById(R.id.iv_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBackPressed();
            }
        });
        initRoot();
        loadDir(rootDir);
    }

    private void initRoot() {
        File storage = Environment.getExternalStorageDirectory();
        File tvBox = new File(storage, "TVBox");
        if (!tvBox.exists()) tvBox.mkdirs();
        rootDir = tvBox.exists() && tvBox.isDirectory() ? tvBox : storage;
    }

    private void loadDir(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) {
            MobileUi.toast(this, "无法打开目录");
            return;
        }
        currentDir = dir;
        fileContainer.removeAllViews();

        TextView path = new TextView(this);
        path.setText(dir.getAbsolutePath());
        path.setTextColor(getResources().getColor(R.color.mobile_text_secondary));
        path.setTextSize(12);
        path.setPadding(MobileUi.dp(this, 4), MobileUi.dp(this, 6), MobileUi.dp(this, 4), MobileUi.dp(this, 10));
        fileContainer.addView(path);

        List<File> items = new ArrayList<>();
        if (!isStorageRoot(dir) && dir.getParentFile() != null) items.add(dir.getParentFile());
        File[] children = dir.listFiles();
        if (children != null) items.addAll(Arrays.asList(children));
        final File parent = isStorageRoot(dir) ? null : dir.getParentFile();
        Collections.sort(items, new Comparator<File>() {
            @Override
            public int compare(File left, File right) {
                if (parent != null && left.equals(parent)) return -1;
                if (parent != null && right.equals(parent)) return 1;
                if (left.isDirectory() != right.isDirectory()) return left.isDirectory() ? -1 : 1;
                return left.getName().compareToIgnoreCase(right.getName());
            }
        });

        if (items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("此目录为空");
            empty.setTextColor(getResources().getColor(R.color.mobile_text_hint));
            empty.setTextSize(13);
            empty.setPadding(MobileUi.dp(this, 4), MobileUi.dp(this, 12), MobileUi.dp(this, 4), MobileUi.dp(this, 12));
            fileContainer.addView(empty);
        }
        for (final File item : items) addRow(item, parent);
    }

    private void addRow(final File item, final File parent) {
        TextView row = new TextView(this);
        String label = (parent != null && item.equals(parent)) ? "..  返回上级" : (item.isDirectory() ? "[目录] " : "") + item.getName();
        row.setText(label);
        row.setTextColor(item.isDirectory()
                ? getResources().getColor(R.color.mobile_primary)
                : getResources().getColor(R.color.mobile_text_primary));
        row.setTextSize(14);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(MobileUi.dp(this, 12), MobileUi.dp(this, 12), MobileUi.dp(this, 12), MobileUi.dp(this, 12));
        row.setBackgroundResource(R.drawable.mobile_bg_card);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = MobileUi.dp(this, 6);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (item.isDirectory()) {
                    loadDir(item);
                } else {
                    Intent data = new Intent();
                    data.setData(Uri.fromFile(item));
                    setResult(Activity.RESULT_OK, data);
                    finish();
                }
            }
        });
        fileContainer.addView(row, params);
    }

    @Override
    public void onBackPressed() {
        if (currentDir != null && !isStorageRoot(currentDir) && currentDir.getParentFile() != null
                && !currentDir.equals(rootDir)) {
            loadDir(currentDir.getParentFile());
            return;
        }
        super.onBackPressed();
    }

    private boolean isStorageRoot(File dir) {
        try {
            return Environment.getExternalStorageDirectory().getCanonicalPath().equals(dir.getCanonicalPath());
        } catch (Throwable ignored) {
            return Environment.getExternalStorageDirectory().getAbsolutePath().equals(dir.getAbsolutePath());
        }
    }
}
