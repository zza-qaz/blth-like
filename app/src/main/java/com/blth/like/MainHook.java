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
    private static long sLastLike = 0L;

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

        installCapture(cl);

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

    /** 抓包：截获 B站 自己发出的点赞请求，原样记录 URL / 头 / body */
    private static void installCapture(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("okhttp3.Request$Builder", cl, "build",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object req = param.getResult();
                                if (req == null) return;
                                Object u = XposedHelpers.callMethod(req, "url");
                                if (u == null) return;
                                String url = String.valueOf(u);
                                // 任何带 x-bili-ticket 的请求都可以当模板（不用非得手动点赞）
                                try {
                                    String h0 = String.valueOf(XposedHelpers.callMethod(req, "headers"));
                                    if (h0.contains("x-bili-ticket")) {
                                        SendAuth.setTemplate(req);
                                    }
                                } catch (Throwable ignored) {
                                }
                                if (url.contains("api.live.bilibili.com") && url.contains("like")) {
                                    XposedBridge.log(TAG + " [like-url] " + url);
                                }
                                if (!url.contains("likeReport") && !url.contains("clickLike")
                                        && !url.contains("like_info") && !url.contains("likeInfo")) return;
                                StringBuilder sb = new StringBuilder();
                                sb.append("URL: ").append(url).append('\n');
                                sb.append("HEADERS: ")
                                        .append(XposedHelpers.callMethod(req, "headers"))
                                        .append('\n');
                                Object body = XposedHelpers.callMethod(req, "body");
                                if (body != null) {
                                    Object buf = XposedHelpers.newInstance(
                                            XposedHelpers.findClass("okio.Buffer", cl), new Object[0]);
                                    XposedHelpers.callMethod(body, "writeTo", buf);
                                    sb.append("BODY: ")
                                            .append(XposedHelpers.callMethod(buf, "readUtf8"));
                                } else {
                                    sb.append("BODY: (none)");
                                }
                                Context c = currentApp();
                                if (c != null) {
                                    Bundle b = new Bundle();
                                    b.putString("line", sb.toString());
                                    c.getContentResolver().call(ConfigStore.URI, "log", null, b);
                                }
                                String hs = String.valueOf(XposedHelpers.callMethod(req, "headers"));
                                if (hs.length() > 1500) hs = hs.substring(0, 1500);
                                if (hs.contains("x-bili-ticket") || hs.contains("Buvid")) {
                                    SendAuth.setTemplate(req);
                                    XposedBridge.log(TAG + " 已保存点赞请求模板（含风控头）");
                                }
                                XposedBridge.log(TAG + " 抓到点赞请求: " + url + "\nHEADERS> " + hs
                                        + "\nBODY> " + (sb.length() > 0 ? "见provider" : ""));
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            XposedBridge.log(TAG + " 抓包 hook 已挂");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " 抓包 hook 失败: " + t);
        }
        // 顺手捕获 B站 自己的 OkHttpClient，用来读 CookieJar
        try {
            XposedHelpers.findAndHookMethod("okhttp3.OkHttpClient$Builder", cl, "build",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object r = param.getResult();
                                if (r != null) {
                                    SendAuth.setClient(r);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            XposedBridge.log(TAG + " OkHttpClient 捕获已挂");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " OkHttpClient 捕获失败: " + t);
        }
        // 截响应体：B站 自己拉点赞数的返回里就有点赞数，直接看它叫什么字段
        try {
            XposedHelpers.findAndHookMethod("okhttp3.ResponseBody", cl, "string",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object r = param.getResult();
                                if (!(r instanceof String)) return;
                                String body = (String) r;
                                if (body.length() > 3000) return;
                                String low = body.toLowerCase();
                                if (!low.contains("like")) return;
                                if (!low.contains("total") && !low.contains("count")) return;
                                XposedBridge.log(TAG + " [like-body] " + body);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            XposedBridge.log(TAG + " 响应体 hook 已挂");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " 抓包 hook 失败: " + t);
        }
    }

    private static Context currentApp() {
        try {
            Object at = XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass("android.app.ActivityThread", null),
                    "currentApplication");
            return at instanceof Context ? (Context) at : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static synchronized void start(final Context ctx) {
        if (sStarted) return;
        if (!TARGET.equals(ctx.getPackageName())) return;
        String proc = "";
        try {
            proc = String.valueOf(XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass("android.app.ActivityThread", null),
                    "currentProcessName"));
        } catch (Throwable ignored) {
        }
        if (proc.contains(":")) {
            XposedBridge.log(TAG + " 非主进程，跳过: " + proc);
            return;
        }
        sStarted = true;
        XposedBridge.log(TAG + " 监听启动，pkg=" + ctx.getPackageName());
        new Thread(new Runnable() {
            @Override
            public void run() {
                // 先报一次在线
                heartbeat(ctx, true);
                XposedBridge.log(TAG + " 首次读取配置: " + ConfigStore.queryRaw(ctx));
                try {
                    long r0 = ConfigStore.load(ctx).room;
                    LikeOverlay.show(ctx, r0);
                    XposedBridge.log(TAG + " 点赞数悬浮窗已显示");
                } catch (Throwable t) {
                    XposedBridge.log(TAG + " 悬浮窗启动失败: " + t);
                }
                while (true) {
                    try {
                        heartbeat(ctx, false);
                        ConfigStore.Config c = ConfigStore.load(ctx);
                        if (c.pending && c.room > 0L) {
                            if (System.currentTimeMillis() - sLastLike < 20000L) {
                                XposedBridge.log(TAG + " 距上次点赞不足 20 秒，这次跳过（防连点）");
                            } else {
                            String ck = SendAuth.cookie(ctx);
                            XposedBridge.log(TAG + " 我方请求 room=" + c.room + " click=" + c.click
                                    + " cookieLen=" + (ck == null ? 0 : ck.length())
                                    + " hasSESS=" + (ck != null && ck.contains("SESSDATA")));
                            sLastLike = System.currentTimeMillis();
                            String r = WbiLike.like(c.room, Math.max(1, c.click), ck, SendAuth.client());
                            if (r.contains("未登录") || r.contains("没有 DedeUserID")) {
                                SendAuth.invalidate();
                                String ck2 = SendAuth.cookie(ctx);
                                XposedBridge.log(TAG + " 重取 Cookie len=" + (ck2 == null ? 0 : ck2.length()));
                                if (ck2 != null && !ck2.equals(ck)) {
                                    r = WbiLike.like(c.room, Math.max(1, c.click), ck2, SendAuth.client());
                                }
                            }
                            XposedBridge.log(TAG + " 点赞 room=" + c.room + " click=" + c.click + " → " + r);
                            ConfigStore.Config back = ConfigStore.load(ctx);
                            back.result = r;
                            back.time = System.currentTimeMillis();
                            back.pending = false;
                            Bundle b = new Bundle();
                            b.putString(ConfigStore.COL_JSON, back.toJson());
                            ctx.getContentResolver().call(ConfigStore.URI, "save", null, b);
                            }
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
