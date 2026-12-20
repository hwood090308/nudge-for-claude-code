package com.hyunwoo.claudefocus;

import android.content.Context;
import android.content.SharedPreferences;

/** 저장값과 PC 앱과 맞춰야 하는 규칙(토픽 이름)을 모아 둔다. */
final class Prefs {
    static final String RELAY = "https://ntfy.sh";
    static final String TOPIC_PREFIX = "cfocus-";
    /** 폰에서 고를 수 있는 알림 기준(초). PC는 10초 이상 걸린 작업을 모두 보내고, 거르는 건 폰이 한다. */
    static final int[] MIN_CHOICES = {10, 30, 60, 120, 300, 600};

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("cf", Context.MODE_PRIVATE);
    }

    /** 영문·숫자만 남기고 소문자로. PC 앱의 topicFor와 같은 규칙. */
    static String normalize(String code) {
        StringBuilder sb = new StringBuilder();
        for (char ch : code.toLowerCase().toCharArray()) {
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) sb.append(ch);
        }
        return sb.toString();
    }

    static String topic(Context c) {
        String code = code(c);
        return code == null ? null : TOPIC_PREFIX + normalize(code);
    }

    static String code(Context c) { return sp(c).getString("code", null); }

    static void setCode(Context c, String code) {
        sp(c).edit()
                .putString("code", code)
                .putBoolean("pairSent", false)
                .putBoolean("confirmed", false)
                .remove("lastId")
                .apply();
    }

    /** 연결 정보만 지운다. 알림 설정은 남긴다. */
    static void clearConnection(Context c) {
        sp(c).edit()
                .remove("code").remove("pairSent").remove("confirmed")
                .remove("lastId").remove("status")
                .apply();
    }

    static boolean pairSent(Context c) { return sp(c).getBoolean("pairSent", false); }
    static void setPairSent(Context c, boolean v) { sp(c).edit().putBoolean("pairSent", v).apply(); }

    /** PC가 "paired"를 보내 연결을 확인해 줬는지. */
    static boolean confirmed(Context c) { return sp(c).getBoolean("confirmed", false); }
    static void setConfirmed(Context c) { sp(c).edit().putBoolean("confirmed", true).apply(); }

    static String lastId(Context c) { return sp(c).getString("lastId", null); }
    static void setLastId(Context c, String id) { sp(c).edit().putString("lastId", id).apply(); }

    static String status(Context c) { return sp(c).getString("status", "꺼져 있음"); }
    static void setStatus(Context c, String s) { sp(c).edit().putString("status", s).apply(); }

    // ---------- 알림 설정 ----------

    static int minSeconds(Context c) { return sp(c).getInt("minSec", 30); }
    static void setMinSeconds(Context c, int s) { sp(c).edit().putInt("minSec", s).apply(); }

    static boolean overlayOn(Context c) { return sp(c).getBoolean("overlayOn", true); }
    static void setOverlayOn(Context c, boolean v) { sp(c).edit().putBoolean("overlayOn", v).apply(); }

    static boolean muteOn(Context c) { return sp(c).getBoolean("muteOn", true); }
    static void setMuteOn(Context c, boolean v) { sp(c).edit().putBoolean("muteOn", v).apply(); }

    /** 덮는 화면 때문에 미디어 소리를 꺼 둔 상태인지. 앱이 죽어도 다음에 되돌리려고 저장한다. */
    static boolean mutedByUs(Context c) { return sp(c).getBoolean("mutedByUs", false); }
    static void setMutedByUs(Context c, boolean v) { sp(c).edit().putBoolean("mutedByUs", v).commit(); }

    static String label(int sec) {
        if (sec < 60) return sec + "초";
        return (sec / 60) + "분";
    }
}
