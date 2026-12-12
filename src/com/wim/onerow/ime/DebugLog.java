package com.wim.onerow.ime;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 诊断日志：保留最近 80 条，写到 files/debug.log，设置页可查看/复制。 */
public final class DebugLog {
    private static final List<String> lines = new ArrayList<>();
    private static File file;
    private static final SimpleDateFormat F = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private static long lastDrawLog;

    public static synchronized void init(File dir) { file = new File(dir, "debug.log"); }

    public static synchronized void d(String s) {
        lines.add(F.format(new Date()) + " " + s);
        while (lines.size() > 80) lines.remove(0);
        if (file == null) return;
        try (FileWriter w = new FileWriter(file)) { for (String l : lines) w.write(l + "\n"); } catch (Exception ignored) { }
    }

    /** 绘制太频繁，限流到每 300ms 最多一条 */
    public static void draw(String s) {
        long now = System.currentTimeMillis();
        if (now - lastDrawLog < 300) return;
        lastDrawLog = now; d(s);
    }
}
