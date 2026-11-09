package kr.doggabi.masil.collection;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.Objects;

import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.narration.NarrationActivity;

/**
 * 해설 화면(원섭 · 민섭 파일)이 도감에 알려 주는 연결점. 해설 쪽에는 이 클래스 호출 한 줄씩만 둔다.
 * <ul>
 *   <li>{@code onBundleProgress}: NarrationViewModel.onProgress → 고유 청취율 기록</li>
 *   <li>{@link #onNarrationSessionEnded}: NarrationViewModel.onCleared → 미저장 청취 기록 정리</li>
 * </ul>
 * 처음 불릴 때 회원 변경 감시(로그아웃 · 다른 회원 · 로그인 → 이전 기록 버림)와
 * 로그인 복귀 초안 확인(해설 화면이 다시 보일 때)을 한 번만 등록한다.
 */
public final class CollectionHooks {

    private static boolean installed;
    @Nullable private static String lastMemberUid;

    private CollectionHooks() {
    }

    /**
     * 해설 플레이어 진행 신호 (250ms마다).
     *
     * @param session 해설 세션 = NarrationViewModel (화면 회전에도 같은 객체)
     */
    public static void onNarrationProgress(Context context, Object session, String storyId,
                                           long positionMs, long durationMs) {
        install(context);
        ListeningTracker.onProgress(session, memberUid(context), storyId, positionMs, durationMs);
    }

    public static void onBundleProgress(Context context, Object session, String storyId, ListeningBundle bundle,
                                         String trackId, long positionMs, long durationMs) {
        install(context);
        ListeningTracker.onBundleProgress(session, memberUid(context), storyId, bundle, trackId, positionMs, durationMs);
    }

    public static int percent(Context context, String storyId) {
        ListeningTracker tracker = ListeningTracker.current(memberUid(context), storyId);
        return tracker == null ? 0 : tracker.percent();
    }

    /** 해설 세션이 끝남 (ViewModel 정리 = 해설 화면을 완전히 닫음). 저장하지 않은 청취 기록은 이어받지 않는다. */
    public static void onNarrationSessionEnded(Object session) {
        ListeningTracker.endSession(session);
        CollectionSaver.onSessionEnded();
    }

    /** 등록 회원 UID. 비회원 · 익명 · Firebase 미구성이면 null. */
    @Nullable
    static String memberUid(Context context) {
        FirebaseUser user = AuthSession.currentUser(context);
        return user == null || user.isAnonymous() ? null : user.getUid();
    }

    static synchronized void install(Context context) {
        if (installed) return;
        installed = true;
        Application app = (Application) context.getApplicationContext();
        app.registerActivityLifecycleCallbacks(new DraftReturn());
        if (AuthSession.isConfigured(app)) {
            lastMemberUid = memberUid(app);
            FirebaseAuth.getInstance().addAuthStateListener(auth -> onMemberMaybeChanged(memberUid(app)));
        }
    }

    /** 회원이 바뀌면 이전 회원의 미저장 청취 기록 · 결과 모르는 저장 요청을 버린다 (로그인 복귀 초안은 따로 남는다). */
    static synchronized void onMemberMaybeChanged(@Nullable String now) {
        if (Objects.equals(now, lastMemberUid)) return;
        lastMemberUid = now;
        ListeningTracker.resetAll();
        CollectionSaver.onMemberChanged();
    }

    /** 로그인 화면에서 해설(지도) 화면으로 돌아오면 저장 초안을 이어서 묻는다. */
    private static final class DraftReturn implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityResumed(@NonNull Activity activity) {
            if (activity instanceof NarrationActivity && SaveDraft.exists()) {
                CollectionSaver.resumeDraft(activity);
            }
        }

        @Override public void onActivityCreated(@NonNull Activity a, @Nullable Bundle b) { }
        @Override public void onActivityStarted(@NonNull Activity a) { }
        @Override public void onActivityPaused(@NonNull Activity a) { }
        @Override public void onActivityStopped(@NonNull Activity a) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity a, @NonNull Bundle b) { }
        @Override public void onActivityDestroyed(@NonNull Activity a) { CollectionSaver.cancelPendingLeave(a); }
    }
}
