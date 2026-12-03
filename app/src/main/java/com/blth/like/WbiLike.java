package com.blth.like;

import org.json.JSONObject;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** B站 直播间点赞：wbi 签名 + likeReportV3 */
public final class WbiLike {

    private static final int[] TAB = new int[]{
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    };

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/131.0.0.0 Mobile Safari/537.36";

    private static String sMixin = null;
    private static long sMixinAt = 0L;
    private static long sUid = 0L;

    private WbiLike() {
    }

    /**
     * 按真机抓到的原始请求复刻：
     * POST .../like/likeReportV3?room_id=&anchor_id=&uid=&click_time=
     * 查询串里没有 w_rid / wts / csrf / web_location，body 为空，身份靠 Cookie。
     */
    public static String like(long room, int clickTime, String cookie) {
        return like(room, clickTime, cookie, null);
    }

    /**
     * 优先用 B站 自己的 OkHttpClient 发请求：Buvid / fp / x-bili-ticket / Cookie
     * 这些风控头由它自己的拦截器自动补齐，不用我们维护，也就不会过期。
     */
    public static String like(long room, int clickTime, String cookie, Object client) {
        try {
            if (cookie == null || cookie.isEmpty()) return "没有登录 Cookie";
            de.robv.android.xposed.XposedBridge.log("BLTHLIKE [cookie] 键名: " + keyNames(cookie));
            // uid 直接取 Cookie 里的 DedeUserID，不依赖 nav（nav 会时不时返回 -101）
            long uid = 0L;
            for (String part : cookie.split(";")) {
                String s = part.trim();
                if (s.startsWith("DedeUserID=")) {
                    try {
                        uid = Long.parseLong(s.substring("DedeUserID=".length()).trim());
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (uid <= 0L) {
                try {
                    String nav = get("https://api.bilibili.com/x/web-interface/nav", cookie);
                    org.json.JSONObject no = new org.json.JSONObject(nav);
                    JSONObject nd = no.optJSONObject("data");
                    if (nd != null) uid = nd.optLong("mid", 0L);
                    de.robv.android.xposed.XposedBridge.log("BLTHLIKE [nav] code=" + no.optInt("code")
                            + " mid=" + uid + " body=" + cut(nav));
                } catch (Throwable ignored) {
                }
            }
            if (roomInit(room, cookie) <= 0L) return "房间号不存在（" + room + "），请检查房号";
            long anchor = anchorId(room, cookie);
            if (anchor <= 0L) return "房间存在，但拿不到主播 UID（anchor_id）";
            if (uid <= 0L) return "Cookie 里没有 DedeUserID，也拿不到自己的 UID（uid）";

            String url = "https://api.live.bilibili.com/xlive/app-ucenter/v1/like_info_v3/like/likeReportV3"
                    + "?room_id=" + room
                    + "&anchor_id=" + anchor
                    + "&uid=" + uid
                    + "&click_time=" + Math.max(1, clickTime);
            long before = probeLikes(client, room);
            String viaApp = client == null ? null : viaAppClient(client, url);
            try {
                Thread.sleep(1600L);
            } catch (InterruptedException ignored) {
            }
            long after = probeLikes(client, room);
            String delta = before < 0L || after < 0L ? "（点赞数读不到）"
                    : ("（服务器点赞数 " + before + " → " + after + "，+" + (after - before) + "）");
            if (viaApp != null) return viaApp + " [用B站自己的客户端] " + delta + " | anchor=" + anchor + " uid=" + uid;
            XposedBridge.log("BLTHLIKE 客户端发送不可用，退回手搓 HTTP");
            OkHttpBridge.Result r = OkHttpBridge.post(url, cookie);
            if (r == null) return "请求失败（网络/异常）";
            return "HTTP " + r.code + " " + r.body + " [手搓] " + delta + " | anchor=" + anchor + " uid=" + uid;
        } catch (Throwable t) {
            return "失败 " + t;
        }
    }

    private static String cookieValue(String ck, String key) {
        for (String part : ck.split(";")) {
            String s = part.trim();
            if (s.startsWith(key + "=")) return s.substring(key.length() + 1);
        }
        return "";
    }

    private static synchronized void ensureKeys(String cookie) {
        long now = System.currentTimeMillis();
        if (sMixin != null && now - sMixinAt < 3600000L) return;
        try {
            String nav = get("https://api.bilibili.com/x/web-interface/nav", cookie);
            JSONObject o = new JSONObject(nav);
            JSONObject d = o.optJSONObject("data");
            if (d == null) return;
            sUid = d.optLong("mid", 0L);
            JSONObject wbi = d.optJSONObject("wbi_img");
            if (wbi == null) return;
            String img = keyOf(wbi.optString("img_url"));
            String sub = keyOf(wbi.optString("sub_url"));
            String raw = img + sub;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < TAB.length && TAB[i] < raw.length(); i++) sb.append(raw.charAt(TAB[i]));
            sMixin = sb.substring(0, Math.min(32, sb.length()));
            sMixinAt = now;
        } catch (Throwable ignore) {
        }
    }

    private static String keyOf(String url) {
        if (url == null) return "";
        int slash = url.lastIndexOf('/');
        String name = slash >= 0 ? url.substring(slash + 1) : url;
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** 查这个直播间当前的点赞数（服务器端），用来验证到底记没记账 */
    private static final StringBuilder PROBE_LOG = new StringBuilder();

    /** 给 App 用：查一次点赞数并把接口原始响应也带回去 */
    public static String probeReport(Object client, long room) {
        PROBE_LOG.setLength(0);
        long v = probeLikes(client, room);
        String head = v < 0L ? "读不到直播间点赞数" : ("直播间点赞数 " + v);
        return head + "\n" + PROBE_LOG.toString();
    }

    private static long probeLikes(Object client, long room) {
        if (client == null) return -1L;
        String[] urls = new String[]{
                "https://api.live.bilibili.com/xlive/app-ucenter/v1/like_info_v3/like/likeInfo?room_id=" + room,
                "https://api.live.bilibili.com/xlive/web-interface/v1/like_info_v3/like/likeInfo?room_id=" + room,
                "https://api.live.bilibili.com/xlive/app-room/v1/index/getInfoByRoom?room_id=" + room,
                "https://api.live.bilibili.com/xlive/web-room/v1/index/getInfoByRoom?room_id=" + room
        };
        for (String u : urls) {
            String body = getWithTemplate(client, u);
            if (body == null) continue;
            try {
                JSONObject o = new JSONObject(body);
                if (o.optInt("code", -1) != 0) continue;
                JSONObject d = o.optJSONObject("data");
                if (d == null) continue;
                String[] keys = new String[]{"total_likes", "like_total", "total_like", "likes", "count"};
                for (String k : keys) {
                    if (d.has(k)) return d.optLong(k, -1L);
                }
            } catch (Throwable ignored) {
            }
        }
        return -1L;
    }

    private static String getWithTemplate(Object client, String url) {
        Object tpl = SendAuth.template();
        try {
            Object b = tpl != null ? XposedHelpers.callMethod(tpl, "newBuilder")
                    : XposedHelpers.newInstance(XposedHelpers.findClass("okhttp3.Request$Builder", client.getClass().getClassLoader()));
            XposedHelpers.callMethod(b, "url", url);
            try {
                XposedHelpers.callMethod(b, "get");
            } catch (Throwable ignored) {
            }
            Object req = XposedHelpers.callMethod(b, "build");
            Object call = XposedHelpers.callMethod(client, "newCall", req);
            Object resp = XposedHelpers.callMethod(call, "execute");
            Object rb = XposedHelpers.callMethod(resp, "body");
            String txt = rb == null ? null : String.valueOf(XposedHelpers.callMethod(rb, "string"));
            XposedHelpers.callMethod(resp, "close");
            XposedBridge.log("BLTHLIKE [count] " + url + " → " + cut(txt));
            if (PROBE_LOG.length() < 1800) {
                PROBE_LOG.append(url.replace("https://api.live.bilibili.com", "")).append(" → ").append(cut(txt)).append('\n');
            }
            return txt;
        } catch (Throwable t) {
            XposedBridge.log("BLTHLIKE [count] 查询失败 " + url + " → " + t);
            return null;
        }
    }

    private static String viaAppClient(Object client, String url) {
        Object tpl = SendAuth.template();
        if (tpl != null) {
            try {
                Object b = XposedHelpers.callMethod(tpl, "newBuilder");
                Object req = XposedHelpers.callMethod(b, "url", url);
                req = XposedHelpers.callMethod(req, "build");
                Object call = XposedHelpers.callMethod(client, "newCall", req);
                Object resp = XposedHelpers.callMethod(call, "execute");
                int code = (Integer) XposedHelpers.callMethod(resp, "code");
                Object rb = XposedHelpers.callMethod(resp, "body");
                String txt = rb == null ? "" : String.valueOf(XposedHelpers.callMethod(rb, "string"));
                XposedHelpers.callMethod(resp, "close");
                XposedBridge.log("BLTHLIKE 模板发送 code=" + code + " body=" + cut(txt));
                return "HTTP " + code + " " + txt + " [复用B站请求头]";
            } catch (Throwable t) {
                XposedBridge.log("BLTHLIKE 模板发送失败: " + t);
            }
        }
        try {
            ClassLoader cl = client.getClass().getClassLoader();
            Class<?> rb = XposedHelpers.findClass("okhttp3.Request$Builder", cl);
            Object b = XposedHelpers.newInstance(rb);
            XposedHelpers.callMethod(b, "url", url);
            Object body = emptyBody(cl);
            XposedHelpers.callMethod(b, "post", body);
            Object req = XposedHelpers.callMethod(b, "build");
            Object call = XposedHelpers.callMethod(client, "newCall", req);
            Object resp = XposedHelpers.callMethod(call, "execute");
            int code = (Integer) XposedHelpers.callMethod(resp, "code");
            Object rb2 = XposedHelpers.callMethod(resp, "body");
            String txt = rb2 == null ? "" : String.valueOf(XposedHelpers.callMethod(rb2, "string"));
            XposedHelpers.callMethod(resp, "close");
            XposedBridge.log("BLTHLIKE 客户端裸发 code=" + code + " body=" + cut(txt));
            return "HTTP " + code + " " + txt + " [裸发,还没拿到B站请求模板]";
        } catch (Throwable t) {
            XposedBridge.log("BLTHLIKE 客户端发送失败: " + t);
            return null;
        }
    }

    private static Object emptyBody(ClassLoader cl) {
        try {
            Class<?> mt = XposedHelpers.findClass("okhttp3.MediaType", cl);
            Object media = XposedHelpers.callStaticMethod(mt, "parse",
                    "application/x-www-form-urlencoded");
            Class<?> rq = XposedHelpers.findClass("okhttp3.RequestBody", cl);
            try {
                return XposedHelpers.callStaticMethod(rq, "create", media, "");
            } catch (Throwable t1) {
                return XposedHelpers.callStaticMethod(rq, "create", "", media);
            }
        } catch (Throwable t) {
            XposedBridge.log("BLTHLIKE 构造空 body 失败: " + t);
            return null;
        }
    }

    private static String cut(String s) {
        if (s == null) return "null";
        return s.length() > 300 ? s.substring(0, 300) : s;
    }

    private static String keyNames(String ck) {
        if (ck == null) return "null";
        StringBuilder sb = new StringBuilder();
        for (String part : ck.split(";")) {
            String s = part.trim();
            int eq = s.indexOf('=');
            if (eq <= 0) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(s.substring(0, eq));
        }
        return sb.toString();
    }

    /** 房间是否真实存在：room_init 返回 60004 即不存在 */
    private static long roomInit(long room, String cookie) {
        try {
            String body = get("https://api.live.bilibili.com/room/v1/Room/room_init?id=" + room, cookie);
            de.robv.android.xposed.XposedBridge.log("BLTHLIKE [room] " + cut(body));
            JSONObject o = new JSONObject(body);
            if (o.optInt("code", -1) != 0) return 0L;
            JSONObject d = o.optJSONObject("data");
            return d == null ? 0L : d.optLong("room_id", room);
        } catch (Throwable t) {
            de.robv.android.xposed.XposedBridge.log("BLTHLIKE [room] 异常 " + t);
            return 0L;
        }
    }

    private static long anchorId(long room, String cookie) {
        long v = tryAnchor("https://api.live.bilibili.com/live_user/v1/UserInfo/get_anchor_in_room?roomid=" + room, cookie);
        if (v > 0L) return v;
        return tryAnchor("https://api.live.bilibili.com/room/v1/Room/get_info?room_id=" + room, cookie);
    }

    private static long tryAnchor(String url, String cookie) {
        try {
            String body = get(url, cookie);
            de.robv.android.xposed.XposedBridge.log("BLTHLIKE [anchor] " + url + " → " + cut(body));
            JSONObject o = new JSONObject(body);
            JSONObject d = o.optJSONObject("data");
            if (d == null) return 0L;
            JSONObject i2 = d.optJSONObject("info");
            if (i2 != null) {
                long u = i2.optLong("uid", 0L);
                if (u > 0L) return u;
            }
            return d.optLong("uid", 0L);
        } catch (Throwable t) {
            de.robv.android.xposed.XposedBridge.log("BLTHLIKE [anchor] 异常 " + url + " → " + t);
            return 0L;
        }
    }

    private static String sign(Map<String, String> params) throws Throwable {
        params.put("wts", String.valueOf(System.currentTimeMillis() / 1000L));
        List<String> keys = new ArrayList<String>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            String v = params.get(k);
            if (v == null) continue;
            v = v.replace("!", "").replace("'", "").replace("(", "")
                    .replace(")", "").replace("*", "");
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(k, "UTF-8")).append('=')
                    .append(URLEncoder.encode(v, "UTF-8"));
        }
        String w = md5(sb.toString() + sMixin);
        return sb.toString() + "&w_rid=" + w;
    }

    private static String md5(String s) throws Throwable {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] b = md.digest(s.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static String get(String url, String cookie) throws Throwable {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("GET");
            c.setConnectTimeout(12000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Cookie", cookie);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", "https://live.bilibili.com/");
            return read(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    private static String post(String url, String cookie) throws Throwable {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(12000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Cookie", cookie);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", "https://live.bilibili.com/");
            c.setRequestProperty("Content-Length", "0");
            OutputStream os = c.getOutputStream();
            os.write(new byte[0]);
            os.flush();
            os.close();
            return read(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws Throwable {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }
}
