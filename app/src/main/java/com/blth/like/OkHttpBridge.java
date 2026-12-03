package com.blth.like;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 极简 HTTP：和 B站 App 同进程，Cookie 用 App 自己的登录态 */
public final class OkHttpBridge {

    private static final String UA =
            "Mozilla/5.0 BiliDroid/7.80.0 (bbcallen@gmail.com)";

    public static class Result {
        public int code;
        public String body;
    }

    private OkHttpBridge() {
    }

    public static Result post(String url, String cookie) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            try {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(12000);
                c.setReadTimeout(12000);
                c.setRequestProperty("Cookie", cookie);
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Referer", "https://live.bilibili.com/");
                c.setRequestProperty("Origin", "https://live.bilibili.com");
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                OutputStream os = c.getOutputStream();
                os.write(new byte[0]);
                os.flush();
                os.close();
                Result r = new Result();
                r.code = c.getResponseCode();
                InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
                r.body = read(in);
                return r;
            } finally {
                c.disconnect();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static String read(InputStream in) {
        try {
            if (in == null) return "";
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            String s = new String(bo.toByteArray(), "UTF-8");
            return s.length() > 400 ? s.substring(0, 400) : s;
        } catch (Throwable t) {
            return "";
        }
    }
}
