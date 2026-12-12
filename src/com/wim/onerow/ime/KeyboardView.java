package com.wim.onerow.ime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.wim.onerow.engine.Decoder;

import java.util.ArrayList;
import java.util.List;

/** 自绘键盘：候选栏 + 单行字母条 / 全键盘 / 符号页。 */
public class KeyboardView extends View {

    public interface Listener {
        void onTap(Decoder.Tap tap, char nearest, int mode);
        void onSpace();
        void onBackspace();
        void onDeleteWord();
        void onEnter();
        void onCandidate(int index);
        void onSymbol(String s);
        void onModeChanged(int layout);
        void onShift();
        void onHide();
        void onLangToggle();
    }

    public static final int LAYOUT_SINGLE = 0, LAYOUT_FULL = 1, LAYOUT_SYMBOLS = 2;

    private static final String[] SYM_ROWS = {"1234567890", "@#$%&-+()/", "*\"':;!?"};

    private final float dp;
    private final Listener listener;
    private int layout = LAYOUT_SINGLE;
    private List<String> candidates = new ArrayList<>();
    private boolean shift, capsLock, expanded, zh;
    private String barNote; // 非空时在候选栏显示提示（如 词库加载中）

    private final Paint bg = new Paint(), keyBg = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG),
            sub = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint();

    // 尺寸
    private final float candH, stripH, rowH;

    // 触摸状态
    private float downX, downY, curX, curY;
    private long downTime;
    private boolean swiping, zooming, inBar, longFired;
    private int zoomStart; // 放大窗口起始字母序号
    private static final int ZOOM_N = 7;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float lastTapX = -1, lastTapY = -1; private long lastTapAt;
    private long lastShiftAt;

    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            if (swiping) return;
            longFired = true;
            if (layout == LAYOUT_SINGLE && !inBar && !expanded) {
                zooming = true;
                float slot = downX / (getWidth() / 26f) - 0.5f;
                int c = Math.round(slot);
                zoomStart = Math.max(0, Math.min(26 - ZOOM_N, c - ZOOM_N / 2));
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                invalidate();
            }
        }
    };
    private final Runnable repeatDel = new Runnable() {
        @Override public void run() { listener.onBackspace(); handler.postDelayed(this, 60); }
    };

    public KeyboardView(Context ctx, Listener l) {
        super(ctx);
        listener = l;
        dp = ctx.getResources().getDisplayMetrics().density;
        candH = 44 * dp; stripH = 60 * dp; rowH = 52 * dp;
        bg.setColor(0xFF17181C);
        keyBg.setColor(0xFF2A2C33);
        text.setColor(0xFFF2F2F5); text.setTextAlign(Paint.Align.CENTER); text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
        sub.setColor(0xFF9A9CA6); sub.setTextAlign(Paint.Align.CENTER);
        glow.setColor(0x553D8BFF);
        line.setColor(0xFF2E3038);
        setHapticFeedbackEnabled(true);
    }

    public void setLayoutMode(int l) { layout = l; zooming = false; requestLayout(); invalidate(); }
    public int getLayoutMode() { return layout; }
    public void setCandidates(List<String> c) { candidates = c; if (c.size() <= 3 && expanded) { expanded = false; requestLayout(); } invalidate(); }
    public void setBarNote(String n) { barNote = n; invalidate(); }
    private float expandH() { return 3 * 48 * dp; }
    public void setZh(boolean z) { zh = z; invalidate(); }
    public void setShift(boolean s, boolean lock) { shift = s; capsLock = lock; invalidate(); }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        float body = layout == LAYOUT_SINGLE ? stripH : 4 * rowH;
        if (expanded) body = Math.max(body, expandH());
        float height = candH + body + 6 * dp;
        setMeasuredDimension(width, (int) height);
    }

    // ---------- 绘制 ----------
    @Override protected void onDraw(Canvas c) {
        int W = getWidth();
        DebugLog.draw("draw " + W + "x" + getHeight() + " cands=" + candidates.size() + (candidates.isEmpty() ? "" : " first=" + candidates.get(0)) + " note=" + barNote);
        c.drawRect(0, 0, W, getHeight(), bg);
        drawBar(c, W);
        if (expanded) drawExpanded(c, W);
        else if (layout == LAYOUT_SINGLE) drawStrip(c, W); else drawFull(c, W);
    }

    private float barBtnW() { return 40 * dp; }

    private void drawBar(Canvas c, int W) {
        float b = barBtnW();
        text.setTextSize(15 * dp); sub.setTextSize(14 * dp);
        float cy = candH / 2 + 5 * dp;
        text.setFakeBoldText(true); c.drawText(zh ? "中" : "英", b / 2, cy, text); text.setFakeBoldText(false);
        c.drawText(layout == LAYOUT_SINGLE ? "全键" : "单行", b * 1.5f, cy, sub);
        c.drawText("⌫", W - b * 1.5f, cy, text);
        c.drawText("⏎", W - b / 2, cy, text);
        boolean more = candidates.size() > 3;
        c.drawText(expanded ? "▴" : "▾", W - b * 2.5f, cy, more ? text : line);
        float x0 = 2 * b, x1 = W - 3 * b, cw = (x1 - x0) / 3;
        if (barNote != null) { sub.setTextSize(13 * dp); c.drawText(barNote, (x0 + x1) / 2, cy, sub); c.drawRect(0, candH - dp, W, candH, line); return; }
        List<String> show = candidates;
        for (int i = 0; i < 3; i++) {
            String s = i < show.size() ? show.get(i) : "";
            Paint p = i == 0 ? text : sub;
            p.setFakeBoldText(i == 0);
            float tw = p.measureText(s);
            float size = p.getTextSize();
            if (tw > cw - 8 * dp) p.setTextSize(size * (cw - 8 * dp) / tw);
            c.drawText(s, x0 + cw * i + cw / 2, cy, p);
            p.setTextSize(size); p.setFakeBoldText(false);
            if (i > 0) c.drawRect(x0 + cw * i, candH * 0.3f, x0 + cw * i + dp, candH * 0.7f, line);
        }
        c.drawRect(0, candH - dp, W, candH, line);
    }

    private static final int EXP_COLS = 3;
    private void drawExpanded(Canvas c, int W) {
        float top = candH + 3 * dp, ch = 48 * dp, cw = W / (float) EXP_COLS;
        text.setTextSize(17 * dp);
        for (int i = 3; i < candidates.size() && i < 3 + EXP_COLS * 3; i++) {
            int j = i - 3, r = j / EXP_COLS, col = j % EXP_COLS;
            RectF rr = new RectF(col * cw + 3 * dp, top + r * ch + 3 * dp, (col + 1) * cw - 3 * dp, top + (r + 1) * ch - 3 * dp);
            c.drawRoundRect(rr, 8 * dp, 8 * dp, keyBg);
            c.drawText(candidates.get(i), rr.centerX(), rr.centerY() + 6 * dp, text);
        }
    }

    private void drawStrip(Canvas c, int W) {
        float top = candH + 3 * dp, bot = top + stripH;
        RectF r = new RectF(4 * dp, top, W - 4 * dp, bot);
        c.drawRoundRect(r, 12 * dp, 12 * dp, keyBg);
        if (zooming) {
            float cw = W / (float) ZOOM_N;
            int sel = zoomSel();
            for (int i = 0; i < ZOOM_N; i++) {
                char ch = Decoder.SINGLE_ORDER.charAt(zoomStart + i);
                if (i == sel) c.drawRoundRect(new RectF(cw * i + 3 * dp, top + 3 * dp, cw * (i + 1) - 3 * dp, bot - 3 * dp), 10 * dp, 10 * dp, glow);
                text.setTextSize(28 * dp);
                c.drawText(String.valueOf(ch), cw * i + cw / 2, top + stripH / 2 + 10 * dp, text);
            }
            return;
        }
        float sw = W / 26f;
        for (int i = 0; i < 26; i++) {
            char ch = Decoder.SINGLE_ORDER.charAt(i);
            int row = Decoder.FULL_ROWS[0].indexOf(ch) >= 0 ? 0 : (Decoder.FULL_ROWS[1].indexOf(ch) >= 0 ? 1 : 2);
            float yOff = (row - 1) * 11 * dp;
            Paint p = row == 0 ? text : sub;
            p.setTextSize(16 * dp);
            c.drawText(String.valueOf(shift || capsLock ? Character.toUpperCase(ch) : ch), sw * i + sw / 2, top + stripH / 2 + 6 * dp + yOff, p);
        }
        if (lastTapX >= 0 && System.currentTimeMillis() - lastTapAt < 250) {
            c.drawCircle(lastTapX, top + stripH / 2, 18 * dp, glow);
            postInvalidateDelayed(260);
        }
    }

    private int zoomSel() {
        int i = (int) (curX / (getWidth() / (float) ZOOM_N));
        return Math.max(0, Math.min(ZOOM_N - 1, i));
    }

    /** 全键盘按键描述 */
    private static class Key { RectF r; String label; String code; Key(RectF r, String l, String c) { this.r = r; label = l; code = c; } }

    private List<Key> fullKeys(int W) {
        List<Key> ks = new ArrayList<>();
        float kw = W / 10f, top = candH + 3 * dp;
        String[] rows = layout == LAYOUT_SYMBOLS ? SYM_ROWS : Decoder.FULL_ROWS;
        float[] off = layout == LAYOUT_SYMBOLS ? new float[]{0, 0, 1.5f} : new float[]{0, 0.5f, 1.5f};
        for (int r = 0; r < 3; r++) {
            for (int i = 0; i < rows[r].length(); i++) {
                String ch = String.valueOf(rows[r].charAt(i));
                float x = (i + off[r]) * kw;
                ks.add(new Key(new RectF(x, top + r * rowH, x + kw, top + (r + 1) * rowH), ch, "c" + ch));
            }
        }
        float y2 = top + 2 * rowH, y3 = top + 3 * rowH, y4 = top + 4 * rowH;
        if (layout == LAYOUT_SYMBOLS) ks.add(new Key(new RectF(0, y2, 1.5f * kw, y3), "=", "c="));
        else ks.add(new Key(new RectF(0, y2, 1.5f * kw, y3), capsLock ? "⇪" : "⇧", "shift"));
        ks.add(new Key(new RectF(8.5f * kw, y2, 10 * kw, y3), "⌫", "del"));
        ks.add(new Key(new RectF(0, y3, 1.5f * kw, y4), layout == LAYOUT_SYMBOLS ? "ABC" : "123", "sym"));
        ks.add(new Key(new RectF(1.5f * kw, y3, 2.5f * kw, y4), ",", "c,"));
        ks.add(new Key(new RectF(2.5f * kw, y3, 7.5f * kw, y4), "空格", "space"));
        ks.add(new Key(new RectF(7.5f * kw, y3, 8.5f * kw, y4), ".", "c."));
        ks.add(new Key(new RectF(8.5f * kw, y3, 10 * kw, y4), "⏎", "enter"));
        return ks;
    }

    private Key pressedKey;

    private void drawFull(Canvas c, int W) {
        for (Key k : fullKeys(W)) {
            RectF r = new RectF(k.r.left + 3 * dp, k.r.top + 4 * dp, k.r.right - 3 * dp, k.r.bottom - 4 * dp);
            c.drawRoundRect(r, 8 * dp, 8 * dp, keyBg);
            if (pressedKey != null && pressedKey.code.equals(k.code) && pressedKey.r.left == k.r.left) c.drawRoundRect(r, 8 * dp, 8 * dp, glow);
            String lab = k.label;
            boolean letter = k.code.startsWith("c") && lab.length() == 1 && Character.isLetter(lab.charAt(0));
            if (letter && (shift || capsLock)) lab = lab.toUpperCase();
            Paint p = letter || lab.length() == 1 ? text : sub;
            p.setTextSize((lab.length() > 1 ? 14 : 19) * dp);
            if ("shift".equals(k.code) && (shift || capsLock)) p.setColor(0xFF6FA8FF);
            c.drawText(lab, r.centerX(), r.centerY() + 6 * dp, p);
            text.setColor(0xFFF2F2F5);
        }
    }

    // ---------- 触摸 ----------
    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = curX = x; downY = curY = y; downTime = System.currentTimeMillis();
                swiping = zooming = longFired = false; inBar = y < candH;
                if (inBar && x > getWidth() - 2 * barBtnW() && x < getWidth() - barBtnW()) {
                    listener.onBackspace(); tick(); handler.postDelayed(repeatDel, 400);
                } else handler.postDelayed(longPress, 320);
                if (!inBar && !expanded && layout != LAYOUT_SINGLE) { pressedKey = keyAt(x, y); invalidate(); }
                return true;
            case MotionEvent.ACTION_MOVE:
                curX = x; curY = y;
                if (zooming) { invalidate(); return true; }
                if (!swiping && Math.hypot(x - downX, y - downY) > 28 * dp) {
                    swiping = true; handler.removeCallbacks(longPress);
                    if (pressedKey != null) { pressedKey = null; invalidate(); }
                }
                return true;
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(longPress); handler.removeCallbacks(repeatDel);
                Key pk = pressedKey; pressedKey = null;
                if (zooming) {
                    zooming = false;
                    char ch = Decoder.SINGLE_ORDER.charAt(zoomStart + zoomSel());
                    float[] pos = Decoder.keyPos(Decoder.MODE_SINGLE, ch);
                    listener.onTap(new Decoder.Tap(pos[0], 0, ch), ch, Decoder.MODE_SINGLE);
                    tick(); invalidate(); return true;
                }
                if (swiping) { if (expanded) { expanded = false; requestLayout(); } else handleSwipe(x - downX, y - downY); invalidate(); return true; }
                if (inBar) { handleBarTap(x); return true; }
                if (expanded) { handleExpandedTap(x, y); return true; }
                if (layout == LAYOUT_SINGLE) handleStripTap(x);
                else if (pk != null) handleKey(pk, x, y);
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPress); handler.removeCallbacks(repeatDel);
                zooming = swiping = false; pressedKey = null; invalidate();
                return true;
        }
        return true;
    }

    private void tick() { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); }

    private void handleSwipe(float dx, float dy) {
        if (Math.abs(dx) > Math.abs(dy)) {
            if (dx > 0) listener.onSpace();
            else if (-dx > getWidth() * 0.35f) listener.onDeleteWord();
            else listener.onBackspace();
        } else {
            if (dy < 0) {
                if (layout == LAYOUT_SINGLE) { setLayoutMode(LAYOUT_FULL); listener.onModeChanged(LAYOUT_FULL); }
            } else {
                if (layout != LAYOUT_SINGLE) { setLayoutMode(LAYOUT_SINGLE); listener.onModeChanged(LAYOUT_SINGLE); }
                else listener.onHide();
            }
        }
        tick();
    }

    private void handleBarTap(float x) {
        int W = getWidth(); float b = barBtnW();
        tick();
        if (x < b) {
            listener.onLangToggle();
        } else if (x < 2 * b) {
            int nl = layout == LAYOUT_SINGLE ? LAYOUT_FULL : LAYOUT_SINGLE;
            setLayoutMode(nl); listener.onModeChanged(nl);
        } else if (x > W - b) listener.onEnter();
        else if (x > W - 2 * b) { /* 退格已在按下时处理 */ }
        else if (x > W - 3 * b) {
            if (candidates.size() > 3 || expanded) { expanded = !expanded; requestLayout(); invalidate(); }
        } else {
            if (barNote != null) return;
            int i = (int) ((x - 2 * b) / ((W - 5 * b) / 3));
            listener.onCandidate(Math.max(0, Math.min(2, i)));
        }
    }

    private void handleExpandedTap(float x, float y) {
        float top = candH + 3 * dp, ch = 48 * dp, cw = getWidth() / (float) EXP_COLS;
        int r = (int) ((y - top) / ch), col = (int) (x / cw);
        int i = 3 + r * EXP_COLS + col;
        tick();
        expanded = false; requestLayout(); invalidate();
        if (r >= 0 && r < 3 && i < candidates.size()) listener.onCandidate(i);
    }

    private void handleStripTap(float x) {
        float sw = getWidth() / 26f;
        float slot = x / sw - 0.5f;
        int near = Math.max(0, Math.min(25, Math.round(slot)));
        lastTapX = x; lastTapAt = System.currentTimeMillis();
        tick();
        listener.onTap(new Decoder.Tap(slot, 0), Decoder.SINGLE_ORDER.charAt(near), Decoder.MODE_SINGLE);
    }

    private Key keyAt(float x, float y) {
        for (Key k : fullKeys(getWidth())) if (k.r.contains(x, y)) return k;
        return null;
    }

    private void handleKey(Key k, float x, float y) {
        tick();
        switch (k.code) {
            case "shift": {
                long now = System.currentTimeMillis();
                if (now - lastShiftAt < 350) { capsLock = !capsLock; shift = false; }
                else if (capsLock) { capsLock = false; shift = false; }
                else shift = !shift;
                lastShiftAt = now; listener.onShift(); invalidate(); return;
            }
            case "del": listener.onBackspace(); return;
            case "sym": {
                int nl = layout == LAYOUT_SYMBOLS ? LAYOUT_FULL : LAYOUT_SYMBOLS;
                setLayoutMode(nl); listener.onModeChanged(nl); return;
            }
            case "space": listener.onSpace(); return;
            case "enter": listener.onEnter(); return;
        }
        String ch = k.code.substring(1);
        if (layout == LAYOUT_FULL && Character.isLetter(ch.charAt(0))) {
            float kw = getWidth() / 10f, top = candH + 3 * dp;
            float ux = x / kw - 0.5f, uy = (y - top) / rowH - 0.5f;
            listener.onTap(new Decoder.Tap(ux, uy), ch.charAt(0), Decoder.MODE_FULL);
        } else listener.onSymbol(ch);
    }

    public boolean isShift() { return shift; }
    public boolean isCapsLock() { return capsLock; }
    public void consumeShift() { if (shift) { shift = false; invalidate(); } }
}
