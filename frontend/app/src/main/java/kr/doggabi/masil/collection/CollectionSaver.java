package kr.doggabi.masil.collection;

import android.app.Activity;

import com.google.firebase.auth.FirebaseUser;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;

import kr.doggabi.masil.HomeActivity;
import kr.doggabi.masil.auth.AuthSession;

/**
 * 해설 화면과 도감을 잇는 한 줄 연결점. 해설을 끝까지 들으면(NarrationPlayer COMPLETED) 이야기를 도감에 저장하고,
 * 이번에 처음 모았을 때만 획득 팝업을 띄운다.
 * <p>
 * 첫 출시 임시 기준: "끝까지 재생 = 청취 자격". 고유 청취율 80%(D11) 판정이 생기면 그 신호로 바꾼다.
 * 비회원은 저장하지 않는다 (로그인 유도는 대화 요약 카드 흐름에서 정한다).
 */
public final class CollectionSaver {

    private static final Set<String> inFlight = new HashSet<>();

    private CollectionSaver() {
    }

    /**
     * @param storyId   StoryContent.storyId (예: JEONGNEUNG-01)
     * @param siteId    팝업 그림·번호용
     * @param siteName  팝업 문구용
     * @param persona   팝업 문구용
     * @param storyTitle 팝업 카드 제목
     */
    public static void onNarrationCompleted(Activity activity, String storyId, String siteId, String siteName,
                                            String persona, String storyTitle) {
        if (storyId == null || activity == null) return;
        FirebaseUser user = AuthSession.currentUser(activity);
        if (user == null || user.isAnonymous()
                || activity.getIntent().getBooleanExtra(HomeActivity.EXTRA_GUEST, false)) {
            return;
        }
        if (!inFlight.add(storyId)) return; // 같은 완료 신호가 여러 번 와도 한 번만 보낸다.
        WeakReference<Activity> ref = new WeakReference<>(activity);
        CollectionApi.save(user, storyId, response -> {
            inFlight.remove(storyId);
            Activity current = ref.get();
            if (current == null || current.isFinishing() || current.isDestroyed()) return;
            if (response.outcome == CollectionApi.Outcome.CREATED) {
                current.startActivity(CollectionAcquiredActivity.intent(current, siteId, siteName, persona, storyTitle));
            }
            // ALREADY_COLLECTED: 이미 모은 이야기 → 조용히 넘어간다. 실패는 다음 완료 때 다시 시도된다.
        });
    }
}
