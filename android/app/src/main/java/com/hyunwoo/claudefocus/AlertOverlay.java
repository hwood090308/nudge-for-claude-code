package com.hyunwoo.claudefocus;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import static com.hyunwoo.claudefocus.Seed.*;

/**
 * 다른 앱 위에 화면 전체를 덮는 창. 띄우면서 재생 중인 영상·음악을 멈추고,
 * "확인했어요"를 눌러야 닫힌다. 메인 스레드에서만 부른다.
 *
 * 멈추는 방법은 세 단계다.
 * 1) 일시정지 미디어 키 (유튜브처럼 미디어 세션이 있는 앱)
 * 2) 오디오 포커스를 영구로 가져오기 (포커스를 지키는 앱은 스스로 멈춤)
 * 3) 그래도 소리가 나면 덮는 동안 미디어 소리를 끄기 (릴스·틱톡처럼 1, 2를 무시하는 앱)
 */
final class AlertOverlay {
    private static View root;
    private static TextView titleView, bodyView;
    private static AudioFocusRequest focus;
    private static final Handler main = new Handler(Looper.getMainLooper());

    private AlertOverlay() {}

    static boolean canShow(Context c) {
        return Settings.canDrawOverlays(c);
    }

    static void show(Context ctx, String title, String body) {
        pauseMedia(ctx);
        if (!canShow(ctx)) return;
        if (root != null) { // 이미 떠 있으면 내용만 바꾼다
            titleView.setText(title);
            bodyView.setText(body);
            return;
        }
        WindowManager wm = ctx.getSystemService(WindowManager.class);

        FrameLayout frame = new FrameLayout(ctx);
        frame.setBackgroundColor(BG_LAYER_DEFAULT);
        frame.setClickable(true); // 아래 앱으로 터치가 새지 않게

        // 가운데: 아이콘, 제목, 설명
        LinearLayout center = new LinearLayout(ctx);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        center.setPadding(dp(ctx, 24), 0, dp(ctx, 24), dp(ctx, 80));

        TextView mark = text(ctx, "✓", 36, BOLD, BG_BRAND_SOLID);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(BG_BRAND_WEAK);
        mark.setBackground(circle);
        int size = dp(ctx, 80);
        center.addView(mark, new LinearLayout.LayoutParams(size, size));

        titleView = text(ctx, title, T10, BOLD, FG_NEUTRAL);
        titleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = dp(ctx, 24);
        center.addView(titleView, tp);

        bodyView = text(ctx, body, T5, REGULAR, FG_NEUTRAL_MUTED);
        bodyView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.topMargin = dp(ctx, 8);
        center.addView(bodyView, bp);

        TextView hint = badge(ctx, "영상을 멈춰 뒀어요", Tone.NEUTRAL);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
        hp.topMargin = dp(ctx, 20);
        center.addView(hint, hp);

        frame.addView(center, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

        // 아래: 큰 버튼 (화면 아래 여백 56)
        TextView ok = button(ctx, "확인했어요", Variant.BRAND_SOLID, 52, null);
        setEnabled(ok, false); // 화면이 뜨는 순간의 우연한 터치로 닫히지 않게 잠깐 막는다
        final long shownAt = SystemClock.uptimeMillis();
        main.postDelayed(() -> setEnabled(ok, true), 1200);
        ok.setOnClickListener(v -> {
            if (SystemClock.uptimeMillis() - shownAt > 1000) hide(ctx);
        });
        FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(-1, dp(ctx, 52), Gravity.BOTTOM);
        op.setMargins(dp(ctx, GUTTER), 0, dp(ctx, GUTTER), dp(ctx, 56));
        frame.addView(ok, op);

        // 뒤로 가기 키가 아래의 영상 앱으로 가지 않게 이 창이 먹는다.
        frame.setFocusableInTouchMode(true);
        frame.setOnKeyListener((v, keyCode, e) -> keyCode == KeyEvent.KEYCODE_BACK);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        try {
            wm.addView(frame, lp);
            root = frame;
            frame.requestFocus();
        } catch (Exception e) {
            root = null;
        }
    }

    static void hide(Context ctx) {
        if (root != null) {
            try {
                ctx.getSystemService(WindowManager.class).removeView(root);
            } catch (Exception ignored) {
            }
            root = null;
        }
        AudioManager am = ctx.getSystemService(AudioManager.class);
        if (focus != null && am != null) {
            am.abandonAudioFocusRequest(focus);
            focus = null;
        }
        restoreVolume(ctx);
    }

    /** 덮는 화면 때문에 꺼 둔 미디어 소리를 되돌린다. 앱이 중간에 죽었어도 다음 실행 때 되돌린다. */
    static void restoreVolume(Context ctx) {
        if (!Prefs.mutedByUs(ctx)) return;
        if (root != null) return; // 아직 덮고 있는 중
        AudioManager am = ctx.getSystemService(AudioManager.class);
        if (am != null) {
            try {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            } catch (Exception ignored) {
            }
        }
        Prefs.setMutedByUs(ctx, false);
    }

    private static void pauseMedia(Context ctx) {
        AudioManager am = ctx.getSystemService(AudioManager.class);
        if (am == null) return;
        if (am.isMusicActive()) {
            long now = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        }
        if (focus == null) {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setOnAudioFocusChangeListener(change -> { })
                    .build();
            am.requestAudioFocus(focus);
        }
        // 멈춤 신호를 무시하고 계속 재생하는 앱이면 덮는 동안만 소리를 끈다.
        main.postDelayed(() -> {
            if (root == null || !Prefs.muteOn(ctx) || Prefs.mutedByUs(ctx)) return;
            if (am.isMusicActive()) {
                try {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
                    Prefs.setMutedByUs(ctx, true);
                } catch (Exception ignored) { // 방해 금지 모드 등에서 거부될 수 있다
                }
            }
        }, 1000);
    }
}
