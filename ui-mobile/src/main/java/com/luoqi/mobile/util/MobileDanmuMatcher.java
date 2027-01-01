package com.luoqi.mobile.util;

import android.content.Context;
import android.text.TextUtils;

import com.github.tvbox.osc.api.DanmakuApi;
import com.github.tvbox.osc.bean.DanmuSearchResult;

import java.util.ArrayList;
import java.util.List;

/**
 * 手机端弹幕手动匹配：参考 CatTV 的「搜索弹幕」能力，
 * 复用 core 已有的 searchList / loadSearchResult，不改动 TV 端与 core。
 * 自动匹配不到或只返回占位弹幕时，用户可手动选择候选弹幕源。
 */
public final class MobileDanmuMatcher {
    public interface Callback {
        void onFound(String danmu);
    }

    /** 候选展示方式：全屏时由右侧抽屉提供，非全屏时回退到底部弹层。 */
    public interface ChoiceDisplayer {
        void show(String title, List<String> items, int checked, MobileUi.OnChoice callback);
    }

    private MobileDanmuMatcher() {
    }

    public static void show(final Context ctx, final String name, final String episode, final Callback callback) {
        show(ctx, name, episode, callback, null);
    }

    public static void show(final Context ctx, final String name, final String episode, final Callback callback,
                            final ChoiceDisplayer displayer) {
        if (ctx == null || callback == null || TextUtils.isEmpty(name)) return;
        if (!DanmakuApi.canSearch()) {
            MobileUi.toast(ctx, "请先开启弹幕并配置弹幕接口");
            return;
        }
        MobileUi.toast(ctx, "正在搜索可匹配的弹幕源…");
        tryCandidates(ctx, MobileDanmuQuery.candidates(name), MobileDanmuQuery.episodeLabel(episode),
                callback, displayer, 0);
    }

    private static void tryCandidates(final Context ctx, final List<String> candidates, final String episode,
                                      final Callback callback, final ChoiceDisplayer displayer, final int index) {
        if (index >= candidates.size()) {
            MobileUi.post(new Runnable() {
                @Override
                public void run() {
                    MobileUi.toast(ctx, "未找到可匹配的弹幕源");
                }
            });
            return;
        }
        final String queryName = candidates.get(index);
        DanmakuApi.searchList(queryName, episode, new DanmakuApi.SearchListCallback() {
            @Override
            public void onSuccess(List<DanmuSearchResult> results) {
                if (results == null || results.isEmpty()) {
                    tryCandidates(ctx, candidates, episode, callback, displayer, index + 1);
                    return;
                }
                final List<DanmuSearchResult> items = new ArrayList<>(results);
                List<String> names = new ArrayList<>();
                for (DanmuSearchResult result : items) {
                    names.add(result.getName());
                }
                MobileUi.post(new Runnable() {
                    @Override
                    public void run() {
                        MobileUi.OnChoice choice = new MobileUi.OnChoice() {
                            @Override
                            public void onChoice(int which) {
                                if (which < 0 || which >= items.size()) return;
                                DanmakuApi.loadSearchResult(items.get(which), new DanmakuApi.SearchResultCallback() {
                                    @Override
                                    public void onSuccess(String danmu) {
                                        if (TextUtils.isEmpty(danmu)) {
                                            MobileUi.toast(ctx, "弹幕内容为空");
                                            return;
                                        }
                                        MobileUi.post(new Runnable() {
                                            @Override
                                            public void run() {
                                                callback.onFound(danmu);
                                            }
                                        });
                                    }

                                    @Override
                                    public void onError(String message) {
                                        MobileUi.toast(ctx, "加载弹幕失败" + (TextUtils.isEmpty(message) ? "" : "：" + message));
                                    }
                                });
                            }
                        };
                        if (displayer != null) {
                            displayer.show("搜索弹幕", names, 0, choice);
                        } else {
                            MobileUi.singleChoice(ctx, "搜索弹幕", names, 0, 1, choice);
                        }
                    }
                });
            }

            @Override
            public void onError(String message) {
                tryCandidates(ctx, candidates, episode, callback, displayer, index + 1);
            }
        });
    }
}
