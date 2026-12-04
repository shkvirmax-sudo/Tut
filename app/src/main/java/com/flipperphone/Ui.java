package com.flipperphone;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Невеликий набір помічників для побудови інтерфейсу без XML і зовнішніх бібліотек. */
final class Ui {
    static final int BG = 0xFF0F1012, PANEL = 0xFF17181B, LINE = 0xFF2A2C32, BTN = 0xFF24262C,
            TXT = 0xFFE8E6E1, MUT = 0xFFA09D95, ACC = 0xFFFF8A00, OK = 0xFF4ADE80, BAD = 0xFFF87171, WARN = 0xFFF2D98A;

    private Ui() {}

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable box(Context c, int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static Button button(Context c, String label, boolean primary, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(primary ? 0xFF1A0B00 : TXT);
        b.setBackground(box(c, primary ? ACC : BTN, primary ? ACC : 0xFF373A42, 10));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        b.setOnClickListener(l);
        return b;
    }

    static EditText input(Context c, String hint, String value) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextSize(15);
        e.setTextColor(TXT);
        e.setHintTextColor(0xFF6D6A63);
        e.setBackground(box(c, BG, 0xFF33363D, 8));
        e.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        e.setMinWidth(dp(c, 90));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return e;
    }

    static CheckBox check(Context c, String label) {
        CheckBox cb = new CheckBox(c);
        cb.setText(label);
        cb.setTextColor(MUT);
        cb.setTextSize(13);
        return cb;
    }

    static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h, int topDp, Context c) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(c, topDp);
        return p;
    }

    /** Картка із заголовком; вміст додається в повернутий LinearLayout. */
    static LinearLayout card(Context c, String title) {
        LinearLayout l = col(c);
        l.setBackground(box(c, PANEL, LINE, 12));
        l.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 14));
        if (title != null && !title.isEmpty()) {
            TextView t = text(c, title.toUpperCase(), 12, MUT, true);
            t.setLetterSpacing(0.08f);
            l.addView(t, lp(-1, -2, 0, c));
        }
        return l;
    }

    static void add(LinearLayout parent, View v, int topDp) {
        parent.addView(v, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, topDp, parent.getContext()));
    }

    static void addWrap(LinearLayout parent, View v, int topDp) {
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, topDp, parent.getContext());
        parent.addView(v, p);
    }

    /** Рядок, що переносить елементи на нову лінію. */
    static final class Flow extends ViewGroup {
        private final int gap;

        Flow(Context c) {
            super(c);
            gap = dp(c, 8);
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int maxW = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                if (ch.getVisibility() == GONE) continue;
                measureChild(ch, MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int cw = ch.getMeasuredWidth(), chh = ch.getMeasuredHeight();
                if (x > 0 && x + cw > maxW) { x = 0; y += rowH + gap; rowH = 0; }
                x += cw + gap;
                rowH = Math.max(rowH, chh);
            }
            setMeasuredDimension(resolveSize(maxW + getPaddingLeft() + getPaddingRight(), wSpec),
                    resolveSize(y + rowH + getPaddingTop() + getPaddingBottom(), hSpec));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int maxW = r - l - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                if (ch.getVisibility() == GONE) continue;
                int cw = ch.getMeasuredWidth(), chh = ch.getMeasuredHeight();
                if (x > 0 && x + cw > maxW) { x = 0; y += rowH + gap; rowH = 0; }
                ch.layout(getPaddingLeft() + x, getPaddingTop() + y, getPaddingLeft() + x + cw, getPaddingTop() + y + chh);
                x += cw + gap;
                rowH = Math.max(rowH, chh);
            }
        }
    }

    static Flow flow(Context c, View... views) {
        Flow f = new Flow(c);
        for (View v : views) f.addView(v, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return f;
    }

    /** Область виводу з моноширинним шрифтом і автопрокруткою. Викликати лише з UI-потоку. */
    static final class Out extends ScrollView {
        private final TextView tv;
        private final StringBuilder sb = new StringBuilder();
        private final int maxPx;

        Out(Context c, int maxHeightDp) {
            super(c);
            maxPx = dp(c, maxHeightDp);
            tv = new TextView(c);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextSize(12);
            tv.setTextColor(0xFFD7D5CF);
            tv.setTextIsSelectable(true);
            tv.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
            setBackground(box(c, 0xFF0B0C0E, LINE, 8));
            setMinimumHeight(dp(c, 56));
            addView(tv);
            setOnTouchListener((v, e) -> {
                if (e.getAction() == MotionEvent.ACTION_DOWN && v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                return false;
            });
        }

        @Override
        protected void onMeasure(int w, int h) {
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.AT_MOST));
        }

        void set(String s) { sb.setLength(0); sb.append(s); flush(); }

        void add(String s) {
            sb.append(s);
            if (sb.length() > 24000) sb.delete(0, sb.length() - 16000);
            flush();
        }

        private void flush() {
            tv.setText(sb);
            post(() -> fullScroll(View.FOCUS_DOWN));
        }
    }

    static Out out(Context c, int maxHeightDp) { return new Out(c, maxHeightDp); }

    static TextView warn(Context c, String s) { return text(c, s, 13, WARN, false); }
    static TextView muted(Context c, String s) { return text(c, s, 13, MUT, false); }

    static View center(View v) {
        if (v.getLayoutParams() instanceof LinearLayout.LayoutParams) ((LinearLayout.LayoutParams) v.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
        return v;
    }
}
