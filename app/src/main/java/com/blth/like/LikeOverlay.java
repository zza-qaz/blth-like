package com.blth.like;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.robv.android.xposed.XposedBridge;

/**
 * 直播间点赞数悬浮窗：显示服务器上的真实点赞数，点赞后自动对比前后差值。
 * 只画个小面板，不改 B站 任何界面。
 */
public final class LikeOverlay {

    private static LikeOverlay sInst;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private Context ctx;
    private WindowManager wm;
    private LinearLayout panel;
    private TextView tvRoom;
    private TextView tvCount;
    private TextView tvDelta;
    private Button btnLike;
    private boolean collapsed = false;
    private long room = 0L;
    private long lastCount = -1L;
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
        // addView 必须在有 Looper 的线程（主线程）上跑，模块的监听线程没有 Looper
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

    private void build() {
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE610141A);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), 0x33FFFFFF);
        panel.setBackground(bg);
        panel.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        tvRoom = new TextView(ctx);
        tvRoom.setText("房间 " + room);
        tvRoom.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvRoom.setTextColor(0xFF9AA4B2);
        head.addView(tvRoom, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView min = new TextView(ctx);
        min.setText("－");
        min.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        min.setTextColor(0xFF8FA0B5);
        min.setPadding(dp(10), 0, dp(4), 0);
        min.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                collapsed = !collapsed;
                tvRoom.setVisibility(collapsed ? View.GONE : View.VISIBLE);
                tvCount.setVisibility(collapsed ? View.GONE : View.VISIBLE);
                tvDelta.setVisibility(collapsed ? View.GONE : View.VISIBLE);
                btnLike.setVisibility(collapsed ? View.GONE : View.VISIBLE);
            }
        });
        head.addView(min);

        TextView close = new TextView(ctx);
        close.setText("×");
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        close.setTextColor(0xFF8FA0B5);
        close.setPadding(dp(4), 0, dp(2), 0);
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
        tvCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        tvCount.setTextColor(0xFFE8ECF1);
        tvCount.setPadding(0, dp(6), 0, 0);
        panel.addView(tvCount);

        tvDelta = new TextView(ctx);
        tvDelta.setText("点一次看涨不涨");
        tvDelta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvDelta.setTextColor(0xFF93C5FD);
        panel.addView(tvDelta);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);

        Button refresh = new Button(ctx);
        refresh.setText("刷新");
        refresh.setAllCaps(false);
        refresh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshLater();
            }
        });
        row.addView(refresh, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnLike = new Button(ctx);
        btnLike.setText("详情");
        btnLike.setAllCaps(false);
        btnLike.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btnLike.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (tvDelta != null) tvDelta.setText(lastReport);
            }
        });
        row.addView(btnLike, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        panel.addView(row);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(190), ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(8);
        lp.y = dp(90);
        wm.addView(panel, lp);
        refreshLater();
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
        UI.postDelayed(ticker, 1500L);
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
                        tvCount.setText(first.startsWith("直播间点赞数") ? first.replace("直播间点赞数 ", "") : "读不到");
                        if (!collapsed) {
                            UI.removeCallbacks(ticker);
                            UI.postDelayed(ticker, 4000L);
                        }
                    }
                });
            }
        }).start();
    }

    private void doLike() {
        if (room <= 0L) return;
        tvDelta.setText("正在点赞…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                long before = -1L;
                String b = WbiLike.probeReport(SendAuth.client(), room);
                try {
                    before = Long.parseLong(b.split("\n")[0].replace("直播间点赞数 ", ""));
                } catch (Throwable ignored) {
                }
                String res = WbiLike.like(room, 1, SendAuth.cookie(ctx), SendAuth.client());
                try {
                    Thread.sleep(1600L);
                } catch (InterruptedException ignored) {
                }
                String a = WbiLike.probeReport(SendAuth.client(), room);
                long after = -1L;
                try {
                    after = Long.parseLong(a.split("\n")[0].replace("直播间点赞数 ", ""));
                } catch (Throwable ignored) {
                }
                final long bf = before;
                final long af = after;
                final String msg;
                if (bf < 0L || af < 0L) msg = "点赞数读不到\n" + res;
                else msg = bf + " → " + af + "（+" + (af - bf) + "）\n" + res;
                UI.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tvDelta != null) tvDelta.setText(msg);
                        if (tvCount != null && af >= 0L) tvCount.setText(String.valueOf(af));
                    }
                });
            }
        }).start();
    }
}
