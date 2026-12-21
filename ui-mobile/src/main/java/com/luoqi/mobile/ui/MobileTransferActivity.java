package com.luoqi.mobile.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.github.tvbox.osc.server.ControlManager;
import com.github.tvbox.osc.server.RemoteServer;
import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileQrCode;
import com.luoqi.mobile.util.MobileUi;

import java.io.File;

/**
 * 手机端文件传输页：展示网页上传入口二维码，并轮询展示已传输的文件列表。
 * 复用 core 的远程控制服务与传输目录。
 */
public class MobileTransferActivity extends BaseMobileActivity {
    private TextView tvAddress;
    private LinearLayout fileContainer;
    private final Handler handler = new Handler();
    private String fileSignature = "";
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            loadFiles();
            handler.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_transfer);
        ControlManager.init(getApplicationContext());
        tvAddress = findViewById(R.id.tv_address);
        fileContainer = findViewById(R.id.file_container);
        ImageView ivQr = findViewById(R.id.iv_qr);

        String address = ControlManager.get().getAddress(false);
        if (TextUtils.isEmpty(address)) {
            tvAddress.setText("无法获取局域网地址，请确认设备已连接 Wi-Fi 后重试");
        } else {
            String page = address + "transfer.html";
            tvAddress.setText("手机或电脑扫描二维码，或浏览器访问：\n" + page);
            ivQr.setImageBitmap(MobileQrCode.generate(page, MobileUi.dp(this, 200)));
        }

        findViewById(R.id.iv_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        loadFiles();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    private void loadFiles() {
        File[] files = RemoteServer.getTransferDirectory().listFiles();
        StringBuilder signature = new StringBuilder();
        if (files != null) {
            for (File file : files) {
                if (file.isFile()) signature.append(file.getName()).append(':').append(file.length()).append(';');
            }
        }
        String current = signature.toString();
        if (current.equals(fileSignature)) return;
        fileSignature = current;
        fileContainer.removeAllViews();
        if (files == null || files.length == 0) {
            TextView empty = new TextView(this);
            empty.setText("暂无文件，可通过上方网页上传");
            empty.setTextColor(getResources().getColor(R.color.mobile_text_secondary));
            empty.setTextSize(13);
            empty.setPadding(MobileUi.dp(this, 4), MobileUi.dp(this, 12), MobileUi.dp(this, 4), MobileUi.dp(this, 12));
            fileContainer.addView(empty);
            return;
        }
        for (File file : files) {
            if (file.isFile()) addFileRow(file);
        }
    }

    private void addFileRow(final File file) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.mobile_bg_card);
        int pad = MobileUi.dp(this, 10);
        row.setPadding(pad, pad, pad, pad);

        TextView name = new TextView(this);
        name.setText(file.getName() + "  " + readable(file.length()));
        name.setTextColor(getResources().getColor(R.color.mobile_text_primary));
        name.setTextSize(13);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        name.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openFile(file);
            }
        });
        row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        TextView delete = new TextView(this);
        delete.setText("删除");
        delete.setTextColor(getResources().getColor(R.color.mobile_danger));
        delete.setTextSize(13);
        delete.setPadding(MobileUi.dp(this, 10), 0, 0, 0);
        delete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (file.delete()) {
                    fileSignature = "";
                    loadFiles();
                    MobileUi.toast(MobileTransferActivity.this, "已删除");
                }
            }
        });
        row.addView(delete, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        fileContainer.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void openFile(File file) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        Uri uri;
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            uri = Uri.fromFile(file);
        }
        intent.setDataAndType(uri, mimeType(file.getName()));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "没有找到可以打开此文件的应用", Toast.LENGTH_SHORT).show();
        }
    }

    private String mimeType(String name) {
        String lower = name.toLowerCase();
        if (lower.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".avi")) return "video/*";
        if (lower.endsWith(".mp3") || lower.endsWith(".flac")) return "audio/*";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")) return "image/*";
        if (lower.endsWith(".json") || lower.endsWith(".txt")) return "text/plain";
        return "*/*";
    }

    private String readable(long size) {
        if (size < 1024) return size + " B";
        if (size < 1048576) return (size / 1024) + " KB";
        return (size / 1048576) + " MB";
    }
}
