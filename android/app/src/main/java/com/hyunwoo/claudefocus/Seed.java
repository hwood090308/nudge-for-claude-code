package com.hyunwoo.claudefocus;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * SEED Design(당근, Apache-2.0, github.com/daangn/seed-design)의 라이트 테마 토큰 값을
 * 안드로이드 기본 뷰에 옮겨 쓰기 위한 도우미. 값은 seed-design.io 문서 기준.
 */
final class Seed {
    private Seed() {}

    // ---------- 색 ----------
    static final int FG_NEUTRAL = 0xFF1A1C20;        // gray-1000
    static final int FG_NEUTRAL_MUTED = 0xFF555D6D;  // gray-800
    static final int FG_NEUTRAL_SUBTLE = 0xFF868B94; // gray-700
    static final int FG_PLACEHOLDER = 0xFFB0B3BA;    // gray-600
    static final int FG_BRAND = 0xFFFF6600;          // carrot-600
    static final int FG_POSITIVE = 0xFF079171;
    static final int FG_CRITICAL = 0xFFFA342C;
    static final int FG_WARNING = 0xFF9B7821;
    static final int ON_SOLID = 0xFFFFFFFF;

    static final int BG_LAYER_DEFAULT = 0xFFFFFFFF;
    static final int BG_LAYER_BASEMENT = 0xFFF3F4F5; // gray-200
    static final int BG_NEUTRAL_MUTED = 0xFFF7F8F9;  // gray-100
    static final int BG_NEUTRAL_WEAK = 0xFFF3F4F5;
    static final int BG_NEUTRAL_WEAK_PRESSED = 0xFFEEEFF1;
    static final int BG_NEUTRAL_SOLID = 0xFF2A3038;
    static final int BG_NEUTRAL_SOLID_PRESSED = 0xFF555D6D;
    static final int BG_BRAND_SOLID = 0xFFFF6600;
    static final int BG_BRAND_SOLID_PRESSED = 0xFFE14D00;
    static final int BG_BRAND_WEAK = 0xFFFFF2EC;
    static final int BG_POSITIVE_WEAK = 0xFFEDFAF6;
    static final int BG_CRITICAL_WEAK = 0xFFFDF0F0;
    static final int BG_WARNING_WEAK = 0xFFFFF7DE;
    static final int BG_CHIP_UNSELECTED = 0x0D14273B; // neutral-weak-alpha
    static final int SWITCH_OFF = 0xFFB0B3BA;

    static final int STROKE_NEUTRAL_WEAK = 0x23000F33;  // 카드·입력창 테두리
    static final int STROKE_NEUTRAL_MUTED = 0x10000000; // 구분선

    // ---------- 글자 (sp, 줄 높이 px@1x) ----------
    static final int T2 = 12, T3 = 13, T4 = 14, T5 = 16, T6 = 18, T7 = 20, T10 = 26;

    static int lineHeightFor(int size) {
        switch (size) {
            case 11: return 15;
            case 12: return 16;
            case 13: return 18;
            case 14: return 19;
            case 16: return 22;
            case 18: return 24;
            case 20: return 27;
            case 22: return 30;
            case 24: return 32;
            case 26: return 35;
            default: return Math.round(size * 1.35f);
        }
    }

    static final int REGULAR = 400, MEDIUM = 500, BOLD = 700;

    static Typeface typeface(int weight) {
        if (Build.VERSION.SDK_INT >= 28) return Typeface.create(Typeface.DEFAULT, weight, false);
        if (weight >= 700) return Typeface.DEFAULT_BOLD;
        if (weight >= 500) return Typeface.create("sans-serif-medium", Typeface.NORMAL);
        return Typeface.DEFAULT;
    }

    static TextView text(Context c, String s, int size, int weight, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTypeface(typeface(weight));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= 28) {
            t.setLineHeight(Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, lineHeightFor(size),
                    c.getResources().getDisplayMetrics())));
        }
        return t;
    }

    // ---------- 크기 ----------
    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static final int GUTTER = 16; // spacing-x.global-gutter

    // ---------- 배경 ----------
    static GradientDrawable rect(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    static GradientDrawable outline(int fill, int stroke, int strokePx, float radiusPx) {
        GradientDrawable d = rect(fill, radiusPx);
        d.setStroke(strokePx, stroke);
        return d;
    }

    static Drawable pressable(int normal, int pressed, float radiusPx) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, rect(pressed, radiusPx));
        s.addState(new int[]{-android.R.attr.state_enabled}, rect(normal, radiusPx));
        s.addState(new int[]{}, rect(normal, radiusPx));
        return s;
    }

    // ---------- 버튼 (Action Button) ----------
    enum Variant { BRAND_SOLID, NEUTRAL_SOLID, NEUTRAL_WEAK, CRITICAL_WEAK }

    /** large: 높이 52, medium: 높이 40, small: 높이 32(둥근 알약). */
    static TextView button(Context c, String label, Variant v, int heightDp, View.OnClickListener l) {
        int bg, pressed, fg;
        switch (v) {
            case BRAND_SOLID: bg = BG_BRAND_SOLID; pressed = BG_BRAND_SOLID_PRESSED; fg = ON_SOLID; break;
            case NEUTRAL_SOLID: bg = BG_NEUTRAL_SOLID; pressed = BG_NEUTRAL_SOLID_PRESSED; fg = ON_SOLID; break;
            case CRITICAL_WEAK: bg = BG_CRITICAL_WEAK; pressed = 0xFFFBE2E1; fg = FG_CRITICAL; break;
            default: bg = BG_NEUTRAL_WEAK; pressed = BG_NEUTRAL_WEAK_PRESSED; fg = FG_NEUTRAL; break;
        }
        int size = heightDp >= 52 ? T5 : T4;
        TextView b = text(c, label, size, BOLD, fg);
        b.setGravity(Gravity.CENTER);
        float radius = heightDp <= 32 ? dp(c, heightDp) / 2f : dp(c, 10);
        b.setBackground(pressable(bg, pressed, radius));
        int padX = heightDp <= 32 ? 14 : 20;
        b.setPadding(dp(c, padX), 0, dp(c, padX), 0);
        b.setMinHeight(dp(c, heightDp));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(l);
        return b;
    }

    static void setEnabled(TextView b, boolean enabled) {
        b.setEnabled(enabled);
        b.setAlpha(enabled ? 1f : 0.38f);
    }

    // ---------- 칩 (Chip, solid, medium) ----------
    static TextView chip(Context c, String label, boolean selected, View.OnClickListener l) {
        TextView t = text(c, label, T4, MEDIUM, selected ? ON_SOLID : FG_NEUTRAL);
        t.setGravity(Gravity.CENTER);
        float r = dp(c, 18);
        t.setBackground(selected ? rect(BG_NEUTRAL_SOLID, r) : pressable(BG_CHIP_UNSELECTED, 0x1A14273B, r));
        t.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        t.setMinHeight(dp(c, 36));
        t.setMinWidth(dp(c, 48));
        t.setOnClickListener(l);
        return t;
    }

    // ---------- 배지 ----------
    enum Tone { POSITIVE, WARNING, CRITICAL, NEUTRAL, BRAND }

    static TextView badge(Context c, String label, Tone tone) {
        int bg, fg;
        switch (tone) {
            case POSITIVE: bg = BG_POSITIVE_WEAK; fg = FG_POSITIVE; break;
            case WARNING: bg = BG_WARNING_WEAK; fg = FG_WARNING; break;
            case CRITICAL: bg = BG_CRITICAL_WEAK; fg = FG_CRITICAL; break;
            case BRAND: bg = BG_BRAND_WEAK; fg = FG_BRAND; break;
            default: bg = BG_NEUTRAL_WEAK; fg = FG_NEUTRAL_MUTED; break;
        }
        TextView t = text(c, label, T2, BOLD, fg);
        t.setBackground(rect(bg, dp(c, 4)));
        t.setPadding(dp(c, 6), dp(c, 3), dp(c, 6), dp(c, 3));
        return t;
    }

    // ---------- 목록 ----------

    /** 섹션 사이 회색 띠 (bg.layer-basement). */
    static View sectionGap(Context c) {
        View v = new View(c);
        v.setBackgroundColor(BG_LAYER_BASEMENT);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(c, 8)));
        return v;
    }

    static TextView sectionTitle(Context c, String s) {
        TextView t = text(c, s, T6, BOLD, FG_NEUTRAL);
        t.setPadding(dp(c, GUTTER), dp(c, 20), dp(c, GUTTER), dp(c, 4));
        return t;
    }

    /**
     * 목록 한 줄: 왼쪽에 제목과 설명, 오른쪽에 trailing 뷰.
     * click이 있으면 줄 전체가 눌린다.
     */
    static LinearLayout listItem(Context c, String title, String detail, View trailing, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, GUTTER), dp(c, 12), dp(c, GUTTER), dp(c, 12));
        row.setMinimumHeight(dp(c, 56));
        if (click != null) {
            row.setBackground(pressable(BG_LAYER_DEFAULT, BG_NEUTRAL_WEAK_PRESSED, 0));
            row.setOnClickListener(click);
        }

        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(c, title, T5, REGULAR, FG_NEUTRAL);
        body.addView(t);
        if (detail != null) {
            TextView d = text(c, detail, T3, REGULAR, FG_NEUTRAL_SUBTLE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = dp(c, 2);
            body.addView(d, lp);
        }
        row.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));
        if (trailing != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = dp(c, 12);
            row.addView(trailing, lp);
        }
        return row;
    }

    static TextView chevron(Context c) {
        TextView t = text(c, "›", T7, REGULAR, FG_PLACEHOLDER);
        return t;
    }

    static ColorStateList tint(int color) { return ColorStateList.valueOf(color); }
}
