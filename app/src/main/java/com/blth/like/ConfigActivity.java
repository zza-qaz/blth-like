package com.blth.like;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 极简 Demo 界面：房间号 + 次数 → 点赞 → 显示接口返回 */
public class ConfigActivity extends Activity {

    private EditText etRoom, etClick;
    private TextView tvResult;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0E1116);
        root.setPadding(dp(18), dp(22), dp(18), dp(18));

        root.addView(t("BLTH 点赞 Demo", 20, 0xFFE8ECF1, true));
        root.addView(t("独立实验模块：只测 wbi 签名 + likeReportV3，不影响弹幕模块", 11, 0xFF8B96A5, false));

        root.addView(t("房间号", 12, 0xFF8B96A5, false), lp(14));
        etRoom = new EditText(this);
        etRoom.setInputType(InputType.TYPE_CLASS_NUMBER);
        etRoom.setTextColor(0xFFE8ECF1);
        etRoom.setHint("例如 21669525");
        etRoom.setHintTextColor(0xFF6B7280);
        root.addView(etRoom, lp(4));

        root.addView(t("点赞次数 click_time（Demo 上限建议 1~10）", 12, 0xFF8B96A5, false), lp(14));
        etClick = new EditText(this);
        etClick.setInputType(InputType.TYPE_CLASS_NUMBER);
        etClick.setTextColor(0xFFE8ECF1);
        etClick.setText("1");
        root.addView(etClick, lp(4));

        Button like = new Button(this);
        like.setText("点赞");
        like.setAllCaps(false);
        like.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long room = parseLong(etRoom.getText().toString());
                int click = (int) Math.max(1L, Math.min(100L, parseLong(etClick.getText().toString())));
                if (room <= 0L) {
                    toast("先填房间号");
                    return;
                }
                ConfigStore.Config c = ConfigStore.loadLocal(ConfigActivity.this);
                c.room = room;
                c.click = click;
                c.seq = c.seq + 1;
                c.pending = true;
                c.result = "等待模块响应…";
                ConfigStore.saveLocal(ConfigActivity.this, c);
                tvResult.setText("已下发 seq=" + c.seq + "，等待 B站 进程执行");
                poll();
            }
        });
        root.addView(like, lp(16));

        tvResult = t("结果会显示在这里", 12, 0xFF93C5FD, false);
        root.addView(tvResult, lp(14));

        Button cap = new Button(this);
        cap.setText("读取抓包（先去 B站 里手动点一次赞）");
        cap.setAllCaps(false);
        cap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tvResult.setText("抓包内容：\n" + ConfigStore.readLog(ConfigActivity.this));
            }
        });
        root.addView(cap, lp(20));

        root.addView(t("使用前提：B站 App 里已登录、LSPosed 已启用本模块并勾选 B站、B站 已重启", 10, 0xFF6B7280, false), lp(20));

        setContentView(root);
    }

    private void poll() {
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                ConfigStore.Config c = ConfigStore.loadLocal(ConfigActivity.this);
                long now = System.currentTimeMillis();
                boolean online = c.alive > 0 && now - c.alive < 90000L;
                String head = online ? "模块在线（B站 进程已注入）" : "模块未响应（B站 进程没注入或没重启）";
                if (c.pending) {
                    tvResult.setText(head + "\n等待点赞结果…");
                } else if (c.result != null && !c.result.startsWith("等待")) {
                    tvResult.setText(head + "\n" + c.result);
                } else {
                    tvResult.setText(head + "\n还没有结果");
                }
            }
        }, 2500);
    }

    private long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable t) {
            return 0L;
        }
    }

    private TextView t(String s, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return v;
    }

    private LinearLayout.LayoutParams lp(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(top);
        return p;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
