package com.luoqi.mobile.ui;

import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.github.tvbox.osc.receiver.PushReceiver;
import com.github.tvbox.osc.server.ControlManager;
import com.luoqi.mobile.R;
import com.luoqi.mobile.util.MobileQrCode;
import com.luoqi.mobile.util.MobileUi;

/**
 * 手机端推送配置页：展示局域网推送地址与二维码，并支持把剪贴板中的播放地址推送到播放器。
 * 复用了 core 的远程控制服务（ControlManager）与推送接收器（PushReceiver）。
 */
public class MobilePushActivity extends BaseMobileActivity {
    private TextView tvAddress;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mobile_push);
        ControlManager.init(getApplicationContext());
        tvAddress = findViewById(R.id.tv_address);
        ImageView ivQr = findViewById(R.id.iv_qr);

        String address = ControlManager.get().getAddress(false);
        if (TextUtils.isEmpty(address)) {
            tvAddress.setText("无法获取局域网地址，请确认设备已连接 Wi-Fi 后重试");
        } else {
            String page = address + "push.html";
            tvAddress.setText("手机 / 电脑扫描二维码，或浏览器访问：\n" + page);
            ivQr.setImageBitmap(MobileQrCode.generate(page, MobileUi.dp(this, 220)));
        }

        findViewById(R.id.iv_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.btn_copy).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileUi.copyToClipboard(MobilePushActivity.this, tvAddress.getText().toString());
                MobileUi.toast(MobilePushActivity.this, "推送地址已复制");
            }
        });
        findViewById(R.id.btn_push_url).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (manager != null && manager.hasPrimaryClip() && manager.getPrimaryClip() != null
                            && manager.getPrimaryClip().getItemCount() > 0) {
                        CharSequence text = manager.getPrimaryClip().getItemAt(0).coerceToText(MobilePushActivity.this);
                        if (!TextUtils.isEmpty(text)) {
                            PushReceiver.send(MobilePushActivity.this, text.toString().trim());
                            MobileUi.toast(MobilePushActivity.this, "播放地址已推送");
                            return;
                        }
                    }
                    MobileUi.toast(MobilePushActivity.this, "剪贴板中没有播放地址");
                } catch (Throwable ignored) {
                    MobileUi.toast(MobilePushActivity.this, "推送失败，请手动复制地址后再试");
                }
            }
        });
    }
}
