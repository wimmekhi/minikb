package com.wim.onerow;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** 从 GitHub（wimmekhi/minikb）检查并安装新版；GitHub 不通时走 jsDelivr 镜像。 */
public class Updater {
    public interface UI { void status(String s); void found(JSONObject info, String notes); }

    private static final String[] BASES = {
            "https://raw.githubusercontent.com/wimmekhi/minikb/main/",
            "https://cdn.jsdelivr.net/gh/wimmekhi/minikb@main/",
            "https://fastly.jsdelivr.net/gh/wimmekhi/minikb@main/",
            "https://github.com/wimmekhi/minikb/raw/main/",
    };

    private final Activity act;
    private final UI ui;
    public Updater(Activity a, UI ui) { act = a; this.ui = ui; }

    private void post(final String s) { act.runOnUiThread(new Runnable() { public void run() { ui.status(s); } }); }

    public static int myVersion(Activity a) {
        try { return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    public void check() {
        post("正在检查更新…");
        new Thread(new Runnable() { public void run() {
            String err = "";
            for (String b : BASES) {
                try {
                    byte[] data = get(b + "version.json?t=" + System.currentTimeMillis(), 8000, null);
                    final JSONObject j = new JSONObject(new String(data, "UTF-8"));
                    int vc = j.getInt("versionCode");
                    if (vc <= myVersion(act)) { post("已是最新版（" + j.optString("versionName") + "）"); return; }
                    j.put("_base", b);
                    act.runOnUiThread(new Runnable() { public void run() { ui.found(j, j.optString("notes")); } });
                    return;
                } catch (Exception e) { err = e.getClass().getSimpleName(); }
            }
            post("检查失败（网络连不上 GitHub 和镜像：" + err + "）");
        }}).start();
    }

    public void downloadAndInstall(final JSONObject j) {
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            post("先允许 minikb「安装未知应用」，再点一次更新");
            act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.getPackageName())));
            return;
        }
        new Thread(new Runnable() { public void run() {
            String path = j.optString("apk"), sha = j.optString("sha256");
            String first = j.optString("_base");
            String[] order = new String[BASES.length + 1]; order[0] = first; System.arraycopy(BASES, 0, order, 1, BASES.length);
            File f = new File(act.getCacheDir(), "update.apk");
            for (String b : order) {
                if (b == null || b.isEmpty()) continue;
                try {
                    post("下载中…");
                    get(b + path, 20000, f);
                    String got = sha256(f);
                    if (!sha.isEmpty() && !sha.equalsIgnoreCase(got)) { post("校验不对，换个源重试…"); continue; }
                    post("下载完成，正在安装…");
                    install(f);
                    return;
                } catch (Exception e) { post("这个源失败（" + e.getClass().getSimpleName() + "），换下一个…"); }
            }
            post("下载失败：所有源都连不上");
        }}).start();
    }

    private void install(File f) throws Exception {
        PackageInstaller pi = act.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int id = pi.createSession(sp);
        PackageInstaller.Session s = pi.openSession(id);
        try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("minikb", 0, f.length())) {
            byte[] buf = new byte[65536]; int r; while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            s.fsync(out);
        }
        Intent it = new Intent(act, SetupActivity.class).setAction("com.wim.onerow.INSTALL_STATUS");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent p = PendingIntent.getActivity(act, 7, it, flags);
        s.commit(p.getIntentSender());
        s.close();
    }

    /** SetupActivity.onNewIntent 里调用：系统要用户确认时弹出确认页 */
    public static String handleStatus(Activity a, Intent intent) {
        if (intent == null || !"com.wim.onerow.INSTALL_STATUS".equals(intent.getAction())) return null;
        int st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); a.startActivity(confirm); }
            return "请在系统弹窗里确认安装";
        }
        if (st == PackageInstaller.STATUS_SUCCESS) return "更新完成";
        return "安装没成功：" + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
    }

    private static byte[] get(String u, int timeout, File to) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(timeout); c.setReadTimeout(timeout * 2); c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "minikb-updater");
        int code = c.getResponseCode();
        if (code / 100 != 2) throw new java.io.IOException("HTTP " + code);
        try (InputStream in = c.getInputStream()) {
            OutputStream out = to == null ? new ByteArrayOutputStream() : new FileOutputStream(to);
            byte[] buf = new byte[65536]; int r; while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            out.close();
            return to == null ? ((ByteArrayOutputStream) out).toByteArray() : null;
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) { byte[] buf = new byte[65536]; int r; while ((r = in.read(buf)) > 0) md.update(buf, 0, r); }
        StringBuilder sb = new StringBuilder(); for (byte b : md.digest()) sb.append(String.format("%02x", b)); return sb.toString();
    }
}
