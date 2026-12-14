package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.github.tvbox.osc.R;

import org.jetbrains.annotations.NotNull;

public class ResetAppDialog extends BaseDialog {

    private final TextView btnConfirm;
    private final TextView btnCancel;

    public ResetAppDialog(@NonNull @NotNull Context context, final OnListener listener) {
        super(context);
        setContentView(R.layout.dialog_reset_app);
        setCanceledOnTouchOutside(false);
        btnConfirm = findViewById(R.id.btnConfirmReset);
        btnCancel = findViewById(R.id.btnCancel);
        TextView tvTip = findViewById(R.id.tvResetTip);
        tvTip.setText("确定要重置 APP 吗？此操作将清空所有数据，包含播放历史、收藏、配置线路等，所有设置恢复为默认状态，数据无法恢复！");

        btnConfirm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                if (listener != null) listener.confirm();
            }
        });
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                if (listener != null) listener.cancel();
            }
        });
        btnCancel.requestFocus();
    }

    public interface OnListener {
        void confirm();

        void cancel();
    }
}
