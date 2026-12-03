package com.blth.like;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import org.json.JSONObject;

/** 极简配置：模块 App 与 B站 进程通过 ContentProvider 交换 */
public final class ConfigStore {

    public static final String AUTHORITY =
            BuildConfig.PROVIDER_AUTHORITY;
    public static final Uri URI = Uri.parse("content://" + AUTHORITY + "/config");
    public static final String COL_JSON = "json";

    private ConfigStore() {
    }

    public static class Config {
        public long room = 0L;
        public int click = 1;
        public int seq = 0;
        public String result = "";
        public long time = 0L;
        public boolean pending = false;
        public boolean probe = false;
        public String probeReport = "";
        public long alive = 0L;

        public String toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("room", room);
                o.put("click", click);
                o.put("seq", seq);
                o.put("result", result);
                o.put("time", time);
                o.put("pending", pending);
                o.put("probe", probe);
                o.put("probeReport", probeReport);
                o.put("alive", alive);
                return o.toString();
            } catch (Throwable t) {
                return "{}";
            }
        }

        public static Config fromJson(String s) {
            Config c = new Config();
            try {
                JSONObject o = new JSONObject(s == null ? "{}" : s);
                c.room = o.optLong("room", 0L);
                c.click = o.optInt("click", 1);
                c.seq = o.optInt("seq", 0);
                c.result = o.optString("result", "");
                c.time = o.optLong("time", 0L);
                c.pending = o.optBoolean("pending", false);
                c.probe = o.optBoolean("probe", false);
                c.probeReport = o.optString("probeReport", "");
                c.alive = o.optLong("alive", 0L);
            } catch (Throwable ignored) {
            }
            return c;
        }
    }

    /** B站 进程里查配置（模块 App 没装/没跑时返回默认） */
    public static String queryRaw(Context ctx) {
        try {
            // 优先用 call("load")，Cursor 那条作兜底
            Bundle b = ctx.getContentResolver().call(URI, "load", null, null);
            if (b != null && b.containsKey(COL_JSON)) return b.getString(COL_JSON);
        } catch (Throwable ignored) {
        }
        try {
            android.database.Cursor c = ctx.getContentResolver().query(URI, null, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        int idx = c.getColumnIndex(COL_JSON);
                        if (idx >= 0) return c.getString(idx);
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static Config load(Context ctx) {
        return Config.fromJson(queryRaw(ctx));
    }

    /** 模块 App 自己读写本地 */
    public static Config loadLocal(Context ctx) {
        return Config.fromJson(ctx.getSharedPreferences("blth_like", Context.MODE_PRIVATE)
                .getString(COL_JSON, "{}"));
    }

    public static void saveLocal(Context ctx, Config c) {
        ctx.getSharedPreferences("blth_like", Context.MODE_PRIVATE)
                .edit().putString(COL_JSON, c.toJson()).apply();
    }

    /** 抓包日志（只在抓包模式里写，最多保留 8 条） */
    public static void appendLog(Context ctx, String line) {
        android.content.SharedPreferences sp =
                ctx.getSharedPreferences("blth_like", Context.MODE_PRIVATE);
        String old = sp.getString("capture", "");
        String[] parts = old.isEmpty() ? new String[]{} : old.split("\n\n");
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, parts.length - 7);
        for (int i = start; i < parts.length; i++) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(parts[i]);
        }
        if (sb.length() > 0) sb.append("\n\n");
        sb.append(line);
        sp.edit().putString("capture", sb.toString()).apply();
    }

    public static String readLog(Context ctx) {
        return ctx.getSharedPreferences("blth_like", Context.MODE_PRIVATE)
                .getString("capture", "");
    }

    public static void clearLog(Context ctx) {
        ctx.getSharedPreferences("blth_like", Context.MODE_PRIVATE)
                .edit().remove("capture").apply();
    }
}
