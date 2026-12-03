package com.blth.like;

import android.app.Application;
import android.content.Context;
import android.os.Bundle;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 点赞 Demo：注入 B站，轮询 App 侧「待处理」标记，用 B站 自己的登录态签名后调 likeReportV3。
 * 入口双保险：Instrumentation.callApplicationOnCreate + Application.onCreate。
 */
public class MainHook implements IXposedHookLoadPackage {

    static final String TAG = "BLTHLIKE";
    private static final String TARGET = "tv.danmaku.bili";
    private static boolean sStarted = false;
    private static long sLastAlive = 0L;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!TARGET.equals(lp.packageName)) return;
        XposedBridge.log(TAG + " hook loadPackage " + lp.packageName + " proc=" + lp.processName);
        ClassLoader cl = lp.classLoader;

        try {
            XposedHelpers.findAndHookMethod("android.app.Instrumentation", cl,
                    "callApplicationOnCreate", Application.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object a = param.args[0];
                            if (a instanceof Context) start((Context) a);
                        }
                    });
            XposedBridge.log(TAG + " Instrumentation 已挂");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " Instrumentation 挂载失败: " + t);
        }

        try {
            XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object a = param.thisObject;
                    if (a instanceof Context) start((Context) a);
                }
            });
            XposedBridge.log(TAG + " Application.onCreate 已挂");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " Application 挂载失败: " + t);
        }
    }

    private static synchronized void start(final Context ctx) {
        if (sStarted) return;
        if (!TARGET.equals(ctx.getPackageName())) return;
        sStarted = true;
        XposedBridge.log(TAG + " 监听启动，pkg=" + ctx.getPackageName());
        new Thread(new Runnable() {
            @Override
            public void run() {
                // 先报一次在线
                heartbeat(ctx, true);
                while (true) {
                    try {
                        heartbeat(ctx, false);
                        ConfigStore.Config c = ConfigStore.load(ctx);
                        if (c.pending && c.room > 0L) {
                            String ck = SendAuth.cookie(ctx);
                            String r = WbiLike.like(c.room, Math.max(1, c.click), ck);
                            XposedBridge.log(TAG + " 点赞 room=" + c.room + " click=" + c.click + " → " + r);
                            ConfigStore.Config back = ConfigStore.load(ctx);
                            back.result = r;
                            back.time = System.currentTimeMillis();
                            back.pending = false;
                            Bundle b = new Bundle();
                            b.putString(ConfigStore.COL_JSON, back.toJson());
                            ctx.getContentResolver().call(ConfigStore.URI, "save", null, b);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " 循环异常: " + t);
                    }
                    try {
                        Thread.sleep(1200L);
                    } catch (InterruptedException ignored) {
                    }
                }
            }
        }, "blth-like-watch").start();
    }

    private static void heartbeat(Context ctx, boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - sLastAlive < 30000L) return;
        try {
            ctx.getContentResolver().call(ConfigStore.URI, "alive", null, null);
            sLastAlive = now;
        } catch (Throwable t) {
            XposedBridge.log(TAG + " 心跳失败: " + t);
        }
    }
}
