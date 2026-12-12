package com.wim.onerow.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * 中文拼音模糊解码（纯 Java）。
 * 词库按拼音字母序排好，用「二分查找的虚拟字典树」逐点击展开，空间似然 + 词频打分；
 * 再用动态规划把整串点击切成若干词，给出整句候选 + 首词候选。
 */
public class PinyinDecoder {

    public static class Cand {
        public final String text;     // 汉字
        public final String pinyin;   // 带 ' 分隔的拼音
        public final int consumed;    // 吃掉了几个点击
        public final float score;
        Cand(String t, String p, int c, float s) { text = t; pinyin = p; consumed = c; score = s; }
        public String letters() { return pinyin.replace("'", ""); }
    }

    private byte[][] keys;
    private String[] words, sylls;
    private float[] logP;
    private int n;

    public float freqWeight = 1.0f;
    public float beam = 9f;              // 空间似然相对最佳字母的累计允许损失
    public float completionPenalty = 5f; // 最后一个词没打完（补全）
    public float userWeight = 1.8f;
    public float literalPenalty = 14f;   // 切不成词时单个字母兜底
    private final Map<String, Integer> userCounts = new HashMap<>();
    private int[] wid;                                    // 每个条目对应的汉字词 id
    private final Map<String, Integer> textId = new HashMap<>();
    private volatile Map<Integer, int[]> biNext = new HashMap<>();
    private volatile Map<Integer, float[]> biLogP = new HashMap<>();
    public float biLambda = 0.6f;

    public void load(InputStream in) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"), 1 << 16);
        List<String> ls = new ArrayList<>(240000);
        String line;
        while ((line = br.readLine()) != null) if (line.length() > 0) ls.add(line);
        n = ls.size();
        keys = new byte[n][]; words = new String[n]; sylls = new String[n]; logP = new float[n];
        double tot = 0; long[] fr = new long[n];
        for (int i = 0; i < n; i++) {
            String l = ls.get(i);
            int a = l.indexOf('\t'), b = l.indexOf('\t', a + 1);
            String sy = l.substring(0, a);
            sylls[i] = sy; words[i] = l.substring(a + 1, b);
            fr[i] = Long.parseLong(l.substring(b + 1).trim()); tot += fr[i];
            int len = 0; for (int j = 0; j < sy.length(); j++) if (sy.charAt(j) != '\'') len++;
            byte[] k = new byte[len]; int p = 0;
            for (int j = 0; j < sy.length(); j++) { char c = sy.charAt(j); if (c != '\'') k[p++] = (byte) (c - 'a'); }
            keys[i] = k;
        }
        for (int i = 0; i < n; i++) logP[i] = (float) Math.log((fr[i] + 0.5) / tot);
        wid = new int[n];
        for (int i = 0; i < n; i++) {
            Integer id = textId.get(words[i]);
            if (id == null) { id = textId.size(); textId.put(words[i], id); }
            wid[i] = id;
        }
    }

    public void loadBigrams(InputStream in) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"), 1 << 16);
        Map<Integer, List<long[]>> tmp = new HashMap<>();
        String line;
        while ((line = br.readLine()) != null) {
            int a = line.indexOf(' '), b = line.indexOf(' ', a + 1); if (a <= 0 || b <= a) continue;
            Integer pi = textId.get(line.substring(0, a)), ni = textId.get(line.substring(a + 1, b));
            if (pi == null || ni == null) continue;
            List<long[]> l = tmp.get(pi); if (l == null) { l = new ArrayList<>(); tmp.put(pi, l); }
            l.add(new long[]{ni, Long.parseLong(line.substring(b + 1).trim())});
        }
        Map<Integer, int[]> bn = new HashMap<>(); Map<Integer, float[]> bl = new HashMap<>();
        for (Map.Entry<Integer, List<long[]>> e : tmp.entrySet()) {
            List<long[]> l = e.getValue();
            Collections.sort(l, new Comparator<long[]>() { public int compare(long[] x, long[] y) { return Long.compare(x[0], y[0]); } });
            double t = 0; for (long[] v : l) t += v[1];
            t *= 1.3; // 留一部分概率给没见过的搭配
            int[] ids = new int[l.size()]; float[] lp = new float[l.size()];
            for (int i = 0; i < ids.length; i++) { ids[i] = (int) l.get(i)[0]; lp[i] = (float) Math.log(l.get(i)[1] / t); }
            bn.put(e.getKey(), ids); bl.put(e.getKey(), lp);
        }
        biLogP = bl; biNext = bn;
    }

    /** 词 id（给 IME 记上下文用），不在词库返回 -1 */
    public int textIdOf(String w) { Integer i = textId.get(w); return i == null ? -1 : i; }

    /** 上下文调整：unigram 换成 λ·P(w|prev)+(1-λ)·P(w) */
    private float ctxAdjust(int prevWid, int entry) {
        if (prevWid < 0) return 0f;
        int[] ids = biNext.get(prevWid); if (ids == null) return 0f;
        float[] lp = biLogP.get(prevWid); if (lp == null) return 0f;
        int j = java.util.Arrays.binarySearch(ids, wid[entry]);
        float uni = logP[entry];
        float base = (float) Math.log(1 - biLambda) + uni;
        float v;
        if (j >= 0) { float bi = (float) Math.log(biLambda) + lp[j]; float mx = Math.max(bi, base); v = mx + (float) Math.log(Math.exp(bi - mx) + Math.exp(base - mx)); }
        else v = base;
        return freqWeight * (v - uni);
    }

    public int size() { return n; }
    public void setUserCounts(Map<String, Integer> m) { userCounts.clear(); userCounts.putAll(m); }
    public Map<String, Integer> getUserCounts() { return userCounts; }
    public void learn(String w) { Integer c = userCounts.get(w); userCounts.put(w, c == null ? 1 : c + 1); }

    private float lm(int i) {
        float s = freqWeight * logP[i];
        Integer uc = userCounts.get(words[i]);
        if (uc != null) s += userWeight * (float) Math.log(1 + uc) + 2f;
        return s;
    }

    // ---- 在 [lo,hi) 中找 keys[d]==c 的子区间（前提：区间内所有 key 长度 > d 的部分按第 d 位有序）----
    private int lower(int lo, int hi, int d, int c) {
        while (lo < hi) { int m = (lo + hi) >>> 1; byte[] k = keys[m]; int v = k.length > d ? k[d] : -1; if (v < c) lo = m + 1; else hi = m; }
        return lo;
    }

    private static class Match { int idx, len; float score; boolean completion; }

    /** 从第 start 个点击开始，找能匹配的词（最多 perLen 个 / 每个长度）。 */
    private List<Match> search(float[][] lp, float[] best, int start, int perLen) {
        List<Match> out = new ArrayList<>();
        int m = lp.length;
        dfs(lp, best, start, 0, 0, n, 0f, 0f, out, m);
        // 每个长度只留分数最高的 perLen 个
        Collections.sort(out, new Comparator<Match>() { public int compare(Match a, Match b) { return Float.compare(b.score, a.score); } });
        Map<Integer, Integer> cnt = new HashMap<>();
        List<Match> kept = new ArrayList<>();
        for (Match x : out) {
            int key = x.completion ? -x.len : x.len;
            Integer c = cnt.get(key); c = c == null ? 0 : c;
            if (c < perLen) { kept.add(x); cnt.put(key, c + 1); }
        }
        return kept;
    }

    private void dfs(float[][] lp, float[] best, int start, int d, int lo, int hi, float sp, float loss, List<Match> out, int m) {
        // 区间开头的 key 长度 == d 的就是完整词
        int i = lo;
        while (i < hi && keys[i].length == d) {
            if (d > 0) { Match x = new Match(); x.idx = i; x.len = d; x.score = sp + lm(i); out.add(x); }
            i++;
        }
        if (i >= hi) return;
        int pos = start + d;
        if (pos >= m) {
            // 点击用完了，补全：区间不大时挑高频的
            if (d >= 2 && hi - i <= 4000) {
                int bi = -1; float bs = -Float.MAX_VALUE;
                int bi2 = -1; float bs2 = -Float.MAX_VALUE;
                for (int j = i; j < hi; j++) {
                    if (keys[j].length > d + 8) continue;
                    float s = lm(j);
                    if (s > bs) { bs2 = bs; bi2 = bi; bs = s; bi = j; } else if (s > bs2) { bs2 = s; bi2 = j; }
                }
                if (bi >= 0) { Match x = new Match(); x.idx = bi; x.len = d; x.completion = true; x.score = sp + bs - completionPenalty; out.add(x); }
                if (bi2 >= 0) { Match x = new Match(); x.idx = bi2; x.len = d; x.completion = true; x.score = sp + bs2 - completionPenalty; out.add(x); }
            }
            return;
        }
        if (d >= 24) return;
        float[] row = lp[pos];
        int cur = i;
        for (int c = 0; c < 26 && cur < hi; c++) {
            int a = lower(cur, hi, d, c);
            int b = lower(a, hi, d, c + 1);
            cur = b;
            if (a == b) continue;
            float l2 = loss + (best[pos] - row[c]);
            if (l2 > beam) continue;
            dfs(lp, best, start, d + 1, a, b, sp + row[c], l2, out, m);
        }
    }

    /** 解码：返回候选（第一个是整句最佳切分），最多 k 个。 */
    public List<Cand> decode(float[][] lp, int k) { return decode(lp, k, -1); }

    public List<Cand> decode(float[][] lp, int k, int ctxWid) {
        int m = lp.length;
        List<Cand> res = new ArrayList<>();
        if (m == 0) return res;
        float[] best = new float[m];
        for (int i = 0; i < m; i++) { float b = -Float.MAX_VALUE; for (int c = 0; c < 26; c++) b = Math.max(b, lp[i][c]); best[i] = b; }

        float[] dp = new float[m + 1]; java.util.Arrays.fill(dp, -Float.MAX_VALUE); dp[0] = 0;
        int[] bpFrom = new int[m + 1]; int[] bpIdx = new int[m + 1];
        int[] lastW = new int[m + 1]; lastW[0] = ctxWid;
        List<Match> first = null;
        for (int s = 0; s < m; s++) {
            if (dp[s] == -Float.MAX_VALUE) continue;
            List<Match> ms = search(lp, best, s, s == 0 ? 12 : 2);
            if (s == 0) first = ms;
            for (Match x : ms) {
                x.score += ctxAdjust(lastW[s], x.idx);
                int e = x.completion ? m : s + x.len;
                float v = dp[s] + x.score;
                if (v > dp[e]) { dp[e] = v; bpFrom[e] = s; bpIdx[e] = x.idx; lastW[e] = wid[x.idx]; }
            }
            // 兜底：单个字母（切不成词时不至于没候选）
            float v = dp[s] + best[s] - literalPenalty;
            if (v > dp[s + 1]) { dp[s + 1] = v; bpFrom[s + 1] = s; bpIdx[s + 1] = -1 - s; lastW[s + 1] = -1; }
        }
        // 回溯整句
        List<String> tx = new ArrayList<>(), py = new ArrayList<>();
        int e = m;
        while (e > 0) {
            int s = bpFrom[e], idx = bpIdx[e];
            if (idx >= 0) { tx.add(0, words[idx]); py.add(0, sylls[idx]); }
            else { char c = (char) ('a' + argmax(lp[s])); tx.add(0, String.valueOf(c)); py.add(0, String.valueOf(c)); }
            e = s;
        }
        StringBuilder t = new StringBuilder(), p = new StringBuilder();
        for (int i = 0; i < tx.size(); i++) { t.append(tx.get(i)); if (i > 0) p.append('\''); p.append(py.get(i)); }
        Set seen = new Set();
        if (tx.size() > 1) { res.add(new Cand(t.toString(), p.toString(), m, dp[m])); seen.add(t.toString()); }
        // 首词候选：吃满全部点击的优先，其次按长度从长到短
        if (first != null) {
            List<Match> full = new ArrayList<>(), part = new ArrayList<>();
            for (Match x : first) if (x.completion || x.len == m) full.add(x); else part.add(x);
            Collections.sort(full, new Comparator<Match>() { public int compare(Match a, Match b) { return Float.compare(b.score, a.score); } });
            Collections.sort(part, new Comparator<Match>() { public int compare(Match a, Match b) {
                if (a.len != b.len) return b.len - a.len; return Float.compare(b.score, a.score); } });
            // 整句最佳若不如最佳整词，把整词放第一
            if (!full.isEmpty() && !res.isEmpty() && full.get(0).score >= res.get(0).score) res.clear();
            for (Match x : full) if (res.size() < k && seen.add(words[x.idx])) res.add(new Cand(words[x.idx], sylls[x.idx], m, x.score));
            if (tx.size() > 1 && res.isEmpty()) res.add(new Cand(t.toString(), p.toString(), m, dp[m]));
            for (Match x : part) if (res.size() < k && seen.add(words[x.idx])) res.add(new Cand(words[x.idx], sylls[x.idx], x.len, x.score));
        }
        if (res.isEmpty()) res.add(new Cand(t.toString(), p.toString(), m, dp[m]));
        return res;
    }

    private static int argmax(float[] r) { int b = 0; for (int i = 1; i < r.length; i++) if (r[i] > r[b]) b = i; return b; }

    private static class Set extends HashSet<String> { }
}
