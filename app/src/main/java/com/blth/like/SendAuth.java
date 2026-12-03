package com.blth.like;

import android.content.Context;
import android.webkit.CookieManager;

import java.io.File;
import java.io.FileInputStream;
import java.util.regex.Matcher;
import java.util.List;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 发送凭证：只用「当前手机 B站 已登录账号」自己的 Cookie。
 * 不再使用写死的 access_key，避免任何设备都能拿别人的账号发弹幕。
 */
public final class SendAuth {

    private static final Pattern SESS = Pattern.compile("SESSDATA=([^;\\s\"'<>]+)");
    private static final Pattern JCT = Pattern.compile("bili_jct=([^;\\s\"'<>]+)");

    private static String sCookie = null;
    private static long sStamp = 0L;
    private static Object sClient = null;

    public static void setClient(Object c) {
        sClient = c;
    }

    public static Object client() {
        return sClient;
    }

    /** B站 自己点过赞的那条请求（带头），拿来当模板复用 */
    private static Object sTemplate = null;

    public static void setTemplate(Object req) {
        sTemplate = req;
    }

    public static Object template() {
        return sTemplate;
    }

    private SendAuth() {
    }

    /**
     * 直接从 B站 App 自己的 OkHttp CookieJar 里读登录态——用的是 App 里当前登录的账号，
     * 和本模块的网页版无关。
     */
    public static String fromClient(Object client, ClassLoader cl) {
        try {
            Object jar = XposedHelpers.getObjectField(client, "cookieJar");
            if (jar == null) {
                XposedBridge.log("BLTHLIKE [cookie] 路径1 cookieJar=null");
                return "";
            }
            XposedBridge.log("BLTHLIKE [cookie] 路径1 jar=" + jar.getClass().getName());
            Class<?> hu = XposedHelpers.findClass("okhttp3.HttpUrl", cl);
            String[] urls = new String[]{"https://api.bilibili.com/", "https://www.bilibili.com/"};
            for (String u : urls) {
                Object url = XposedHelpers.callStaticMethod(hu, "parse", u);
                Object r = XposedHelpers.callMethod(jar, "loadForRequest", url);
                if (!(r instanceof List)) continue;
                StringBuilder sb = new StringBuilder();
                for (Object ck : (List<?>) r) {
                    if (ck == null) continue;
                    String name = String.valueOf(XposedHelpers.callMethod(ck, "name"));
                    String val = String.valueOf(XposedHelpers.callMethod(ck, "value"));
                    if (sb.length() > 0) sb.append("; ");
                    sb.append(name).append('=').append(val);
                }
                if (hasSession(sb.toString())) return sb.toString();
            }
        } catch (Throwable t) {
            XposedBridge.log("BLTHLIKE [cookie] 路径1 失败: " + t);
        }
        return "";
    }

    public static synchronized String cookie(Context c) {
        long now = System.currentTimeMillis();
        if (sCookie != null && !sCookie.contains("SESSDATA=deleted")
                && now - sStamp < 120000L) {
            return sCookie;
        }
        String ck = "";
        if (sClient != null) {
            ck = fromClient(sClient, sClient.getClass().getClassLoader());
            XposedBridge.log("BLTHLIKE [cookie] 路径1 结果 len=" + ck.length() + " hasSESS=" + hasSession(ck));
        } else {
            XposedBridge.log("BLTHLIKE [cookie] 路径1 跳过：还没抓到 OkHttpClient");
        }
        if (!hasSession(ck)) {
            String ckm = fromCookieManager();
            XposedBridge.log("BLTHLIKE [cookie] 路径2 结果 len=" + ckm.length() + " hasSESS=" + hasSession(ckm));
            ck = ckm;
        }
        if (!hasSession(ck)) {
            String pf = fromPrefs(c);
            XposedBridge.log("BLTHLIKE [cookie] 路径3 结果 len=" + pf.length() + " hasSESS=" + hasSession(pf));
            ck = pf;
        }
        if (!hasSession(ck)) ck = null;
        sCookie = ck;
        sStamp = now;
        return ck;
    }

    public static synchronized void invalidate() {
        sCookie = null;
        sStamp = 0L;
    }

    public static String sess(String ck) {
        return pick(SESS, ck);
    }

    public static String jct(String ck) {
        return pick(JCT, ck);
    }

    private static String pick(Pattern p, String s) {
        if (s == null) return "";
        Matcher m = p.matcher(s);
        return m.find() ? m.group(1) : "";
    }

    private static boolean hasSession(String ck) {
        return ck != null && ck.contains("SESSDATA=") && !ck.contains("SESSDATA=deleted");
    }

    private static String fromCookieManager() {
        try {
            CookieManager cm = CookieManager.getInstance();
            StringBuilder sb = new StringBuilder();
            String[] hosts = new String[]{
                    "https://api.bilibili.com", "https://www.bilibili.com",
                    "https://live.bilibili.com", "https://passport.bilibili.com",
                    "https://api.live.bilibili.com"
            };
            for (String h : hosts) {
                String v = cm.getCookie(h);
                if (v == null || v.isEmpty()) continue;
                if (sb.length() > 0) sb.append("; ");
                sb.append(v);
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** B站 App 自己的登录态常落在 shared_prefs 里，扫一遍兜底 */
    private static String fromPrefs(Context c) {
        try {
            File dir = new File(c.getApplicationInfo().dataDir, "shared_prefs");
            File[] fs = dir.listFiles();
            if (fs == null) return "";
            XposedBridge.log("BLTHLIKE [cookie] 路径3 prefs 文件数=" + fs.length);
            for (File f : fs) {
                if (f == null || !f.getName().endsWith(".xml")) continue;
                XposedBridge.log("BLTHLIKE [cookie] 路径3 文件=" + f.getName());
                String body = read(f);
                if (body == null) continue;
                if (body.contains("SESSDATA")) {
                    String s = pick(SESS, body);
                    String j = pick(JCT, body);
                    if (!s.isEmpty()) return "SESSDATA=" + s + "; bili_jct=" + j;
                }
            }
        } catch (Throwable t) {
            // ignore
        }
        return "";
    }

    private static String read(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 512 * 1024L)];
            int n = in.read(b);
            in.close();
            return n > 0 ? new String(b, 0, n, "UTF-8") : "";
        } catch (Throwable t) {
            return null;
        }
    }
}
