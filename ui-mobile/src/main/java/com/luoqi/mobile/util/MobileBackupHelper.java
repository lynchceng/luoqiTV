package com.luoqi.mobile.util;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.data.AppDataManager;
import com.github.tvbox.osc.util.FileUtils;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Iterator;
import java.util.List;

/**
 * 手机端数据备份 / 恢复：备份目录与 TV 端一致（/sdcard/tvbox_backup/时间/），
 * 包含 sqlite 数据库与 Hawk 配置快照，便于两端共用备份文件。
 */
public final class MobileBackupHelper {
    private MobileBackupHelper() {
    }

    public static File rootDir() {
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        return new File(root + "/tvbox_backup/");
    }

    public static List<String> list() {
        List<String> result = new ArrayList<>();
        try {
            File file = rootDir();
            File[] list = file.listFiles();
            if (!file.exists() || list == null) return result;
            Arrays.sort(list, new Comparator<File>() {
                @Override
                public int compare(File o1, File o2) {
                    if (o1.isDirectory() && o2.isFile()) return -1;
                    return o1.isFile() && o2.isDirectory() ? 1 : o2.getName().compareTo(o1.getName());
                }
            });
            for (File f : list) {
                if (result.size() >= 10) break;
                if (f.isDirectory()) result.add(f.getName());
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    public static String backup() {
        try {
            File root = rootDir();
            if (!root.exists() && !root.mkdirs()) return "无法创建备份目录";
            Date now = new Date();
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd-HHmmss");
            File backup = new File(root, f.format(now));
            if (!backup.mkdirs()) return "无法创建备份目录";
            File db = new File(backup, "sqlite");
            if (!AppDataManager.backup(db)) {
                FileUtils.recursiveDelete(backup);
                return "DB文件不存在";
            }
            SharedPreferences sp = App.getInstance().getSharedPreferences("Hawk2", Context.MODE_PRIVATE);
            JSONObject jsonObject = new JSONObject();
            for (String key : sp.getAll().keySet()) {
                jsonObject.put(key, sp.getString(key, ""));
            }
            SharedPreferences crypto = App.getInstance().getSharedPreferences("crypto.KEY_256", Context.MODE_PRIVATE);
            for (String key : crypto.getAll().keySet()) {
                jsonObject.put(key, crypto.getString(key, ""));
            }
            if (!FileUtils.writeSimple(jsonObject.toString().getBytes("UTF-8"), new File(backup, "hawk"))) {
                FileUtils.recursiveDelete(backup);
                return "备份配置失败";
            }
            return "备份成功";
        } catch (Throwable e) {
            return "备份失败";
        }
    }

    public static String restore(Context context, String dir) {
        try {
            File backup = new File(rootDir(), dir);
            if (!backup.exists()) return "备份不存在";
            File db = new File(backup, "sqlite");
            if (!AppDataManager.restore(db)) return "DB文件恢复失败";
            byte[] data = FileUtils.readSimple(new File(backup, "hawk"));
            if (data == null) return "配置恢复失败";
            String hawkJson = new String(data, "UTF-8");
            JSONObject jsonObject = new JSONObject(hawkJson);
            Iterator<String> it = jsonObject.keys();
            SharedPreferences sharedPreferences = App.getInstance().getSharedPreferences("Hawk2", Context.MODE_PRIVATE);
            SharedPreferences crypto = App.getInstance().getSharedPreferences("crypto.KEY_256", Context.MODE_PRIVATE);
            while (it.hasNext()) {
                String key = it.next();
                String value = jsonObject.getString(key);
                if (key.equals("cipher_key")) {
                    crypto.edit().putString(key, value).commit();
                } else {
                    sharedPreferences.edit().putString(key, value).commit();
                }
            }
            scheduleRestart(context);
            return "恢复成功，即将重启应用";
        } catch (Throwable e) {
            return "恢复失败";
        }
    }

    public static boolean delete(String dir) {
        try {
            File backup = new File(rootDir(), dir);
            FileUtils.recursiveDelete(backup);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private static void scheduleRestart(final Context context) {
        if (context == null) return;
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
                    if (intent != null) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        context.startActivity(intent);
                        android.os.Process.killProcess(android.os.Process.myPid());
                        System.exit(0);
                    }
                } catch (Throwable ignored) {
                }
            }
        }, 2500);
    }
}
