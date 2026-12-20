package com.hyunwoo.claudefocus;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Switch;

/** SEED Switch (size 32: 52×32, 썸 26, 안쪽 여백 3, brand 톤). */
final class SeedSwitch extends View {
    interface OnChange { void onChange(boolean checked); }

    private boolean checked;
    private float pos; // 0 = 꺼짐, 1 = 켜짐
    private OnChange listener;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private ValueAnimator anim;

    SeedSwitch(Context c, boolean initial, OnChange l) {
        super(c);
        checked = initial;
        pos = initial ? 1f : 0f;
        listener = l;
        thumb.setColor(Color.WHITE);
        thumb.setShadowLayer(Seed.dp(c, 1), 0, Seed.dp(c, 0.5f), 0x33000000);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // 그림자용
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> toggle());
    }

    boolean isChecked() { return checked; }

    void toggle() { setChecked(!checked, true); }

    void setChecked(boolean v, boolean notify) {
        if (v == checked) return;
        checked = v;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(pos, v ? 1f : 0f);
        anim.setDuration(150);
        anim.addUpdateListener(a -> {
            pos = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
        if (notify && listener != null) listener.onChange(v);
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Seed.dp(getContext(), 52), Seed.dp(getContext(), 32));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float pad = Seed.dp(getContext(), 3);
        float r = Seed.dp(getContext(), 13);
        track.setColor(blend(Seed.SWITCH_OFF, Seed.BG_BRAND_SOLID, pos));
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, h / 2, h / 2, track);
        float cx = pad + r + pos * (w - 2 * pad - 2 * r);
        canvas.drawCircle(cx, h / 2, r, thumb);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(Switch.class.getName());
        info.setCheckable(true);
        info.setChecked(checked);
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        return Color.rgb(Math.round(ar + (br - ar) * t), Math.round(ag + (bg - ag) * t), Math.round(ab + (bb - ab) * t));
    }
}
