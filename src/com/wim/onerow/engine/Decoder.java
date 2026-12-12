package com.wim.onerow.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 模糊点击解码器（纯 Java，安卓与电脑测试共用）。
 * 每次点击只是一个坐标；按「空间高斯概率 × 词频」给词典里每个词打分。
 */
public class Decoder {

    /** 单行键盘的字母顺序：QWERTY 三行按横向位置压成一行。 */
    public static final String SINGLE_ORDER = "qazwsxedcrfvtgbyhnujmikolp";
    public static final String[] FULL_ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};

    public static final int MODE_SINGLE = 0, MODE_FULL = 1;

    public static class Tap {
        public final float x, y;      // 键位单位坐标
        public final char exact;      // 放大精选得到的确定字母，0 表示模糊
        public Tap(float x, float y) { this(x, y, (char) 0); }
        public Tap(float x, float y, char exact) { this.x = x; this.y = y; this.exact = exact; }
    }

    // ---- 参数（经模拟测试调过）----
    public float sigmaSingle = 1.2f;    // 单行：横向标准差（单位：字母格）
    public float sigmaFull = 0.55f;     // 全键盘
    public float freqWeight = 1.0f;     // 词频权重
    public float completionPenalty = 6.0f; // 未打完的词（补全）额外扣分
    public float userWeight = 1.6f;

    private String[] words;      // 显示形式（含撇号）
    private byte[][] keys;       // 去掉撇号的字母序列 0..25
    private float[] logP;
    private int n;

    private final float[][] posSingle = new float[26][2];
    private final float[][] posFull = new float[26][2];

    private final Map<String, Integer> userCounts = new HashMap<>();
    private final Map<String, Integer> wordId = new HashMap<>();
    // 二元模型：prevId -> 有序 nextId 数组 + 对应 log P(next|prev)
    private volatile Map<Integer, int[]> biNext = new HashMap<>();
    private volatile Map<Integer, float[]> biLogP = new HashMap<>();
    public float biLambda = 0.5f;
    // 点击偏差自校准（每个字母的平均偏移，单位：键位）
    public final float[][] offX = new float[2][26], offY = new float[2][26];
    public float calibRate = 0.06f;
    private final java.util.HashSet<String> keySet = new java.util.HashSet<>();

    public Decoder() {
        for (int i = 0; i < 26; i++) {
            int c = SINGLE_ORDER.charAt(i) - 'a';
            posSingle[c][0] = i; posSingle[c][1] = 0;
        }
        float[] off = {0f, 0.5f, 1.5f};
        for (int r = 0; r < 3; r++) for (int i = 0; i < FULL_ROWS[r].length(); i++) {
            int c = FULL_ROWS[r].charAt(i) - 'a';
            posFull[c][0] = i + off[r]; posFull[c][1] = r;
        }
    }

    public static float[] keyPos(int mode, char ch) {
        int c = ch - 'a';
        if (mode == MODE_SINGLE) return new float[]{SINGLE_ORDER.indexOf(ch), 0};
        float[] off = {0f, 0.5f, 1.5f};
        for (int r = 0; r < 3; r++) { int i = FULL_ROWS[r].indexOf(ch); if (i >= 0) return new float[]{i + off[r], r}; }
        return new float[]{0, 0};
    }

    public void load(InputStream in) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        List<String> ws = new ArrayList<>(); List<Long> cs = new ArrayList<>();
        String line; long total = 0;
        while ((line = br.readLine()) != null) {
            int sp = line.indexOf(' '); if (sp <= 0) continue;
            String w = line.substring(0, sp); long c = Long.parseLong(line.substring(sp + 1).trim());
            ws.add(w); cs.add(c); total += c;
        }
        n = ws.size(); words = new String[n]; keys = new byte[n][]; logP = new float[n];
        for (int i = 0; i < n; i++) {
            String w = ws.get(i); words[i] = w; wordId.put(w, i);
            String k = w.replace("'", "");
            keySet.add(k);
            keys[i] = new byte[k.length()];
            for (int j = 0; j < k.length(); j++) keys[i][j] = (byte) (k.charAt(j) - 'a');
            logP[i] = (float) Math.log((double) cs.get(i) / total);
        }
    }

    public int size() { return n; }

    public void loadBigrams(InputStream in) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        Map<Integer, List<long[]>> tmp = new HashMap<>();
        String line;
        while ((line = br.readLine()) != null) {
            int a = line.indexOf(' '), b = line.indexOf(' ', a + 1); if (a <= 0 || b <= a) continue;
            Integer pi = wordId.get(line.substring(0, a)), ni = wordId.get(line.substring(a + 1, b));
            if (pi == null || ni == null) continue;
            List<long[]> l = tmp.get(pi); if (l == null) { l = new ArrayList<>(); tmp.put(pi, l); }
            l.add(new long[]{ni, Long.parseLong(line.substring(b + 1).trim())});
        }
        Map<Integer, int[]> bn = new HashMap<>(); Map<Integer, float[]> bl = new HashMap<>();
        for (Map.Entry<Integer, List<long[]>> e : tmp.entrySet()) {
            List<long[]> l = e.getValue();
            java.util.Collections.sort(l, new java.util.Comparator<long[]>() { public int compare(long[] x, long[] y) { return Long.compare(x[0], y[0]); } });
            double tot = 0; for (long[] v : l) tot += v[1];
            int[] ids = new int[l.size()]; float[] lp = new float[l.size()];
            for (int i = 0; i < ids.length; i++) { ids[i] = (int) l.get(i)[0]; lp[i] = (float) Math.log(l.get(i)[1] / tot); }
            bn.put(e.getKey(), ids); bl.put(e.getKey(), lp);
        }
        biLogP = bl; biNext = bn;
    }

    public boolean hasBigrams() { return !biNext.isEmpty(); }

    /** 用户确认了一个词：用这次的点击位置更新该字母的偏移。 */
    public void calibrate(int mode, List<Tap> taps, String word) {
        String k = word.toLowerCase().replace("'", "");
        if (k.length() != taps.size()) return;
        float[][] pos = mode == MODE_SINGLE ? posSingle : posFull;
        for (int i = 0; i < k.length(); i++) {
            Tap t = taps.get(i); int c = k.charAt(i) - 'a';
            if (t.exact != 0 || c < 0 || c >= 26) continue;
            float dx = t.x - pos[c][0] - offX[mode][c];
            offX[mode][c] = clamp(offX[mode][c] + calibRate * dx, 0.8f);
            if (mode == MODE_FULL) {
                float dy = t.y - pos[c][1] - offY[mode][c];
                offY[mode][c] = clamp(offY[mode][c] + calibRate * dy, 0.5f);
            }
        }
    }
    private static float clamp(float v, float m) { return Math.max(-m, Math.min(m, v)); }

    public String offsetsToString() {
        StringBuilder sb = new StringBuilder();
        for (int m = 0; m < 2; m++) for (int c = 0; c < 26; c++) sb.append(offX[m][c]).append(' ').append(offY[m][c]).append('\n');
        return sb.toString();
    }
    public void offsetsFromString(String s) {
        String[] ls = s.split("\n"); int i = 0;
        for (int m = 0; m < 2; m++) for (int c = 0; c < 26; c++, i++) {
            if (i >= ls.length) return;
            String[] p = ls[i].trim().split(" "); if (p.length != 2) return;
            try { offX[m][c] = Float.parseFloat(p[0]); offY[m][c] = Float.parseFloat(p[1]); } catch (NumberFormatException e) { return; }
        }
    }

    public void setUserCounts(Map<String, Integer> m) {
        userCounts.clear(); userCounts.putAll(m);
        for (String w : m.keySet()) addWordIfNew(w);
    }

    /** 用户自己打出的新词加入词典（低基础词频，靠用户计数抬高）。 */
    private void addWordIfNew(String w) {
        if (wordId.containsKey(w) || !w.matches("[a-z]+('[a-z]+)?") || w.length() > 24) return;
        if (n == words.length) {
            int cap = n + 256;
            words = java.util.Arrays.copyOf(words, cap); keys = java.util.Arrays.copyOf(keys, cap); logP = java.util.Arrays.copyOf(logP, cap);
        }
        String k = w.replace("'", "");
        byte[] kb = new byte[k.length()]; for (int j = 0; j < k.length(); j++) kb[j] = (byte) (k.charAt(j) - 'a');
        words[n] = w; keys[n] = kb; logP[n] = -16f; wordId.put(w, n); keySet.add(k); n++;
    }
    public Map<String, Integer> getUserCounts() { return userCounts; }
    public void learn(String word) {
        String w = word.toLowerCase();
        addWordIfNew(w);
        Integer c = userCounts.get(w); userCounts.put(w, c == null ? 1 : c + 1);
    }

    /** 最近邻字母串（你「字面上」点到的字母）。 */
    public String literal(int mode, List<Tap> taps) {
        StringBuilder sb = new StringBuilder();
        float[][] pos = mode == MODE_SINGLE ? posSingle : posFull;
        for (Tap t : taps) {
            if (t.exact != 0) { sb.append(t.exact); continue; }
            int best = 0; float bd = Float.MAX_VALUE;
            for (int c = 0; c < 26; c++) {
                float dx = t.x - pos[c][0], dy = t.y - pos[c][1];
                float d = dx * dx + dy * dy; if (d < bd) { bd = d; best = c; }
            }
            sb.append((char) ('a' + best));
        }
        return sb.toString();
    }

    public boolean isWord(String w) {
        return keySet.contains(w);
    }

    /** 每次点击对 26 个字母的对数似然（含自校准偏移）。 */
    public float[][] tapLogLik(int mode, List<Tap> taps) {
        int m = taps.size();
        float[][] pos = mode == MODE_SINGLE ? posSingle : posFull;
        float sig = mode == MODE_SINGLE ? sigmaSingle : sigmaFull;
        float inv = 1f / (2 * sig * sig);
        float[][] lp = new float[m][26];
        for (int i = 0; i < m; i++) {
            Tap t = taps.get(i);
            for (int c = 0; c < 26; c++) {
                if (t.exact != 0) { lp[i][c] = (c == t.exact - 'a') ? 0f : -40f; continue; }
                float dx = t.x - pos[c][0] - offX[mode][c], dy = mode == MODE_SINGLE ? 0 : t.y - pos[c][1] - offY[mode][c];
                lp[i][c] = -(dx * dx + dy * dy) * inv;
            }
        }
        return lp;
    }

    /** 返回最可能的 k 个候选（小写，含撇号）。 */
    public List<String> decode(int mode, List<Tap> taps, int k) { return decode(mode, taps, k, null); }

    public List<String> decode(int mode, List<Tap> taps, int k, String prev) {
        int m = taps.size();
        List<String> out = new ArrayList<>();
        if (m == 0) return out;
        float[][] pos = mode == MODE_SINGLE ? posSingle : posFull;
        float sig = mode == MODE_SINGLE ? sigmaSingle : sigmaFull;
        float inv = 1f / (2 * sig * sig);
        // 每次点击对 26 个字母的对数概率（先算好）
        float[][] lp = new float[m][26];
        for (int i = 0; i < m; i++) {
            Tap t = taps.get(i);
            for (int c = 0; c < 26; c++) {
                if (t.exact != 0) { lp[i][c] = (c == t.exact - 'a') ? 0f : -40f; continue; }
                float dx = t.x - pos[c][0] - offX[mode][c], dy = mode == MODE_SINGLE ? 0 : t.y - pos[c][1] - offY[mode][c];
                lp[i][c] = -(dx * dx + dy * dy) * inv;
            }
        }
        int[] bIds = null; float[] bLp = null;
        if (prev != null) { Integer pi = wordId.get(prev.toLowerCase()); if (pi != null) { Map<Integer, int[]> bn = biNext; Map<Integer, float[]> bl = biLogP; bIds = bn.get(pi); bLp = bl.get(pi); if (bLp == null) bIds = null; } }
        final float lnL = (float) Math.log(biLambda), ln1L = (float) Math.log(1 - biLambda);
        int[] topIdx = new int[k * 3]; float[] topSc = new float[k * 3];
        int cnt = 0;
        float cutoff = -Float.MAX_VALUE;
        final int nn = n;
        for (int w = 0; w < nn; w++) {
            byte[] kk = keys[w];
            if (kk.length < m) continue;
            if (kk.length > m && (m < 2 || kk.length > m + 6)) continue;
            float lm = logP[w];
            if (bIds != null) {
                float base = ln1L + lm;
                int j = java.util.Arrays.binarySearch(bIds, w);
                if (j >= 0) { float bi = lnL + bLp[j]; float mx = Math.max(bi, base); lm = mx + (float) Math.log(Math.exp(bi - mx) + Math.exp(base - mx)); }
                else lm = base;
            }
            float s = freqWeight * lm;
            if (kk.length > m) s -= completionPenalty;
            Integer uc = userCounts.get(words[w]);
            if (uc != null) s += userWeight * (float) Math.log(1 + uc);
            for (int i = 0; i < m && s > cutoff; i++) s += lp[i][kk[i]];
            if (s <= cutoff) continue;
            // 插入到 top 列表
            int cap = topIdx.length;
            int p = cnt < cap ? cnt++ : cap - 1;
            while (p > 0 && topSc[p - 1] < s) { topSc[p] = topSc[p - 1]; topIdx[p] = topIdx[p - 1]; p--; }
            topSc[p] = s; topIdx[p] = w;
            if (cnt == cap) cutoff = topSc[cap - 1];
        }
        for (int i = 0; i < cnt && out.size() < k; i++) {
            String w = words[topIdx[i]];
            if (!out.contains(w)) out.add(w);
        }
        return out;
    }
}
