package com.luoqi.mobile.util;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.github.tvbox.osc.util.DanmuHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * 全屏播放的「弹幕设置」面板：右侧抽屉样式（与应用内弹层风格一致，不遮挡画面），
 * 设置项与应用「设置-弹幕」对齐（显示行数 / 滚动速度 / 透明度 / 字号比例 / 随机颜色 / 时间偏移），
 * 保留重新匹配弹幕与手动搜索弹幕源。选项以面板内二级列表呈现，不再弹出底部大弹窗；
 * 改动实时生效并写回同一批 Hawk 键。
 */
public final class MobileDanmuSettingsDialog {
    /** 与设置页保持同一组速度档位。 */
    private static final float[] SPEED_VALUES = {4.0f, 3.0f, 2.4f, 1.8f, 1.5f, 1.0f, 0.6f};
    private static final String[] SPEED_LABELS = {"极慢", "很慢", "较慢", "慢", "适中", "快", "很快"};
    private static final float[] ALPHA_VALUES = {0.3f, 0.5f, 0.7f, 0.85f, 1.0f};
    private static final String[] ALPHA_LABELS = {"30%", "50%", "70%", "85%", "100%"};
    private static final float[] SIZE_VALUES = {0.7f, 0.8f, 1.0f, 1.2f, 1.5f, 2.0f};

    private MobileDanmuSettingsDialog() {
    }

    public static void show(final Activity activity, final MobileDanmuController controller,
                            final String vodName, final String episode,
                            final MobilePlayerSideMenu sideMenu) {
        if (activity == null || activity.isFinishing()) return;
        if (controller == null || controller.isDestroyed()) {
            MobileUi.toast(activity, "弹幕未加载，请先开启弹幕");
            return;
        }

        final MobileRightPanel.Handle[] dialogRef = new MobileRightPanel.Handle[1];
        LinearLayout content = MobileRightPanel.create(activity, "弹幕设置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MobileRightPanel.dismiss(dialogRef[0]);
            }
        });

        final Panel panel = new Panel(activity, controller, dialogRef, content, vodName, episode, sideMenu);
        panel.renderMain();

        dialogRef[0] = MobileRightPanel.show(activity, MobileRightPanel.rootOf(content));
    }

    /** 面板状态与两级渲染。 */
    private static final class Panel {
        private final Activity activity;
        private final MobileDanmuController controller;
        private final MobileRightPanel.Handle[] dialogRef;
        private final LinearLayout content;
        private final String vodName;
        private final String episode;
        private final MobilePlayerSideMenu sideMenu;

        Panel(Activity activity, MobileDanmuController controller, MobileRightPanel.Handle[] dialogRef,
              LinearLayout content, String vodName, String episode, MobilePlayerSideMenu sideMenu) {
            this.activity = activity;
            this.controller = controller;
            this.dialogRef = dialogRef;
            this.content = content;
            this.vodName = vodName;
            this.episode = episode;
            this.sideMenu = sideMenu;
        }

        private void close() {
            MobileRightPanel.dismiss(dialogRef[0]);
        }

        private void apply() {
            if (controller != null && !controller.isDestroyed()) {
                controller.applySettings(true);
            }
            MobileUi.toast(activity, "弹幕设置已生效");
        }

        /* ==================== 一级：设置项 ==================== */

        void renderMain() {
            content.removeAllViews();

            // 显示行数
            LinearLayout row = MobileRightPanel.valueRow(activity, "弹幕显示行数",
                    String.valueOf(Math.min(DanmuHelper.getMaxLine(), 8)), MobileRightPanel.COLOR_SUB);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String> items = new ArrayList<>();
                    for (int i = 1; i <= 8; i++) items.add(String.valueOf(i));
                    renderOptions("弹幕显示行数", items,
                            Math.max(1, Math.min(DanmuHelper.getMaxLine(), 8)) - 1,
                            new OptionListener() {
                                @Override
                                public void onPick(int which) {
                                    DanmuHelper.setMaxLine(which + 1);
                                    apply();
                                }
                            });
                }
            });
            content.addView(row);

            // 滚动速度
            row = MobileRightPanel.valueRow(activity, "弹幕滚动速度",
                    speedLabel(DanmuHelper.getSpeed()), MobileRightPanel.COLOR_SUB);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String> items = new ArrayList<>();
                    for (String label : SPEED_LABELS) items.add(label);
                    renderOptions("弹幕滚动速度", items, nearest(SPEED_VALUES, DanmuHelper.getSpeed()),
                            new OptionListener() {
                                @Override
                                public void onPick(int which) {
                                    DanmuHelper.setSpeed(SPEED_VALUES[which]);
                                    apply();
                                }
                            });
                }
            });
            content.addView(row);

            // 透明度
            row = MobileRightPanel.valueRow(activity, "弹幕透明度",
                    alphaLabel(DanmuHelper.getAlpha()), MobileRightPanel.COLOR_SUB);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String> items = new ArrayList<>();
                    for (String label : ALPHA_LABELS) items.add(label);
                    renderOptions("弹幕透明度", items, nearest(ALPHA_VALUES, DanmuHelper.getAlpha()),
                            new OptionListener() {
                                @Override
                                public void onPick(int which) {
                                    DanmuHelper.setAlpha(ALPHA_VALUES[which]);
                                    apply();
                                }
                            });
                }
            });
            content.addView(row);

            // 字号比例
            row = MobileRightPanel.valueRow(activity, "弹幕字号比例",
                    sizeLabel(DanmuHelper.getSizeScale()), MobileRightPanel.COLOR_SUB);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String> items = new ArrayList<>();
                    for (float value : SIZE_VALUES) items.add(sizeLabel(value));
                    renderOptions("弹幕字号比例", items, nearest(SIZE_VALUES, DanmuHelper.getSizeScale()),
                            new OptionListener() {
                                @Override
                                public void onPick(int which) {
                                    DanmuHelper.setSizeScale(SIZE_VALUES[which]);
                                    apply();
                                }
                            });
                }
            });
            content.addView(row);

            // 随机颜色：直接开关
            LinearLayout colorRow = MobileRightPanel.valueRow(activity, "弹幕随机颜色",
                    DanmuHelper.useRandomColor() ? "开启" : "关闭", DanmuHelper.useRandomColor()
                    ? MobileRightPanel.COLOR_PRIMARY : MobileRightPanel.COLOR_SUB);
            colorRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    DanmuHelper.setRandomColor(!DanmuHelper.useRandomColor());
                    apply();
                    renderMain();
                }
            });
            content.addView(colorRow);

            // 时间偏移
            row = MobileRightPanel.valueRow(activity, "弹幕时间偏移",
                    offsetLabel(controller.getOffsetMs()), MobileRightPanel.COLOR_SUB);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String> items = new ArrayList<>();
                    items.add("提前 0.5 秒");
                    items.add("时间归零");
                    items.add("延后 0.5 秒");
                    renderOptions("弹幕时间偏移", items, -1,
                            new OptionListener() {
                                @Override
                                public void onPick(int which) {
                                    if (which == 0) controller.adjustOffset(-500);
                                    else if (which == 1) controller.resetOffset();
                                    else controller.adjustOffset(500);
                                    MobileUi.toast(activity, offsetLabel(controller.getOffsetMs()));
                                    renderMain();
                                }
                            });
                }
            });
            content.addView(row);

            // 重新匹配弹幕（失败自动回退旧源）
            TextView rematch = MobileRightPanel.textRow(activity, "重新匹配弹幕",
                    MobileRightPanel.COLOR_TEXT, false);
            rematch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    close();
                    controller.rematch();
                    MobileUi.toast(activity, "正在重新匹配弹幕…");
                }
            });
            content.addView(rematch);

            // 手动搜索弹幕源（候选列表点选）
            TextView search = MobileRightPanel.textRow(activity, "手动搜索弹幕源",
                    MobileRightPanel.COLOR_TEXT, false);
            search.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    close();
                    String name = controller.getSearchName();
                    if (name == null || name.length() == 0) name = vodName;
                    String ep = controller.getSearchEpisode();
                    if (ep == null || ep.length() == 0) ep = episode;
                    MobileDanmuMatcher.show(activity, name, ep,
                            new MobileDanmuMatcher.Callback() {
                                @Override
                                public void onFound(String danmu) {
                                    if (controller.isDestroyed()) return;
                                    controller.useManualSource(danmu);
                                }
                            }, sideMenu);
                }
            });
            content.addView(search);
        }

        /* ==================== 二级：选项列表 ==================== */

        private interface OptionListener {
            void onPick(int which);
        }

        private void renderOptions(final String title, List<String> items, int checked,
                                   final OptionListener listener) {
            content.removeAllViews();

            TextView back = MobileRightPanel.textRow(activity, "‹  返回", MobileRightPanel.COLOR_SUB, false);
            back.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    renderMain();
                }
            });
            content.addView(back);

            TextView head = new TextView(activity);
            head.setText(title);
            head.setTextSize(11);
            head.setTextColor(MobileRightPanel.COLOR_SUB);
            content.addView(head, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            for (int i = 0; i < items.size(); i++) {
                final int index = i;
                boolean selected = i == checked;
                TextView item = MobileRightPanel.textRow(activity, items.get(i),
                        selected ? MobileRightPanel.COLOR_PRIMARY : MobileRightPanel.COLOR_TEXT,
                        selected);
                item.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        listener.onPick(index);
                        renderMain();
                    }
                });
                content.addView(item);
            }
        }
    }

    private static String speedLabel(float speed) {
        return SPEED_LABELS[nearest(SPEED_VALUES, speed)];
    }

    private static String alphaLabel(float alpha) {
        return ALPHA_LABELS[nearest(ALPHA_VALUES, alpha)];
    }

    private static String sizeLabel(float scale) {
        if (Math.abs(scale - Math.round(scale)) < 0.01f) {
            return String.valueOf((int) Math.round(scale)) + "x";
        }
        return String.valueOf(scale) + "x";
    }

    private static String offsetLabel(int offsetMs) {
        if (offsetMs == 0) return "0.0s";
        float seconds = offsetMs / 1000f;
        return (seconds > 0 ? "+" : "") + String.format(java.util.Locale.US, "%.1f", seconds) + "s";
    }

    private static int nearest(float[] values, float target) {
        int best = 0;
        float bestDiff = Float.MAX_VALUE;
        for (int i = 0; i < values.length; i++) {
            float diff = Math.abs(values[i] - target);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best;
    }
}
