package com.blth.like;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.robv.android.xposed.XposedBridge;

/**
 * 直播间点赞数悬浮窗：只干一件事——显示服务器上的真实点赞数。
 * 可拖动、字号放大，不碰点赞逻辑。
 */
public final class LikeOverlay {

    private static LikeOverlay sInst;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private Context ctx;
    private WindowManager wm;
    private LinearLayout panel;
    private TextView tvRoom;
    private TextView tvCount;
    private TextView tvInfo;
    private WindowManager.LayoutParams lp;
    private long room = 0L;
    private String lastReport = "";
    private Runnable ticker;

    public static synchronized void show(Context c, long roomId) {
        if (sInst != null) {
            sInst.setRoom(roomId);
            return;
        }
        final LikeOverlay inst = new LikeOverlay();
        inst.ctx = c;
        inst.room = roomId;
        sInst = inst;
        UI.post(new Runnable() {
            @Override
            public void run() {
                try {
                    inst.build();
                    inst.startTicker();
                    XposedBridge.log("BLTHLIKE 悬浮窗 addView 成功");
                } catch (Throwable t) {
                    XposedBridge.log("BLTHLIKE 悬浮窗失败: " + t);
                    sInst = null;
                }
            }
        });
    }

    public static synchronized void setRoomIfShown(long roomId) {
        if (sInst != null) sInst.setRoom(roomId);
    }

    private void setRoom(long roomId) {
        room = roomId;
        if (tvRoom != null) tvRoom.setText("房间 " + room);
    }

    private int dp(float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void build() {
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF010141A);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x40FFFFFF);
        panel.setBackground(bg);
        panel.setPadding(dp(16), dp(12), dp(16), dp(14));

        final LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        tvRoom = new TextView(ctx);
        tvRoom.setText("房间 " + room);
        tvRoom.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvRoom.setTextColor(0xFF9AA4B2);
        head.addView(tvRoom, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView min = new TextView(ctx);
        min.setText("－");
        min.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        min.setTextColor(0xFF9AA4B2);
        min.setPadding(dp(12), 0, dp(6), 0);
        min.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleCollapse();
            }
        });
        head.addView(min);

        TextView close = new TextView(ctx);
        close.setText("×");
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        close.setTextColor(0xFF9AA4B2);
        close.setPadding(dp(6), 0, dp(2), 0);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });
        head.addView(close);
        panel.addView(head);

        tvCount = new TextView(ctx);
        tvCount.setText("—");
        tvCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        tvCount.setTextColor(Color.WHITE);
        tvCount.setPadding(0, dp(4), 0, 0);
        panel.addView(tvCount);

        tvInfo = new TextView(ctx);
        tvInfo.setText("读点赞数中…");
        tvInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvInfo.setTextColor(0xFF93C5FD);
        tvInfo.setPadding(0, dp(2), 0, dp(6));
        panel.addView(tvInfo);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);

        Button refresh = new Button(ctx);
        refresh.setText("刷新");
        refresh.setAllCaps(false);
        refresh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshLater();
            }
        });
        row.addView(refresh, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button detail = new Button(ctx);
        detail.setText("详情");
        detail.setAllCaps(false);
        detail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        detail.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (tvInfo != null) tvInfo.setText(lastReport);
            }
        });
        row.addView(detail, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        panel.addView(row);

        lp = new WindowManager.LayoutParams(
                dp(270), ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(10);
        lp.y = dp(100);
        wm.addView(panel, lp);

        head.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        lp.x = (int) (startX + (e.getRawX() - downX));
                        lp.y = (int) (startY + (e.getRawY() - downY));
                        try {
                            wm.updateViewLayout(panel, lp);
                        } catch (Throwable ignored) {
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        refreshLater();
    }

    private void toggleCollapse() {
        boolean show = tvCount.getVisibility() != View.VISIBLE;
        tvCount.setVisibility(show ? View.VISIBLE : View.GONE);
        tvInfo.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void hide() {
        try {
            stopTicker();
            if (wm != null && panel != null) wm.removeView(panel);
        } catch (Throwable ignored) {
        }
        sInst = null;
    }

    private void startTicker() {
        ticker = new Runnable() {
            @Override
            public void run() {
                refreshLater();
            }
        };
        UI.postDelayed(ticker, 1200L);
    }

    private void stopTicker() {
        if (ticker != null) UI.removeCallbacks(ticker);
    }

    private void refreshLater() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String r = WbiLike.probeReport(SendAuth.client(), room);
                lastReport = r;
                UI.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tvCount == null) return;
                        String first = r.split("\n")[0];
                        boolean ok = first.startsWith("直播间点赞数");
                        tvCount.setText(ok ? first.replace("直播间点赞数 ", "") : "读不到");
                        tvCount.setTextColor(ok ? Color.WHITE : 0xFFFF8A80);
                        tvInfo.setText(ok ? "服务器真实点赞数，每 4 秒刷新" : "点“详情”看接口返回");
                        if (ticker != null) {
                            UI.removeCallbacks(ticker);
                            UI.postDelayed(ticker, 4000L);
                        }
                    }
                });
            }
        }).start();
    }
}
