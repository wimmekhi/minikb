package com.wim.onerow.ime;

import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import com.wim.onerow.engine.Decoder;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class OneRowIME extends InputMethodService implements KeyboardView.Listener {

    private volatile Decoder decoder;
    private KeyboardView view;
    private final List<Decoder.Tap> taps = new ArrayList<>();
    private final List<Character> nearest = new ArrayList<>();
    private int tapMode = Decoder.MODE_SINGLE;
    private List<String> cands = new ArrayList<>();
    private boolean capFirst, allCaps, literalMode, exactFirst, lastAutoSpace, dirtyUser;
    private static final List<String> PUNCT = Arrays.asList(".", ",", "?");
    private volatile String loadError;
    private int selStart = -1, composeStart = -1, composeMax = 0;
    private String prevWord;
    private static final int N_CANDS = 12;

    @Override public void onCreate() {
        super.onCreate();
        DebugLog.init(getFilesDir());
        DebugLog.d("onCreate v" + versionName());
        new Thread(new Runnable() { @Override public void run() {
            try {
                long t0 = System.currentTimeMillis();
                Decoder d = new Decoder();
                d.load(getAssets().open("en_dict.txt"));
                DebugLog.d("dict loaded " + d.size() + " words in " + (System.currentTimeMillis() - t0) + "ms");
                d.setUserCounts(loadUser());
                loadOffsets(d);
                decoder = d;
                if (view != null) view.post(new Runnable() { public void run() { if (!taps.isEmpty()) redecode(); else showCands(); } });
                try { long t1 = System.currentTimeMillis(); d.loadBigrams(getAssets().open("en_bigram.txt")); DebugLog.d("bigram loaded in " + (System.currentTimeMillis() - t1) + "ms"); }
                catch (Throwable e) { DebugLog.d("bigram FAIL " + e); }
            } catch (Throwable e) {
                loadError = String.valueOf(e);
                DebugLog.d("dict FAIL " + e);
                if (view != null) view.post(new Runnable() { public void run() { showCands(); } });
            }
        }}).start();
    }

    @Override public View onCreateInputView() {
        view = new KeyboardView(this, this);
        DebugLog.d("onCreateInputView");
        showCands();
        return view;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        resetComposing();
        lastAutoSpace = false;
        selStart = info.initialSelStart;
        int cls = info.inputType & InputType.TYPE_MASK_CLASS;
        int var = info.inputType & InputType.TYPE_MASK_VARIATION;
        literalMode = false; exactFirst = false;
        int layout = KeyboardView.LAYOUT_SINGLE;
        if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) {
            layout = KeyboardView.LAYOUT_SYMBOLS; literalMode = true;
        } else if (cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            layout = KeyboardView.LAYOUT_FULL; literalMode = true;
        } else if (cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_URI
                || var == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || var == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)) {
            exactFirst = true; // 网址/邮箱：照样给候选，但按键原样排第一
        }
        // 注意：很多 App 用 VISIBLE_PASSWORD 或 NO_SUGGESTIONS 只是为了关掉系统联想，这里照常给候选
        DebugLog.d("startInput pkg=" + info.packageName + " type=0x" + Integer.toHexString(info.inputType) + " literal=" + literalMode + " view=" + (view != null) + " dec=" + (decoder != null));
        if (view != null) { view.setLayoutMode(layout); view.setShift(false, false); }
        updateAutoCaps();
        showCands();
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        saveUser();
    }

    @Override public void onUpdateSelection(int oss, int ose, int nss, int nse, int cs, int ce) {
        super.onUpdateSelection(oss, ose, nss, nse, cs, ce);
        selStart = nss;
        if (taps.isEmpty()) return;
        if (cs >= 0 && composeStart < 0) composeStart = cs;
        boolean moved = nss != nse || (composeStart >= 0 && (nss < composeStart || nss > composeStart + composeMax));
        DebugLog.d("sel " + nss + "," + nse + " cand " + cs + "," + ce + " start=" + composeStart + " max=" + composeMax + (moved ? " RESET" : ""));
        if (moved) {
            InputConnection ic = getCurrentInputConnection();
            resetComposing();
            if (ic != null) ic.finishComposingText();
            showCands();
        }
    }

    // ---------------- 键盘回调 ----------------
    @Override public void onTap(Decoder.Tap tap, char near, int mode) {
        InputConnection ic = getCurrentInputConnection();
        DebugLog.d("tap x=" + String.format(java.util.Locale.US, "%.2f", tap.x) + " near=" + near + " ic=" + (ic != null) + " literal=" + literalMode + " taps=" + taps.size());
        if (ic == null) return;
        if (literalMode) {
            commitWithCase(ic, String.valueOf(near));
            return;
        }
        if (!taps.isEmpty() && mode != tapMode) commitTop(false);
        if (taps.isEmpty()) {
            tapMode = mode;
            CharSequence before = ic.getTextBeforeCursor(48, 0);
            composeStart = -1; // 由第一次带 candidatesStart 的选区回调确定
            composeMax = 0;
            prevWord = prevWordOf(before);
            allCaps = view != null && view.isCapsLock();
            capFirst = allCaps || (view != null && view.isShift()) || autoCapsHere();
            if (view != null) view.consumeShift();
        }
        lastAutoSpace = false;
        taps.add(tap); nearest.add(near);
        redecode();
    }

    @Override public void onSpace() {
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        if (!taps.isEmpty()) { commitTop(true); return; }
        // 双击空格 → 句号
        if (lastAutoSpace) {
            CharSequence before = ic.getTextBeforeCursor(2, 0);
            if (before != null && before.length() == 2 && before.charAt(1) == ' ' && Character.isLetterOrDigit(before.charAt(0))) {
                ic.deleteSurroundingText(1, 0); ic.commitText(". ", 1); lastAutoSpace = true; updateAutoCaps(); return;
            }
        }
        ic.commitText(" ", 1); lastAutoSpace = true; updateAutoCaps();
    }

    @Override public void onBackspace() {
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        lastAutoSpace = false;
        if (!taps.isEmpty()) {
            taps.remove(taps.size() - 1); nearest.remove(nearest.size() - 1);
            if (taps.isEmpty()) { ic.setComposingText("", 1); ic.finishComposingText(); resetComposing(); showCands(); }
            else redecode();
            return;
        }
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) ic.commitText("", 1);
        else ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
        if (sel == null || sel.length() == 0) ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL));
        updateAutoCaps();
    }

    @Override public void onDeleteWord() {
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        lastAutoSpace = false;
        if (!taps.isEmpty()) { ic.setComposingText("", 1); ic.finishComposingText(); resetComposing(); showCands(); return; }
        CharSequence b = ic.getTextBeforeCursor(64, 0);
        if (b == null || b.length() == 0) return;
        int i = b.length();
        while (i > 0 && Character.isWhitespace(b.charAt(i - 1))) i--;
        while (i > 0 && !Character.isWhitespace(b.charAt(i - 1))) i--;
        ic.deleteSurroundingText(b.length() - i, 0);
        updateAutoCaps();
    }

    @Override public void onEnter() {
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        if (!taps.isEmpty()) commitTop(false);
        lastAutoSpace = false;
        EditorInfo ei = getCurrentInputEditorInfo();
        int action = ei == null ? EditorInfo.IME_ACTION_NONE : ei.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multiLine = ei != null && (ei.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        boolean noEnterAction = ei != null && (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        if (!multiLine && !noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action);
        } else {
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
        }
        updateAutoCaps();
    }

    @Override public void onCandidate(int index) {
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        if (taps.isEmpty()) {
            if (index < PUNCT.size()) onSymbol(PUNCT.get(index));
            return;
        }
        if (index >= cands.size()) return;
        String w = cands.get(index);
        learnWord(w);
        ic.commitText(display(w) + " ", 1);
        resetComposing(); lastAutoSpace = true; updateAutoCaps(); showCands();
    }

    @Override public void onSymbol(String s) {
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        if (!taps.isEmpty()) commitTop(false);
        boolean smart = ".,?!:;".contains(s);
        if (smart && lastAutoSpace) {
            CharSequence b = ic.getTextBeforeCursor(1, 0);
            if (b != null && b.length() == 1 && b.charAt(0) == ' ') ic.deleteSurroundingText(1, 0);
        }
        if (smart && !literalMode) { ic.commitText(s + " ", 1); lastAutoSpace = true; }
        else { ic.commitText(s, 1); lastAutoSpace = false; }
        updateAutoCaps();
    }

    @Override public void onModeChanged(int layout) {
        if (!taps.isEmpty()) commitTop(false);
        updateAutoCaps();
    }

    @Override public void onShift() { }

    @Override public void onHide() { requestHideSelf(0); }

    // ---------------- 内部 ----------------
    private void redecode() {
        Decoder d = decoder;
        InputConnection ic0 = getCurrentInputConnection();
        if (d == null) {
            String lit = literalString();
            cands = new ArrayList<>(); cands.add(lit);
            if (ic0 != null) { ic0.setComposingText(display(lit), 1); composeMax = Math.max(composeMax, lit.length()); }
            showCands();
            return;
        }
        List<String> res = d.decode(tapMode, taps, N_CANDS, prevWord);
        String lit = literalString();
        boolean allExact = true;
        for (Decoder.Tap t : taps) if (t.exact == 0) { allExact = false; break; }
        if (allExact || (exactFirst && tapMode == Decoder.MODE_FULL) || (tapMode == Decoder.MODE_FULL && d.isWord(lit))) {
            res.remove(lit); res.add(0, lit);
        } else if (tapMode == Decoder.MODE_FULL && !res.contains(lit)) {
            if (res.size() >= 3) res.add(2, lit); else res.add(lit);
        }
        if (!res.contains(lit)) { if (exactFirst && res.size() >= 1) res.add(1, lit); else res.add(lit); } // 网址框把原样串放第二，其它放最后
        while (res.size() > N_CANDS) res.remove(res.size() - 1);
        cands = res;
        DebugLog.d("decode " + literalString() + " prev=" + prevWord + " -> " + (cands.size() > 4 ? cands.subList(0, 4) : cands));
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) { String t = display(cands.get(0)); ic.setComposingText(t, 1); composeMax = Math.max(composeMax, t.length()); }
        showCands();
    }

    private void learnWord(String w) {
        Decoder d = decoder; if (d == null) return;
        d.learn(w); d.calibrate(tapMode, taps, w); dirtyUser = true;
    }

    private static String prevWordOf(CharSequence b) {
        if (b == null) return null;
        String s = b.toString();
        int e = s.length();
        if (e > 0 && s.charAt(e - 1) == ' ') e--;
        if (e == 0) return null;
        int i = e;
        while (i > 0 && (Character.isLetter(s.charAt(i - 1)) || s.charAt(i - 1) == '\'')) i--;
        if (i == e) return null;
        return s.substring(i, e).toLowerCase();
    }

    private String literalString() {
        StringBuilder sb = new StringBuilder();
        for (char c : nearest) sb.append(c);
        return sb.toString();
    }

    private void commitTop(boolean addSpace) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || cands.isEmpty()) { resetComposing(); return; }
        String w = cands.get(0);
        learnWord(w);
        ic.commitText(display(w) + (addSpace ? " " : ""), 1);
        lastAutoSpace = addSpace;
        resetComposing(); updateAutoCaps(); showCands();
    }

    private String display(String w) {
        if (allCaps) return w.toUpperCase();
        if (w.equals("i") || w.startsWith("i'")) return "I" + w.substring(1);
        if (capFirst && w.length() > 0) return Character.toUpperCase(w.charAt(0)) + w.substring(1);
        return w;
    }

    private void commitWithCase(InputConnection ic, String s) {
        boolean up = view != null && (view.isShift() || view.isCapsLock());
        ic.commitText(up ? s.toUpperCase() : s, 1);
        if (view != null) view.consumeShift();
    }

    private void resetComposing() { taps.clear(); nearest.clear(); cands = new ArrayList<>(); capFirst = allCaps = false; composeStart = -1; composeMax = 0; }

    private void showCands() {
        if (view == null) { DebugLog.d("showCands: view null"); return; }
        view.setBarNote(loadError != null ? "词库加载失败：" + loadError : (literalMode ? "逐字输入（密码 / 数字框）" : decoder == null ? "词库加载中…" : null));
        if (taps.isEmpty()) view.setCandidates(literalMode ? new ArrayList<String>() : PUNCT);
        else {
            List<String> d = new ArrayList<>();
            for (String w : cands) d.add(display(w));
            view.setCandidates(d);
        }
    }

    private boolean autoCapsHere() {
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ic == null || ei == null || ei.inputType == InputType.TYPE_NULL) return false;
        return ic.getCursorCapsMode(ei.inputType) != 0;
    }

    private void updateAutoCaps() {
        if (view == null || literalMode) return;
        if (!view.isCapsLock()) view.setShift(autoCapsHere(), false);
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    private void loadOffsets(Decoder d) {
        File f = new File(getFilesDir(), "offsets.txt"); if (!f.exists()) return;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            StringBuilder sb = new StringBuilder(); String l; while ((l = br.readLine()) != null) sb.append(l).append('\n');
            d.offsetsFromString(sb.toString());
        } catch (Exception ignored) { }
    }

    private Map<String, Integer> loadUser() {
        Map<String, Integer> m = new HashMap<>();
        File f = new File(getFilesDir(), "user_en.txt");
        if (!f.exists()) return m;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String l; while ((l = br.readLine()) != null) { String[] p = l.split(" "); if (p.length == 2) m.put(p[0], Integer.parseInt(p[1])); }
        } catch (Exception ignored) { }
        return m;
    }

    private void saveUser() {
        final Decoder d = decoder; if (d == null || !dirtyUser) return;
        dirtyUser = false;
        final Map<String, Integer> snap = new HashMap<>(d.getUserCounts());
        final String offs = d.offsetsToString();
        new Thread(new Runnable() { @Override public void run() {
            try (FileWriter w = new FileWriter(new File(getFilesDir(), "user_en.txt"))) {
                for (Map.Entry<String, Integer> e : snap.entrySet()) if (!TextUtils.isEmpty(e.getKey())) w.write(e.getKey() + " " + e.getValue() + "\n");
            } catch (Exception ignored) { }
            try (FileWriter w = new FileWriter(new File(getFilesDir(), "offsets.txt"))) { w.write(offs); } catch (Exception ignored) { }
        }}).start();
    }
}
