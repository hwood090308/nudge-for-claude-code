package com.hyunwoo.claudefocus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 중계 서버(ntfy)의 토픽에 계속 연결해 두고, PC에서 온 알림을 받으면
 * 알림을 띄우고 화면이 켜져 있으면 덮는 화면을 띄운다.
 */
public class ListenService extends Service {
    static final String CH_STATUS = "status";
    static final String CH_ALERT = "alert";
    private static final int NOTIF_STATUS = 1;
    private static final int NOTIF_ALERT = 2;
    /** 오래 끊겨 있다가 다시 연결됐을 때 지난 알림으로 화면을 덮지 않게 한다. */
    private static final long STALE_SEC = 10 * 60;

    private volatile boolean running;
    private volatile HttpURLConnection conn;
    private Thread worker;
    private final Handler main = new Handler(Looper.getMainLooper());

    static void start(Context c) {
        if (Prefs.code(c) == null) return;
        c.startForegroundService(new Intent(c, ListenService.class));
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, ListenService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels(this);
        AlertOverlay.restoreVolume(this); // 지난번에 꺼 둔 소리가 남아 있으면 되돌린다
        Notification n = statusNotification("연결하는 중…");
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_STATUS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_STATUS, n);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (Prefs.code(this) == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (worker == null) {
            running = true;
            worker = new Thread(this::loop, "cf-listen");
            worker.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        HttpURLConnection c = conn;
        if (c != null) c.disconnect();
        if (worker != null) worker.interrupt();
        setStatus("꺼져 있음");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    // ---------- 연결 루프 ----------

    private void loop() {
        long backoff = 2000;
        long sinceStart = System.currentTimeMillis() / 1000 - 30;
        while (running) {
            String topic = Prefs.topic(this);
            if (topic == null) break;
            try {
                if (!Prefs.pairSent(this)) {
                    sendPair(this);
                }
                String last = Prefs.lastId(this);
                String since = last != null ? last : String.valueOf(sinceStart);
                URL url = new URL(Prefs.RELAY + "/" + topic + "/json?since=" + since);
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                conn = c;
                c.setConnectTimeout(15000);
                c.setReadTimeout(120000); // 서버가 약 45초마다 keepalive를 보낸다
                c.setRequestProperty("User-Agent", "claude-focus-android");
                if (c.getResponseCode() / 100 != 2) throw new Exception("HTTP " + c.getResponseCode());
                BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while (running && (line = r.readLine()) != null) {
                    backoff = 2000;
                    handleLine(line);
                }
                c.disconnect();
            } catch (Exception e) {
                if (!running) break;
                setStatus("다시 연결하는 중… (" + e.getClass().getSimpleName() + ")");
            }
            if (!running) break;
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException ie) {
                break;
            }
            backoff = Math.min(backoff * 2, 60000);
        }
    }

    private void handleLine(String line) {
        try {
            JSONObject o = new JSONObject(line);
            String ev = o.optString("event");
            if ("open".equals(ev) || "keepalive".equals(ev)) {
                setStatus(Prefs.confirmed(this) ? "연결됨 · 알림 기다리는 중" : "연결됨 · PC 확인 기다리는 중");
                return;
            }
            if (!"message".equals(ev)) return;
            Prefs.setLastId(this, o.optString("id"));
            long time = o.optLong("time");
            JSONObject m = new JSONObject(o.optString("message", "{}"));
            if (!"pc".equals(m.optString("from"))) return; // 내가 보낸 pair 메시지 등
            String type = m.optString("type");
            String title = m.optString("title", "Claude");
            String body = m.optString("body", "");
            boolean fresh = System.currentTimeMillis() / 1000 - time < STALE_SEC;
            switch (type) {
                case "paired":
                    Prefs.setConfirmed(this);
                    setStatus("연결됨 · 알림 기다리는 중");
                    notifyAlert(title, body);
                    break;
                case "done":
                case "attention":
                    Prefs.setConfirmed(this);
                    // PC는 10초 넘게 걸린 작업을 모두 보낸다. 폰에서 정한 기준보다 짧으면 조용히 넘긴다.
                    if (m.optLong("dur") < Prefs.minSeconds(this)) break;
                    notifyAlert(title, body);
                    if (fresh && Prefs.overlayOn(this)) showOverlay(title, body);
                    break;
                case "test":
                    Prefs.setConfirmed(this);
                    notifyAlert(title, body);
                    if (fresh && Prefs.overlayOn(this)) showOverlay(title, body);
                    break;
                default:
                    break;
            }
        } catch (Exception ignored) {
        }
    }

    private void showOverlay(String title, String body) {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return; // 화면이 꺼져 있으면 알림만
        main.post(() -> AlertOverlay.show(getApplicationContext(), title, body));
    }

    /** PC 설치 프로그램이 기다리는 "연결 신호". */
    static void sendPair(Context ctx) throws Exception {
        String topic = Prefs.topic(ctx);
        if (topic == null) return;
        JSONObject o = new JSONObject();
        o.put("type", "pair");
        o.put("from", "phone");
        o.put("device", Build.MANUFACTURER + " " + Build.MODEL);
        HttpURLConnection c = (HttpURLConnection) new URL(Prefs.RELAY + "/" + topic).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("User-Agent", "claude-focus-android");
        try (OutputStream os = c.getOutputStream()) {
            os.write(o.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        c.disconnect();
        if (code / 100 != 2) throw new Exception("HTTP " + code);
        Prefs.setPairSent(ctx, true);
    }

    // ---------- 알림 ----------

    static void createChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel s = new NotificationChannel(CH_STATUS, "연결 상태", NotificationManager.IMPORTANCE_MIN);
        s.setShowBadge(false);
        nm.createNotificationChannel(s);
        NotificationChannel a = new NotificationChannel(CH_ALERT, "Claude 작업 알림", NotificationManager.IMPORTANCE_HIGH);
        a.enableVibration(true);
        nm.createNotificationChannel(a);
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification statusNotification(String text) {
        return new Notification.Builder(this, CH_STATUS)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Claude Focus")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(openApp())
                .build();
    }

    private void setStatus(String s) {
        if (s.equals(Prefs.status(this))) return;
        Prefs.setStatus(this, s);
        if (running) {
            getSystemService(NotificationManager.class).notify(NOTIF_STATUS, statusNotification(s));
        }
    }

    private void notifyAlert(String title, String body) {
        Notification n = new Notification.Builder(this, CH_ALERT)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(openApp())
                .build();
        try {
            getSystemService(NotificationManager.class).notify(NOTIF_ALERT, n);
        } catch (SecurityException ignored) { // 알림 권한이 없을 때
        }
    }
}
