package kr.doggabi.masil.collection;

import android.app.Activity;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseUser;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import kr.doggabi.masil.HomeActivity;
import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AuthSession;

/**
 * 해설 화면과 도감을 잇는 연결점 (COLL01). 자동 저장하지 않는다.
 * <ol>
 *   <li>해설이 끝나면 고유 청취율(ListeningTracker)을 본다</li>
 *   <li>80% 이상이면 「도감에 담기 / 나중에」를 묻고, 사용자가 담기를 고를 때만 저장한다</li>
 *   <li>80% 미만이면 저장하지 않고 몇 %를 들었는지 알려 준다</li>
 * </ol>
 * 서버도 같은 청취 구간으로 80%를 다시 확인한다. 처음 모았을 때(CREATED)만 획득 팝업을 띄운다.
 */
public final class CollectionSaver {

    private static final Set<String> inFlight = new HashSet<>();
    /** 같은 청취(같은 generation)에 대해 제안을 한 번만 띄운다 (화면 회전·재진입 때 다시 뜨지 않게). */
    private static final Map<String, Integer> offeredGeneration = new HashMap<>();

    private CollectionSaver() {
    }

    /** NarrationActivity가 해설 재생 완료(COMPLETED)를 받았을 때 부른다. */
    public static void onNarrationCompleted(Activity activity, String storyId, String siteId, String siteName,
                                            String persona, String storyTitle) {
        if (activity == null || storyId == null) return;
        ListeningTracker tracker = ListeningTracker.of(storyId);
        Integer offered = offeredGeneration.get(storyId);
        if (offered != null && offered == tracker.generation()) return;
        offeredGeneration.put(storyId, tracker.generation());

        if (!tracker.eligible()) {
            Toast.makeText(activity, activity.getString(R.string.collection_need_more, tracker.percent()),
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (isGuest(activity)) {
            Toast.makeText(activity, R.string.collection_save_login, Toast.LENGTH_LONG).show();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.collection_offer_title)
                .setMessage(activity.getString(R.string.collection_offer_body, siteName, storyTitle, tracker.percent()))
                .setPositiveButton(R.string.collection_offer_save,
                        (d, w) -> save(activity, storyId, siteId, siteName, persona, storyTitle, null))
                .setNegativeButton(R.string.collection_offer_later, null)
                .show();
    }

    /** 고유 청취율이 80% 이상이라 「도감에 담기」를 보여 줘도 되는지. */
    public static boolean canSave(String storyId) {
        return ListeningTracker.of(storyId).eligible();
    }

    /**
     * 사용자가 「도감에 담기」를 눌렀을 때. 결과는 팝업·안내로 보여 준다.
     *
     * @param onSaved 저장(새로 모음·이미 있음)이 끝난 뒤 화면을 새로 그릴 때 쓴다. 없으면 null
     */
    public static void save(Activity activity, String storyId, String siteId, String siteName, String persona,
                            String storyTitle, @Nullable Runnable onSaved) {
        FirebaseUser user = AuthSession.currentUser(activity);
        if (user == null || isGuest(activity)) {
            Toast.makeText(activity, R.string.collection_save_login, Toast.LENGTH_LONG).show();
            return;
        }
        if (!inFlight.add(storyId)) return; // 두 번 눌러도 한 번만 보낸다.
        WeakReference<Activity> ref = new WeakReference<>(activity);
        CollectionApi.save(user, storyId, ListeningTracker.of(storyId), response -> {
            inFlight.remove(storyId);
            Activity current = ref.get();
            if (current == null || current.isFinishing() || current.isDestroyed()) return;
            switch (response.outcome) {
                case CREATED:
                    current.startActivity(CollectionAcquiredActivity.intent(current, siteId, siteName, persona, storyTitle));
                    if (onSaved != null) onSaved.run();
                    break;
                case ALREADY_COLLECTED:
                    Toast.makeText(current, R.string.collection_save_already, Toast.LENGTH_SHORT).show();
                    if (onSaved != null) onSaved.run();
                    break;
                case NOT_ELIGIBLE:
                    Toast.makeText(current, current.getString(R.string.collection_need_more,
                            ListeningTracker.of(storyId).percent()), Toast.LENGTH_LONG).show();
                    break;
                default:
                    Toast.makeText(current, R.string.collection_save_failed, Toast.LENGTH_LONG).show();
                    break;
            }
        });
    }

    private static boolean isGuest(Activity activity) {
        FirebaseUser user = AuthSession.currentUser(activity);
        return user == null || user.isAnonymous()
                || activity.getIntent().getBooleanExtra(HomeActivity.EXTRA_GUEST, false);
    }
}
