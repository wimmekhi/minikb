package com.wim.onerow;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class SetupActivity extends Activity {
    private TextView status, diag, updStatus;
    private Updater updater;

    private String verName() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; } }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); String r = Updater.handleStatus(this, i); if (r != null && updStatus != null) updStatus.setText(r); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        float dp = getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF17181C);
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * dp);
        ll.setPadding(pad, (int) (48 * dp), pad, pad);
        sv.addView(ll);

        TextView t = tv("minikb", 28); t.setTextColor(Color.WHITE); ll.addView(t);
        ll.addView(tv("向 Minuum 致敬的单行输入法 · v" + verName() + " · 中文拼音 + 英文", 14));
        status = tv("", 15); status.setPadding(0, (int) (16 * dp), 0, (int) (8 * dp)); ll.addView(status);

        Button bu = new Button(this); bu.setText("检查更新");
        updStatus = tv("", 13);
        final Updater up = new Updater(this, new Updater.UI() {
            public void status(String s) { updStatus.setText(s); }
            public void found(final org.json.JSONObject info, String notes) {
                new android.app.AlertDialog.Builder(SetupActivity.this).setTitle("新版 " + info.optString("versionName"))
                        .setMessage(notes).setPositiveButton("下载安装", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int w) { updater.downloadAndInstall(info); } })
                        .setNegativeButton("以后", null).show();
            }
        });
        updater = up;
        bu.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { up.check(); } });

        Button b1 = new Button(this); b1.setText("① 在系统设置里启用「一行键盘」");
        b1.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); } });
        ll.addView(b1);
        Button b2 = new Button(this); b2.setText("② 切换到一行键盘");
        b2.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showInputMethodPicker(); } });
        ll.addView(b2);
        ll.addView(bu); ll.addView(updStatus);

        EditText et = new EditText(this); et.setHint("在这里试打字"); et.setTextColor(Color.WHITE); et.setHintTextColor(0xFF777A85);
        et.setMinLines(3); ll.addView(et);

        TextView help = tv("用法\n"
                + "• 候选栏最左「中/英」切换中文拼音和英文；中文下照样模糊点，整句拼音会自动切词，点候选可以一个词一个词上屏\n"
                + "• 中文模式：右滑/空格 = 上屏第一候选；回车 = 上屏原字母；展开区第一个是英文词，中英混输用\n"
                + "• 单行：随便点大概位置，靠候选猜词；第一候选会直接显示在输入框里\n"
                + "• 右滑：空格（并上屏第一候选）\n"
                + "• 左滑：删一个字母；左长滑：删整个词\n"
                + "• 长按字母条：放大，滑到想要的字母松手 = 精确输入（打生词、人名用）\n"
                + "• 上滑：展开全键盘；全键盘下滑：回到单行；单行下滑：收起键盘\n"
                + "• 候选栏左边按钮切换单行/全键；▾ 展开更多候选；⌫ 可长按连删；⏎ 回车\n"
                + "• 没在打字时，候选栏是 . , ? 快捷标点；双击空格 = 句号\n"
                + "• 密码、数字框自动逐字输入；网址/邮箱框按键原样排第一候选\n"
                + "• 你选过的词会被记住，越用越准（只存在手机本地）", 15);
        help.setPadding(0, (int) (20 * dp), 0, 0);
        ll.addView(help);

        TextView dt = tv("诊断（候选有问题时，打几个字后回到这里，点「复制诊断」发给 Hark）", 15);
        dt.setPadding(0, (int) (24 * dp), 0, (int) (6 * dp)); ll.addView(dt);
        Button bc = new Button(this); bc.setText("复制诊断");
        bc.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            String s = diag.getText().toString();
            ((android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("onerow", s));
            android.widget.Toast.makeText(SetupActivity.this, "已复制", android.widget.Toast.LENGTH_SHORT).show();
        } });
        ll.addView(bc);
        diag = tv("", 11); diag.setTextIsSelectable(true); ll.addView(diag);
        setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); refresh(); }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) refresh(); }

    private void refresh() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        boolean enabled = false;
        for (InputMethodInfo i : imm.getEnabledInputMethodList()) if (i.getPackageName().equals(getPackageName())) enabled = true;
        String cur = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean active = cur != null && cur.startsWith(getPackageName());
        status.setText(active ? "✅ 已启用并正在使用" : enabled ? "已启用，还没切换过来 → 点 ②" : "还没启用 → 点 ①");
        status.setTextColor(active ? 0xFF6FD08C : 0xFFFFC66D);
        StringBuilder sb = new StringBuilder();
        sb.append("Android ").append(android.os.Build.VERSION.RELEASE).append(" / ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL).append('\n');
        try {
            long t0 = System.currentTimeMillis();
            com.wim.onerow.engine.Decoder d = new com.wim.onerow.engine.Decoder();
            d.load(getAssets().open("en_dict.txt"));
            java.util.List<com.wim.onerow.engine.Decoder.Tap> taps = new java.util.ArrayList<>();
            for (char ch : "hello".toCharArray()) taps.add(new com.wim.onerow.engine.Decoder.Tap(com.wim.onerow.engine.Decoder.keyPos(0, ch)[0] + 0.6f, 0));
            sb.append("自检：词库 ").append(d.size()).append(" 词，").append(System.currentTimeMillis() - t0).append("ms；hello 偏移解码 → ").append(d.decode(0, taps, 3)).append('\n');
        } catch (Throwable e) { sb.append("自检失败：").append(e).append('\n'); }
        java.io.File f = new java.io.File(getFilesDir(), "debug.log");
        sb.append("—— 键盘日志 ——\n");
        if (f.exists()) {
            try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(f))) { String l; while ((l = br.readLine()) != null) sb.append(l).append('\n'); }
            catch (Exception e) { sb.append(e).append('\n'); }
        } else sb.append("（还没有日志：键盘还没被调起过）\n");
        diag.setText(sb.toString());
    }

    private TextView tv(String s, int sp) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(0xFFC9CBD3); t.setLineSpacing(0, 1.25f); return t;
    }
}
