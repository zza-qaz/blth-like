package com.blth.like;

import android.content.Context;
import android.os.Bundle;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** 点赞 Demo：注入 B站，监听 App 侧「点赞」请求，用 B站 自己的登录态签 wbi 后调 likeReportV3 */
public class MainHook implements IXposedHookLoadPackage {

    static final String TAG = "BLTHLIKE";
    private static final String TARGET = "tv.danmaku.bili";
    private static boolean started = false;
    private static volatile int sLastSeq = -1;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!TARGET.equals(lp.packageName)) return;
        XposedBridge.log(TAG + " 已注入 " + lp.packageName);
        try {
            XposedHelpers.findAndHookMethod("android.app.Application", lp.classLoader, "onCreate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!(param.thisObject instanceof Context)) return;
                            Context ctx = (Context) param.thisObject;
                            if (!TARGET.equals(ctx.getPackageName())) return;
                            start(ctx);
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TAG + " 挂载失败: " + t);
        }
    }

    private static synchronized void start(final Context ctx) {
        if (started) return;
        started = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                XposedBridge.log(TAG + " 监听已启动");
                while (true) {
                    try {
                        ConfigStore.Config c = ConfigStore.load(ctx);
                        if (sLastSeq < 0) sLastSeq = c.seq;
                        if (c.seq != sLastSeq) {
                            sLastSeq = c.seq;
                            if (c.room > 0L) {
                                String ck = SendAuth.cookie(ctx);
                                String r = WbiLike.like(c.room, Math.max(1, c.click), ck);
                                XposedBridge.log(TAG + " 点赞 seq=" + c.seq + " → " + r);
                                ConfigStore.Config back = ConfigStore.load(ctx);
                                back.result = r;
                                back.time = System.currentTimeMillis();
                                Bundle b = new Bundle();
                                b.putString(ConfigStore.COL_JSON, back.toJson());
                                ctx.getContentResolver().call(ConfigStore.URI, "save", null, b);
                            }
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " 循环异常: " + t);
                    }
                    try {
                        Thread.sleep(1500L);
                    } catch (InterruptedException ignored) {
                    }
                }
            }
        }, "blth-like-watch").start();
    }
}
