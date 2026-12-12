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
    private TextView status;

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

        TextView t = tv("一行键盘", 28); t.setTextColor(Color.WHITE); ll.addView(t);
        ll.addView(tv("向 Minuum 致敬的单行输入法 · v0.2.0 英文版", 14));
        status = tv("", 15); status.setPadding(0, (int) (16 * dp), 0, (int) (8 * dp)); ll.addView(status);

        Button b1 = new Button(this); b1.setText("① 在系统设置里启用「一行键盘」");
        b1.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); } });
        ll.addView(b1);
        Button b2 = new Button(this); b2.setText("② 切换到一行键盘");
        b2.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showInputMethodPicker(); } });
        ll.addView(b2);

        EditText et = new EditText(this); et.setHint("在这里试打字"); et.setTextColor(Color.WHITE); et.setHintTextColor(0xFF777A85);
        et.setMinLines(3); ll.addView(et);

        TextView help = tv("用法\n"
                + "• 单行：随便点大概位置，靠候选猜词；第一候选会直接显示在输入框里\n"
                + "• 右滑：空格（并上屏第一候选）\n"
                + "• 左滑：删一个字母；左长滑：删整个词\n"
                + "• 长按字母条：放大，滑到想要的字母松手 = 精确输入（打生词、人名用）\n"
                + "• 上滑：展开全键盘；全键盘下滑：回到单行；单行下滑：收起键盘\n"
                + "• 候选栏左边按钮切换单行/全键；▾ 展开更多候选；⌫ 可长按连删；⏎ 回车\n"
                + "• 没在打字时，候选栏是 . , ? 快捷标点；双击空格 = 句号\n"
                + "• 密码、邮箱、网址框自动用全键盘逐字输入\n"
                + "• 你选过的词会被记住，越用越准（只存在手机本地）", 15);
        help.setPadding(0, (int) (20 * dp), 0, 0);
        ll.addView(help);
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
    }

    private TextView tv(String s, int sp) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(0xFFC9CBD3); t.setLineSpacing(0, 1.25f); return t;
    }
}
