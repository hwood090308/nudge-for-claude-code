package com.hyunwoo.claudefocus;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import static com.hyunwoo.claudefocus.Seed.*;

public class MainActivity extends Activity {
    private LinearLayout col;
    private TextView statusBadge, statusDetail;
    private LinearLayout chipRow;
    private FrameLayout overlayTrail, notifTrail, batteryTrail;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            handler.postDelayed(this, 1500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ListenService.createChannels(this);
        AlertOverlay.restoreVolume(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG_LAYER_DEFAULT);
        scroll.setFillViewport(true);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(col);
        // targetSdk 35부터는 화면 끝까지 그려지므로 시스템 바만큼 띄운다.
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets sb = insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(sb.left, sb.top, sb.right, sb.bottom);
            return insets;
        });
        setContentView(scroll);
        lightSystemBars();

        if (Prefs.code(this) != null) ListenService.start(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    // ---------- 화면 ----------

    private void render() {
        col.removeAllViews();
        boolean connected = Prefs.code(this) != null;

        // 큰 제목 (screenTitle: t10 bold)
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(dp(this, GUTTER), dp(this, 20), dp(this, GUTTER), 0);
        titleRow.addView(text(this, "Nudge", T10, BOLD, FG_NEUTRAL));
        TextView forCc = badge(this, "for Claude Code", Tone.BRAND);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-2, -2);
        fp.leftMargin = dp(this, 8);
        titleRow.addView(forCc, fp);
        col.addView(titleRow);
        TextView sub = text(this, "PC에서 Claude 작업이 끝나면 화면을 덮고 영상을 멈춰요", T4, REGULAR, FG_NEUTRAL_SUBTLE);
        sub.setPadding(dp(this, GUTTER), dp(this, 6), dp(this, GUTTER), dp(this, 20));
        col.addView(sub);

        col.addView(connected ? connectedCard() : connectCard());

        col.addView(sectionGap(this));
        col.addView(sectionTitle(this, "알림"));
        col.addView(thresholdItem());
        col.addView(listItem(this, "화면 덮기", "끄면 알림만 와요",
                new SeedSwitch(this, Prefs.overlayOn(this), v -> Prefs.setOverlayOn(this, v)), null));
        col.addView(listItem(this, "덮는 동안 소리 끄기",
                "멈춤 신호를 무시하는 앱(릴스 등)도 화면을 덮는 동안 조용해져요",
                new SeedSwitch(this, Prefs.muteOn(this), v -> Prefs.setMuteOn(this, v)), null));
        col.addView(listItem(this, "덮는 화면 미리 보기", null, chevron(this), v -> preview()));

        col.addView(sectionGap(this));
        col.addView(sectionTitle(this, "권한"));
        overlayTrail = new FrameLayout(this);
        col.addView(listItem(this, "다른 앱 위에 표시", "화면을 덮으려면 꼭 필요해요", overlayTrail,
                v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))));
        notifTrail = new FrameLayout(this);
        col.addView(listItem(this, "알림", "화면이 꺼져 있을 때는 알림으로 알려요", notifTrail, v -> askNotif()));
        batteryTrail = new FrameLayout(this);
        col.addView(listItem(this, "배터리 최적화 제외", "오래 켜 둬도 연결이 끊기지 않게 해요", batteryTrail, v -> askBattery()));

        if (connected) {
            col.addView(sectionGap(this));
            col.addView(sectionTitle(this, "연결"));
            col.addView(listItem(this, "PC에 연결 신호 다시 보내기", "PC에서 nudge pair를 실행한 뒤 눌러요", chevron(this), v -> resendPair()));
            LinearLayout dis = listItem(this, "연결 끊기", null, null, v -> disconnect());
            ((TextView) ((LinearLayout) dis.getChildAt(0)).getChildAt(0)).setTextColor(FG_CRITICAL);
            col.addView(dis);
        }

        TextView foot = text(this, "UI: SEED Design (Apache-2.0) 토큰 사용", T2, REGULAR, FG_PLACEHOLDER);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(this, 32), 0, dp(this, 56));
        col.addView(foot);

        refreshStatus();
    }

    /** 연결 전: 코드 입력 카드. */
    private View connectCard() {
        LinearLayout card = card();
        statusBadge = badge(this, "연결 안 됨", Tone.CRITICAL);
        card.addView(wrap(statusBadge));
        TextView h = text(this, "PC에 나온 연결 코드를 넣어 주세요", T6, BOLD, FG_NEUTRAL);
        h.setPadding(0, dp(this, 10), 0, 0);
        card.addView(h);
        statusDetail = text(this, "PC에서 Nudge를 설치하면 코드가 보여요. 다시 보려면 nudge code", T3, REGULAR, FG_NEUTRAL_SUBTLE);
        statusDetail.setPadding(0, dp(this, 6), 0, dp(this, 16));
        card.addView(statusDetail);

        EditText input = new EditText(this);
        input.setHint("ABCD-EFGH-JKLM");
        input.setHintTextColor(FG_PLACEHOLDER);
        input.setTextColor(FG_NEUTRAL);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, T6);
        input.setTypeface(Typeface.MONOSPACE);
        input.setLetterSpacing(0.05f);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(20)});
        input.setBackground(outline(BG_LAYER_DEFAULT, STROKE_NEUTRAL_WEAK, dp(this, 1), dp(this, 10)));
        input.setPadding(dp(this, 16), 0, dp(this, 16), 0);
        input.setOnFocusChangeListener((v, f) -> input.setBackground(outline(BG_LAYER_DEFAULT,
                f ? FG_NEUTRAL : STROKE_NEUTRAL_WEAK, dp(this, f ? 2 : 1), dp(this, 10))));
        card.addView(input, new LinearLayout.LayoutParams(-1, dp(this, 52)));

        TextView go = button(this, "연결하기", Variant.BRAND_SOLID, 52, v -> connect(input.getText().toString()));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(this, 52));
        lp.topMargin = dp(this, 12);
        card.addView(go, lp);
        return card;
    }

    /** 연결 후: 상태 카드. */
    private View connectedCard() {
        LinearLayout card = card();
        statusBadge = badge(this, "", Tone.NEUTRAL);
        card.addView(wrap(statusBadge));
        TextView code = text(this, Prefs.code(this), T7, BOLD, FG_NEUTRAL);
        code.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        code.setPadding(0, dp(this, 10), 0, 0);
        card.addView(code);
        statusDetail = text(this, "", T3, REGULAR, FG_NEUTRAL_SUBTLE);
        statusDetail.setPadding(0, dp(this, 6), 0, 0);
        card.addView(statusDetail);
        return card;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rect(BG_NEUTRAL_MUTED, dp(this, 16)));
        card.setPadding(dp(this, 20), dp(this, 20), dp(this, 20), dp(this, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(this, GUTTER), 0, dp(this, GUTTER), dp(this, 24));
        card.setLayoutParams(lp);
        return card;
    }

    private View wrap(View v) {
        LinearLayout l = new LinearLayout(this);
        l.addView(v, new LinearLayout.LayoutParams(-2, -2));
        return l;
    }

    private View thresholdItem() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(this, 12), 0, dp(this, 12));
        TextView t = text(this, "알림 기준", T5, REGULAR, FG_NEUTRAL);
        t.setPadding(dp(this, GUTTER), 0, dp(this, GUTTER), 0);
        box.addView(t);
        TextView d = text(this, "이보다 빨리 끝난 작업은 알리지 않아요", T3, REGULAR, FG_NEUTRAL_SUBTLE);
        d.setPadding(dp(this, GUTTER), dp(this, 2), dp(this, GUTTER), dp(this, 12));
        box.addView(d);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chipRow = new LinearLayout(this);
        chipRow.setPadding(dp(this, GUTTER), 0, dp(this, GUTTER), 0);
        hs.addView(chipRow);
        box.addView(hs);
        fillChips();
        return box;
    }

    private void fillChips() {
        chipRow.removeAllViews();
        int cur = Prefs.minSeconds(this);
        for (int i = 0; i < Prefs.MIN_CHOICES.length; i++) {
            int sec = Prefs.MIN_CHOICES[i];
            TextView c = chip(this, Prefs.label(sec), sec == cur, v -> {
                Prefs.setMinSeconds(this, sec);
                fillChips();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(this, 36));
            if (i > 0) lp.leftMargin = dp(this, 8);
            chipRow.addView(c, lp);
        }
    }

    private void refreshStatus() {
        if (statusBadge == null) return;
        if (Prefs.code(this) != null) {
            boolean ok = Prefs.confirmed(this);
            String s = Prefs.status(this);
            boolean live = s.startsWith("연결됨");
            Tone tone = ok && live ? Tone.POSITIVE : (live ? Tone.WARNING : Tone.NEUTRAL);
            String label = ok && live ? "연결됨" : (live ? "PC 확인 전" : "연결 중");
            setBadge(statusBadge, label, tone);
            statusDetail.setText(ok ? s : s + "\nPC에서 연결 확인을 아직 못 받았어요");
        }
        setTrail(overlayTrail, AlertOverlay.canShow(this));
        boolean notifOk = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        setTrail(notifTrail, notifOk);
        PowerManager pm = getSystemService(PowerManager.class);
        setTrail(batteryTrail, pm != null && pm.isIgnoringBatteryOptimizations(getPackageName()));
    }

    private void setBadge(TextView b, String label, Tone tone) {
        TextView fresh = badge(this, label, tone);
        b.setText(label);
        b.setTextColor(fresh.getCurrentTextColor());
        b.setBackground(fresh.getBackground());
    }

    private void setTrail(FrameLayout f, boolean ok) {
        if (f == null) return;
        Object tag = f.getTag();
        if (tag != null && (Boolean) tag == ok) return;
        f.setTag(ok);
        f.removeAllViews();
        f.addView(ok ? badge(this, "허용됨", Tone.POSITIVE) : badge(this, "허용하기", Tone.BRAND));
    }

    // ---------- 동작 ----------

    private void connect(String raw) {
        String norm = Prefs.normalize(raw.trim());
        if (norm.length() != 12) {
            toast("코드는 영문·숫자 12자예요. 다시 확인해 주세요.");
            return;
        }
        String pretty = (norm.substring(0, 4) + "-" + norm.substring(4, 8) + "-" + norm.substring(8)).toUpperCase();
        ListenService.stop(this);
        Prefs.setCode(this, pretty);
        Prefs.setStatus(this, "연결하는 중…");
        ListenService.start(this);
        toast(AlertOverlay.canShow(this) ? "연결 신호를 보냈어요. PC 화면을 확인해 보세요."
                : "연결 중이에요. '다른 앱 위에 표시' 권한도 켜 주세요.");
        render();
    }

    private void disconnect() {
        ListenService.stop(this);
        Prefs.clearConnection(this);
        render();
    }

    private void preview() {
        if (!AlertOverlay.canShow(this)) {
            toast("먼저 '다른 앱 위에 표시' 권한을 켜 주세요.");
            return;
        }
        AlertOverlay.show(getApplicationContext(), "Claude 작업이 끝났어요", "미리 보기예요 · 3분 20초 동안 일했어요");
    }

    private void askNotif() {
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    private void askBattery() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private void resendPair() {
        new Thread(() -> {
            String msg;
            try {
                ListenService.sendPair(this);
                msg = "보냈어요. PC 화면을 확인해 보세요.";
            } catch (Exception e) {
                msg = "보내지 못했어요: " + e.getMessage();
            }
            String m = msg;
            runOnUiThread(() -> toast(m));
        }).start();
    }

    private void lightSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                int f = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(f, f);
            }
        } else {
            getWindow().setStatusBarColor(BG_LAYER_DEFAULT);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
