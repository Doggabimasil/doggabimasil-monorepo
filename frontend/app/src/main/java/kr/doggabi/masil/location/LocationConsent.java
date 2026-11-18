package kr.doggabi.masil.location;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 위치기반서비스 이용약관 동의(위치정보법 제18조). 동의 전에는 AI 질문에 위치를 재거나 보내지 않는다.
 * 회원은 서버 회원 정보(consents.location)가 기준이고, 둘러보기 이용자는 이 기기에서 동의한 기록이 기준이다.
 * 동의 화면을 거치면 다음 질문에 locationConsent=true가 실리고, 회원이면 서버가 동의를 회원 DB에 남긴다.
 */
public final class LocationConsent {

    private static final String PREFS = "location_consent";
    private static final String GUEST = "guest";
    /** 이번 실행에서 서버 회원 응답으로 받은 값. 기기 기록보다 우선한다. */
    private static final Map<String, Boolean> MEMBERS = new ConcurrentHashMap<>();

    private LocationConsent() {
    }

    /** 가입·내 정보 조회 응답의 consents.location. */
    public static void rememberMember(String uid, boolean agreed) {
        if (uid != null && !uid.isEmpty()) MEMBERS.put(uid, agreed);
    }

    /** 동의 화면에서 [동의]를 눌렀을 때. */
    public static void agree(Context context) {
        String key = key();
        if (!GUEST.equals(key)) MEMBERS.put(key, true);
        prefs(context).edit().putBoolean(key, true).apply();
    }

    /** 지금 로그인한 계정(없거나 익명이면 이 기기의 둘러보기 이용자)이 동의했는지. 백그라운드 스레드에서도 부를 수 있다. */
    public static boolean agreed(Context context) {
        String key = key();
        Boolean member = MEMBERS.get(key);
        if (member != null) return member;
        return prefs(context).getBoolean(key, false);
    }

    private static String key() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            return user == null || user.isAnonymous() ? GUEST : user.getUid();
        } catch (IllegalStateException firebaseNotConfigured) {
            return GUEST;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
