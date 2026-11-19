package kr.doggabi.masil.collection;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseUser;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.time.Instant;
import java.util.WeakHashMap;
import java.util.Objects;

import kr.doggabi.masil.HomeActivity;
import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.auth.StartActivity;
import kr.doggabi.masil.auth.LoginRequiredDialog;
import kr.doggabi.masil.chat.QuestionController;
import kr.doggabi.masil.collection.CollectionModels.PreviewSource;
import kr.doggabi.masil.collection.CollectionModels.Saved;
import kr.doggabi.masil.collection.CollectionModels.SummaryPreview;
import kr.doggabi.masil.narration.NarrationActivity;
import kr.doggabi.masil.narration.NarrationViewModel;

/**
 * 해설 화면과 도감을 잇는 저장 흐름 (COLL01 · CHAT04 · 민섭 1~8번). 자동 저장하지 않는다.
 * <ol>
 *   <li>해설이 끝나거나 장소 · 대화를 끝낼 때 지금 세션 · 회원 · 이야기의 고유 청취율을 본다</li>
 *   <li>80% 이상이면 「도감에 담기」 시트: 기본은 이야기만 저장, 「대화 요약도 남기기」를 고를 때만 미리보기를 만든다</li>
 *   <li>비회원이면 청취 구간을 초안으로 복사해 두고 로그인 화면으로 → 처음 로그인 뒤 같은 이야기로 다시 묻는다</li>
 *   <li>저장 요청은 SaveAttempt 하나로 고정해 재시도 · 두 번 탭에도 같은 요청 ID · 같은 내용을 보낸다</li>
 *   <li>회원 · 장소 · 세션이 바뀐 뒤 도착한 응답은 화면에 보여 주지 않는다</li>
 * </ol>
 */
public final class CollectionSaver {

    /** 같은 청취(같은 generation)에 대해 제안을 한 번만 띄운다 (화면 회전 · 재진입 때 다시 뜨지 않게). */
    private static final Map<Long, Integer> offeredGeneration = new HashMap<>();
    /** 결과를 모르는 저장 요청 (응답 유실). 같은 저장을 다시 고르면 이 요청을 그대로 보낸다. */
    @Nullable private static SaveAttempt unknownResult;
    private static final SummaryPreviewCache previews = new SummaryPreviewCache();
    private static final Map<Activity, LeaveRequest> pendingLeaves = new WeakHashMap<>();
    private static long sessionEpoch;
    private static synchronized long epoch() { return sessionEpoch; }

    private CollectionSaver() {
    }

    // --- 해설 화면에서 부르는 곳 ---

    /** NarrationActivity가 해설 재생 완료(COMPLETED)를 받았을 때. */
    public static void onNarrationCompleted(Activity activity, String storyId, String siteId, String siteName,
                                            String persona, String storyTitle) {
        if (activity == null || storyId == null) return;
        CollectionHooks.install(activity);
        ListeningTracker tracker = ListeningTracker.current(CollectionHooks.memberUid(activity), storyId);
        if (tracker == null || tracker.saved()) return;
        synchronized (CollectionSaver.class) {
            Integer offered = offeredGeneration.get(tracker.token);
            if (offered != null && offered == tracker.generation()) return;
            offeredGeneration.put(tracker.token, tracker.generation());
        }
        if (!tracker.eligible()) {
            Toast.makeText(activity, activity.getString(R.string.collection_need_more, tracker.percent()),
                    Toast.LENGTH_LONG).show();
            return;
        }
        offerSave(activity, new StoryRef(storyId, siteId, siteName, persona, storyTitle), Listen.of(tracker), null);
    }

    /**
     * 장소 변경 · 대화(해설) 종료 전에 묻는다 (민섭 3번).
     * <ul>
     *   <li>저장할 수 있으면 「저장 / 버리기 / 취소」. 저장은 성공한 뒤에만 {@code leave}를 부른다</li>
     *   <li>80% 미만이면 「듣기로 돌아가기 / 버리기 / 취소」. 단, 지도에서 다른 장소로 바꿀 때는 위치가 달라
     *       어차피 이어 들을 수 없으므로 묻지 않고 버린다({@link #confirmPlaceSwitch})</li>
     *   <li>기존 수집이면 서버 확인 뒤 재청취 없이 현재 대화 요약을 저장할 수 있다</li>
     *   <li>들은 기록도 대화도 없으면 저장 호출 없이 {@code leave}</li>
     * </ul>
     */
    public static void confirmLeave(Activity activity, String storyId, String siteId, String siteName,
                                    String persona, String storyTitle, Runnable leave, Runnable backToListening) {
        confirmLeave(activity, storyId, siteId, siteName, persona, storyTitle, leave, backToListening, () -> { });
    }

    /** Same flow with explicit cancellation of the staged destination (question screen close etc.). */
    public static void confirmLeave(Activity activity, String storyId, String siteId, String siteName,
                                    String persona, String storyTitle, Runnable leave, Runnable backToListening,
                                    Runnable cancelled) {
        confirmLeave(activity, storyId, siteId, siteName, persona, storyTitle, leave, backToListening, cancelled, false);
    }

    /**
     * 지도에서 다른 장소로 바꿀 때. 80% 이상이면 저장을 권하고, 80% 미만이면 창 없이 들은 기록을 버리고 바꾼다
     * (다른 장소에서는 현장 위치가 달라 「듣기로 돌아가기」가 의미 없다).
     */
    public static void confirmPlaceSwitch(Activity activity, String storyId, String siteId, String siteName,
                                          String persona, String storyTitle, Runnable leave, Runnable backToListening,
                                          Runnable cancelled) {
        confirmLeave(activity, storyId, siteId, siteName, persona, storyTitle, leave, backToListening, cancelled, true);
    }

    private static void confirmLeave(Activity activity, String storyId, String siteId, String siteName,
                                     String persona, String storyTitle, Runnable leave, Runnable backToListening,
                                     Runnable cancelled, boolean placeSwitch) {
        CollectionHooks.install(activity);
        cancelPendingLeave(activity);
        ListeningTracker tracker = ListeningTracker.current(CollectionHooks.memberUid(activity), storyId);
        boolean conversation = hasConversation(activity);
        boolean hasDraft = conversation || (tracker != null && tracker.coveredMs() > 0 && !tracker.saved());
        if (!hasDraft) { leave.run(); return; }
        StoryRef story = new StoryRef(storyId, siteId, siteName, persona, storyTitle);
        LeaveRequest request = new LeaveRequest(activity, story, tracker == null ? Listen.empty() : Listen.of(tracker),
                leave, backToListening, cancelled, placeSwitch);
        pendingLeaves.put(activity, request);
        verifyLeaveEligibility(request);
    }

    /** Cancel an asynchronous lookup/dialog when the map abandons its staged destination. */
    public static void cancelPendingLeave(Activity activity) {
        LeaveRequest request = pendingLeaves.remove(activity);
        if (request != null) request.cancel();
    }

    private static void verifyLeaveEligibility(LeaveRequest request) {
        Activity activity = request.activity.get();
        if (!request.current()) return;
        FirebaseUser user = AuthSession.currentUser(activity);
        if (user == null || user.isAnonymous()) {
            showLeaveDecision(request, false);
            return;
        }
        CollectionApi.detail(user, request.story.storyId, response -> {
            if (!request.current()) return;
            if (response.ok()) showLeaveDecision(request, true);
            else if (response.outcome == CollectionApi.Outcome.NOT_FOUND) showLeaveDecision(request, false);
            else {
                // A failure is not proof that the story has never been collected.
                AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.collection_load_failed)
                        .setMessage(R.string.collection_leave_lookup_failed)
                        .setPositiveButton(R.string.collection_retry, (d, w) -> verifyLeaveEligibility(request))
                        .setNeutralButton(R.string.collection_leave_discard, (d, w) -> request.discard())
                        .setNegativeButton(R.string.collection_leave_cancel, (d, w) -> request.cancel()).create();
                request.show(dialog);
            }
        });
    }

    private static void showLeaveDecision(LeaveRequest request, boolean collected) {
        if (!request.current()) return;
        Activity activity = request.activity.get();
        boolean eligible = CollectionLeavePolicy.decide(true, collected, true, request.listen.percent >= 80)
                == CollectionLeavePolicy.Decision.OFFER_SAVE;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                .setNeutralButton(R.string.collection_leave_discard, (d, w) -> request.discard())
                .setNegativeButton(R.string.collection_leave_cancel, (d, w) -> request.cancel());
        if (eligible) {
            builder.setTitle(R.string.collection_leave_title)
                    .setMessage(collected ? activity.getString(R.string.collection_leave_collected_body, request.story.title)
                            : activity.getString(R.string.collection_leave_body, request.story.title, request.listen.percent))
                    .setPositiveButton(R.string.collection_leave_save, (d, w) -> {
                        if (!request.current()) return;
                        offerSave(activity, request.story, request.listen.asCollected(collected), request::complete);
                    });
        } else if (request.placeSwitch) {
            // 다른 장소로 바꾸면 이 장소 해설은 어차피 이어 들을 수 없으니 묻지 않고 버린다.
            request.discard();
            return;
        } else {
            builder.setTitle(R.string.collection_leave_short_title)
                    .setMessage(activity.getString(R.string.collection_leave_short_body, request.listen.percent))
                    .setPositiveButton(R.string.collection_leave_back, (d, w) -> {
                        if (!request.current()) return;
                        request.finish(); request.backToListening.run();
                    });
        }
        request.show(builder.create());
    }

    private static boolean hasConversation(Activity activity) {
        return activity instanceof NarrationActivity && new ViewModelProvider((NarrationActivity) activity)
                .get(NarrationViewModel.class).myQuestion != null;
    }

    private static final class LeaveRequest {
        final WeakReference<Activity> activity;
        final StoryRef story;
        final Listen listen;
        final Runnable leave, backToListening, cancelled;
        final String uid;
        final String contextId, sessionId;
        @Nullable AlertDialog dialog;
        final boolean placeSwitch;
        LeaveRequest(Activity activity, StoryRef story, Listen listen, Runnable leave,
                     Runnable backToListening, Runnable cancelled, boolean placeSwitch) {
            this.placeSwitch = placeSwitch;
            this.activity = new WeakReference<>(activity); this.story = story; this.listen = listen;
            this.leave = leave; this.backToListening = backToListening; this.cancelled = cancelled;
            this.uid = CollectionHooks.memberUid(activity);
            QuestionController questions = activity instanceof NarrationActivity
                    ? new ViewModelProvider((NarrationActivity) activity).get(NarrationViewModel.class).questions : null;
            contextId = questions == null ? null : questions.contextId();
            sessionId = questions == null ? null : questions.sessionId();
        }
        boolean current() {
            Activity a = activity.get();
            if (a == null || a.isFinishing() || a.isDestroyed() || pendingLeaves.get(a) != this
                    || !Objects.equals(uid, CollectionHooks.memberUid(a))) return false;
            if (contextId != null) {
                QuestionController q = new ViewModelProvider((NarrationActivity) a).get(NarrationViewModel.class).questions;
                if (!contextId.equals(q.contextId()) || !sessionId.equals(q.sessionId())) return false;
            }
            return listen.token == 0 || ListeningTracker.isCurrent(listen.token);
        }
        void show(AlertDialog next) {
            if (!current()) return;
            dialog = next; next.setOnCancelListener(d -> cancel()); next.show();
        }
        void finish() {
            Activity a = activity.get();
            if (a != null && pendingLeaves.get(a) == this) pendingLeaves.remove(a);
            dialog = null;
        }
        void complete() { if (current()) { finish(); leave.run(); } }
        void discard() {
            if (!current()) return;
            ListeningTracker.discard(listen.token); previews.clear();
            finish(); leave.run();
        }
        void cancel() {
            Activity a = activity.get();
            if (a == null) return;
            if (pendingLeaves.get(a) == this) pendingLeaves.remove(a);
            AlertDialog shown = dialog; dialog = null;
            if (shown != null && shown.isShowing()) shown.dismiss();
            cancelled.run();
        }
    }

    // --- 도감 화면에서 부르는 곳 ---

    /** 80% 이상 들었지만 아직 담지 않은 이야기인지 (도감 빈 칸을 「도감에 담기」로 바꿀 때). */
    static boolean canSave(Context context, String storyId) {
        ListeningTracker tracker = ListeningTracker.current(CollectionHooks.memberUid(context), storyId);
        return tracker != null && !tracker.saved() && tracker.eligible();
    }

    /** 도감 빈 칸의 「도감에 담기」. 대화 요약은 해설 화면에서만 남긴다. */
    static void saveFromCollection(Activity activity, StoryRef story, @Nullable Runnable onSaved) {
        ListeningTracker tracker = ListeningTracker.current(CollectionHooks.memberUid(activity), story.storyId);
        if (tracker == null || !tracker.eligible()) {
            Toast.makeText(activity, activity.getString(R.string.collection_need_more,
                    tracker == null ? 0 : tracker.percent()), Toast.LENGTH_LONG).show();
            return;
        }
        offerSave(activity, story, Listen.of(tracker), onSaved);
    }

    // --- 회원 변경 · 로그인 복귀 (CollectionHooks) ---

    static synchronized void onMemberChanged() {
        unknownResult = null;
        sessionEpoch++;
        offeredGeneration.clear();
        previews.clear();
        for (LeaveRequest request : new ArrayList<>(pendingLeaves.values())) request.cancel();
    }

    static synchronized void onSessionEnded() {
        sessionEpoch++;
        unknownResult = null; previews.clear(); offeredGeneration.clear();
    }

    /** 로그인 화면에서 돌아와 해설(지도) 화면이 보일 때. 처음 로그인했으면 초안으로 다시 묻는다. */
    static void resumeDraft(Activity activity) {
        String uid = CollectionHooks.memberUid(activity);
        if (uid == null || activity.getIntent().getBooleanExtra(HomeActivity.EXTRA_GUEST, false)) {
            SaveDraft.clear(); // 로그인하지 않고 돌아옴 → 저장하지 않는다 (같은 세션이면 청취 기록은 남아 있다)
            return;
        }
        SaveDraft draft = SaveDraft.take(SystemClock.elapsedRealtime());
        if (draft == null) return;
        // 로그인 전(다른 UID)의 질문 대화는 새 회원의 요약으로 가져오지 않는다.
        showSheet(activity, draft.story, Listen.of(draft), SummaryChoice.blocked(R.string.collection_summary_after_login),
                null, false);
    }

    // --- 저장 시트 ---

    private static void offerSave(Activity activity, StoryRef story, Listen listen, @Nullable Runnable afterSaved) {
        if (isGuest(activity)) {
            askLogin(activity, story, listen);
            return;
        }
        showSheet(activity, story, listen, summaryChoice(activity, story), afterSaved, false);
    }

    private static void askLogin(Activity activity, StoryRef story, Listen listen) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.collection_login_title)
                .setMessage(activity.getString(R.string.collection_login_body, story.title))
                .setPositiveButton(R.string.collection_login_go, (d, w) -> {
                    CollectionHooks.install(activity);
                    SaveDraft.put(new SaveDraft(story, listen.durationMs, listen.segments, listen.percent,
                            SystemClock.elapsedRealtime()));
                    // A login may recreate the Home host. Keep the story draft, cancel the old map destination.
                    cancelPendingLeave(activity);
                    activity.startActivity(new Intent(activity, StartActivity.class));
                })
                .setNegativeButton(R.string.collection_offer_later, null)
                .show();
    }

    /**
     * 「도감에 담기」 시트. 기본은 이야기만 저장이고, 체크했을 때만 요약 미리보기 API를 부른다.
     * 미리보기를 보는 것만으로는 저장되지 않는다. 미리보기가 실패해도 이야기만 저장할 수 있다.
     */
    private static void showSheet(Activity activity, StoryRef story, Listen listen, SummaryChoice choice,
                                  @Nullable Runnable afterSaved, boolean startWithSummary) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_collection_save, null, false);
        ((TextView) view.findViewById(R.id.save_body)).setText(listen.collected
                ? activity.getString(R.string.collection_offer_collected_body, story.title)
                : activity.getString(R.string.collection_offer_body, story.siteName, story.title, listen.percent));
        CheckBox check = view.findViewById(R.id.save_summary_check);
        TextView note = view.findViewById(R.id.save_summary_note);
        View previewBox = view.findViewById(R.id.save_preview);
        View loading = view.findViewById(R.id.save_preview_loading);
        TextView previewText = view.findViewById(R.id.save_preview_text);
        TextView previewSources = view.findViewById(R.id.save_preview_sources);
        TextView error = view.findViewById(R.id.save_preview_error);
        Button retry = view.findViewById(R.id.save_preview_retry);

        if (choice.context == null) {
            check.setEnabled(false);
            note.setText(choice.blocked);
        } else {
            note.setText(activity.getString(R.string.collection_summary_note, story.persona));
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.collection_offer_title)
                .setView(view)
                .setPositiveButton(R.string.collection_offer_save, null)
                .setNegativeButton(R.string.collection_offer_later, null)
                .create();

        SheetState state = new SheetState();
        state.freshRequest = startWithSummary;
        dialog.setOnShowListener(d -> {
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Runnable refresh = () -> {
                boolean wantSummary = check.isChecked();
                positive.setText(wantSummary && state.preview != null
                        ? R.string.collection_offer_save_with_summary : R.string.collection_offer_save);
                positive.setEnabled(!wantSummary || state.preview != null);
            };
            CompoundButton.OnCheckedChangeListener[] listener = new CompoundButton.OnCheckedChangeListener[1];
            Runnable[] generate = new Runnable[1];
            generate[0] = () -> {
                if (choice.context == null || !sameConversation(activity, choice.context)) return;
                SummaryPreviewCache.Entry entry = state.freshRequest
                        ? previews.regenerate(choice.context) : previews.acquire(choice.context);
                state.freshRequest = false;
                state.entry = entry;
                int ticket = ++state.ticket;
                state.preview = null;
                previewBox.setVisibility(View.VISIBLE);
                loading.setVisibility(View.VISIBLE);
                previewText.setText("");
                previewSources.setVisibility(View.GONE);
                error.setVisibility(View.GONE);
                retry.setVisibility(View.GONE);
                refresh.run();
                FirebaseUser user = AuthSession.currentUser(activity);
                if (user == null || user.isAnonymous() || !user.getUid().equals(choice.context.uid)) {
                    loading.setVisibility(View.GONE);
                    showPreviewFailure(activity, check, listener[0], previewBox, error, retry, state,
                            new SummaryApi.Failure(SummaryApi.Kind.LOGIN_REQUIRED, null));
                    refresh.run(); return;
                }
                if (entry.invalid || entry.expired(Instant.now())) {
                    previews.invalidate(entry); loading.setVisibility(View.GONE);
                    showPreviewFailure(activity, check, listener[0], previewBox, error, retry, state,
                            new SummaryApi.Failure(SummaryApi.Kind.INVALID, null));
                    refresh.run(); return;
                }
                SummaryApi.Callback done = (preview, failure) -> {
                    if (!previews.isCurrent(entry) || !sameConversation(activity, choice.context)) return;
                    // A completed generation is reusable even if the checkbox is currently off/the old sheet closed.
                    if (preview != null) {
                        if (!previews.complete(entry, preview)) return;
                        if (entry.expired(Instant.now())) {
                            previews.invalidate(entry);
                            preview = null;
                            failure = new SummaryApi.Failure(SummaryApi.Kind.INVALID, null);
                        }
                    } else if (failure != null && failure.kind == SummaryApi.Kind.INVALID) previews.invalidate(entry);
                    if (!dialog.isShowing() || ticket != state.ticket || !check.isChecked()) return;
                    loading.setVisibility(View.GONE);
                    if (preview != null) {
                        state.preview = preview;
                        previewText.setText(preview.text);
                        String sources = sourcesLine(preview.sources);
                        if (sources != null) {
                            previewSources.setText(activity.getString(R.string.collection_summary_sources, sources));
                            previewSources.setVisibility(View.VISIBLE);
                        }
                    } else {
                        showPreviewFailure(activity, check, listener[0], previewBox, error, retry, state, failure);
                    }
                    refresh.run();
                };
                // A GET checks report/session invalidation without generating or charging again.
                if (entry.preview != null) SummaryApi.get(user, entry.preview.previewId, choice.context, done);
                else SummaryApi.create(user, entry.requestId, choice.context, done);
            };
            listener[0] = (button, checked) -> {
                if (checked) {
                    // Selecting the same option reuses its request/preview; only the explicit retry button may regenerate.
                    generate[0].run();
                } else {
                    state.ticket++;
                    state.preview = null;
                    previewBox.setVisibility(View.GONE);
                    error.setVisibility(View.GONE);
                    retry.setVisibility(View.GONE);
                    refresh.run();
                }
            };
            check.setOnCheckedChangeListener(listener[0]);
            retry.setOnClickListener(v -> {
                state.freshRequest = state.retryNewGeneration;
                setCheckedSilently(check, listener[0], true);
                generate[0].run();
            });
            positive.setOnClickListener(v -> {
                if (check.isChecked() && state.preview == null) return;
                String uid = CollectionHooks.memberUid(activity);
                if (uid == null) {
                    dialog.dismiss();
                    LoginRequiredDialog.show(activity, R.string.collection_save_login, false);
                    return;
                }
                state.saving = true;
                dialog.dismiss();
                String previewId = check.isChecked() ? state.preview.previewId : null;
                send(activity, story, attemptFor(uid, story, listen, previewId), listen, choice, afterSaved);
            });
            refresh.run();
            if (startWithSummary && choice.context != null) check.setChecked(true);
        });
        LeaveRequest leaveRequest = pendingLeaves.get(activity);
        if (leaveRequest != null) {
            leaveRequest.dialog = dialog;
            dialog.setOnDismissListener(d -> {
                if (!state.saving && pendingLeaves.get(activity) == leaveRequest) leaveRequest.cancel();
            });
        }
        dialog.show();
    }

    /** 미리보기 실패: 체크를 풀어 이야기만 저장할 수 있게 두고, 다시 만들 수 있는 경우에만 버튼을 보인다. */
    private static void showPreviewFailure(Activity activity, CheckBox check, CompoundButton.OnCheckedChangeListener listener,
                                           View previewBox, TextView error, Button retry, SheetState state,
                                           SummaryApi.Failure failure) {
        previewBox.setVisibility(View.GONE);
        setCheckedSilently(check, listener, false);
        error.setText(previewMessage(failure.kind));
        error.setVisibility(View.VISIBLE);
        switch (failure.kind) {
            case NETWORK:
            case SERVER_ERROR:
                // 결과를 모르므로 같은 요청 ID로 다시 확인한다 (중복 생성 · 중복 차감 없음).
                state.retryNewGeneration = false;
                retry.setText(R.string.collection_summary_retry);
                retry.setVisibility(View.VISIBLE);
                break;
            case INVALID:
            case BUSY:
                state.retryNewGeneration = true; // only the explicit regenerate button creates a new request
                retry.setText(R.string.collection_summary_regenerate);
                retry.setVisibility(View.VISIBLE);
                break;
            default:
                check.setEnabled(false); // 답변 없음 · 한도 · 로그인 · 준비 안 됨 → 이야기만
                retry.setVisibility(View.GONE);
                break;
        }
    }

    @StringRes
    private static int previewMessage(SummaryApi.Kind kind) {
        switch (kind) {
            case NO_ANSWERS: return R.string.collection_summary_no_answers;
            case BUSY: return R.string.collection_summary_busy;
            case INVALID: return R.string.collection_summary_invalid;
            case LIMITED: return R.string.collection_summary_limited;
            case LOGIN_REQUIRED: return R.string.collection_summary_need_member;
            case NOT_READY: return R.string.collection_summary_other_story;
            case NOT_CONFIGURED: return R.string.collection_not_configured;
            default: return R.string.collection_summary_failed;
        }
    }

    @Nullable
    private static String sourcesLine(List<PreviewSource> sources) {
        List<String> titles = new ArrayList<>();
        for (PreviewSource s : sources) {
            if (s.title != null && !s.title.isEmpty()) titles.add("「" + s.title + "」");
        }
        return titles.isEmpty() ? null : String.join(" · ", titles);
    }

    private static void setCheckedSilently(CheckBox check, CompoundButton.OnCheckedChangeListener listener,
                                           boolean checked) {
        check.setOnCheckedChangeListener(null);
        check.setChecked(checked);
        check.setOnCheckedChangeListener(listener);
    }

    // --- 저장 요청 · 결과 ---

    /** 결과를 모르는 같은 저장이 있으면 그것을, 아니면 지금 청취 구간을 복사한 새 요청을 만든다. */
    private static synchronized SaveAttempt attemptFor(String uid, StoryRef story, Listen listen,
                                                       @Nullable String previewId) {
        String mode = previewId == null ? SaveAttempt.STORY_ONLY : SaveAttempt.WITH_SUMMARY;
        if (unknownResult != null && unknownResult.sameSave(uid, story.storyId, mode, previewId)) {
            return unknownResult;
        }
        return previewId == null
                ? SaveAttempt.storyOnly(uid, story.storyId, listen.durationMs, listen.segments, listen.token)
                : SaveAttempt.withSummary(uid, story.storyId, listen.durationMs, listen.segments, listen.token, previewId);
    }

    private static void send(Activity activity, StoryRef story, SaveAttempt attempt, Listen listen,
                             SummaryChoice choice, @Nullable Runnable afterSaved) {
        FirebaseUser user = AuthSession.currentUser(activity);
        if (user == null || user.isAnonymous() || !user.getUid().equals(attempt.uid)) {
            LoginRequiredDialog.show(activity, R.string.collection_save_login, false);
            return;
        }
        if (listen.epoch != epoch() || (listen.token != 0 && !ListeningTracker.isCurrent(listen.token))
                || (choice.context != null && !sameConversation(activity, choice.context))) return;
        if (!attempt.begin()) return; // 두 번 눌러도 한 번만 보낸다.
        Context app = activity.getApplicationContext();
        WeakReference<Activity> ref = new WeakReference<>(activity);
        CollectionApi.save(user, attempt, response -> {
            attempt.finish();
            onSaveResult(app, ref.get(), story, attempt, listen, choice, response, afterSaved);
        });
    }

    private static void onSaveResult(Context app, @Nullable Activity activity, StoryRef story, SaveAttempt attempt,
                                     Listen listen, SummaryChoice choice, CollectionApi.Response<Saved> response,
                                     @Nullable Runnable afterSaved) {
        // 저장을 고른 뒤 회원 · 장소 · 세션이 바뀌었으면 늦게 온 결과를 화면에 보여 주지 않는다.
        boolean stale = listen.epoch != epoch() || !attempt.uid.equals(CollectionHooks.memberUid(app))
                || (attempt.trackerToken != 0 && !ListeningTracker.isCurrent(attempt.trackerToken));
        synchronized (CollectionSaver.class) {
            if (response.unknown()) {
                if (!stale) unknownResult = attempt;
            } else if (unknownResult != null && unknownResult.saveRequestId.equals(attempt.saveRequestId)) {
                unknownResult = null;
            }
        }
        if (response.ok()) {
            previews.consumed(attempt.previewId);
            ListeningTracker tracker = ListeningTracker.current(attempt.uid, attempt.storyId);
            if (tracker != null && tracker.token == attempt.trackerToken) tracker.markSaved();
        }
        if (stale || activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        if (response.ok() && response.value != null) {
            Saved saved = response.value;
            if (saved.created()) {
                // Response recovery/replay confirms the existing result and never shows acquisition again.
                if (attempt.claimPopup(saved.replayed)) {
                    activity.startActivity(CollectionAcquiredActivity.intent(activity, story.siteId, story.siteName,
                            story.persona, story.title));
                }
            } else if (Saved.SUMMARY_REPLACED.equals(saved.summary)) {
                Toast.makeText(activity, R.string.collection_summary_replaced, Toast.LENGTH_SHORT).show();
            } else if (Saved.SUMMARY_SAVED.equals(saved.summary)) {
                Toast.makeText(activity, R.string.collection_summary_saved, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(activity, R.string.collection_save_already, Toast.LENGTH_SHORT).show();
            }
            if (afterSaved != null) afterSaved.run();
            return;
        }
        switch (response.outcome) {
            case NETWORK:
            case SERVER_ERROR:
                showPendingDialog(activity, new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.collection_unknown_title)
                        .setMessage(R.string.collection_unknown_body)
                        .setPositiveButton(R.string.collection_unknown_retry,
                                (d, w) -> send(activity, story, attempt, listen, choice, afterSaved))
                        .setNegativeButton(R.string.collection_close, (d, w) -> cancelPendingLeave(activity)));
                break;
            case REPLACE_CONFIRM_REQUIRED:
                showPendingDialog(activity, new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.collection_replace_title)
                        .setMessage(R.string.collection_replace_body)
                        .setPositiveButton(R.string.collection_replace_confirm,
                                (d, w) -> send(activity, story, attempt.confirmReplace(), listen, choice, afterSaved))
                        .setNegativeButton(R.string.collection_leave_cancel, (d, w) -> {
                            Toast.makeText(activity, R.string.collection_replace_kept, Toast.LENGTH_SHORT).show();
                            cancelPendingLeave(activity);
                        }));
                break;
            case PREVIEW_INVALID:
                previews.consumed(attempt.previewId);
                MaterialAlertDialogBuilder invalid = new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.collection_invalid_title)
                        .setMessage(R.string.collection_invalid_body)
                        .setPositiveButton(R.string.collection_invalid_story_only, (d, w) -> send(activity, story,
                                attemptFor(attempt.uid, story, listen, null), listen, choice, afterSaved))
                        .setNegativeButton(R.string.collection_leave_cancel, (d, w) -> cancelPendingLeave(activity));
                if (choice.context != null) {
                    invalid.setNeutralButton(R.string.collection_summary_regenerate,
                            (d, w) -> showSheet(activity, story, listen, choice, afterSaved, true));
                }
                showPendingDialog(activity, invalid);
                break;
            case NOT_ELIGIBLE:
                Toast.makeText(activity, activity.getString(R.string.collection_need_more, listen.percent),
                        Toast.LENGTH_LONG).show();
                cancelPendingLeave(activity);
                break;
            case LOGIN_REQUIRED:
                LoginRequiredDialog.show(activity, R.string.collection_login_required, true);
                cancelPendingLeave(activity);
                break;
            case REGISTRATION_REQUIRED:
                Toast.makeText(activity, R.string.collection_registration_required, Toast.LENGTH_LONG).show();
                cancelPendingLeave(activity);
                break;
            case EMAIL_NOT_VERIFIED:
                Toast.makeText(activity, R.string.collection_email_not_verified, Toast.LENGTH_LONG).show();
                cancelPendingLeave(activity);
                break;
            case ACCOUNT_DELETING:
                Toast.makeText(activity, R.string.collection_account_deleting, Toast.LENGTH_LONG).show();
                cancelPendingLeave(activity);
                break;
            default:
                Toast.makeText(activity, R.string.collection_save_failed, Toast.LENGTH_LONG).show();
                cancelPendingLeave(activity);
                break;
        }
    }

    private static void showPendingDialog(Activity activity, MaterialAlertDialogBuilder builder) {
        AlertDialog dialog = builder.create();
        LeaveRequest request = pendingLeaves.get(activity);
        if (request != null) request.show(dialog);
        else dialog.show();
    }

    // --- 요약을 남길 수 있는지 ---

    /**
     * 해설 화면의 현재 질문 대화로 요약을 만들 수 있는지. 이야기 ID는 변환하지 않는다:
     * 질문에 쓴 장소 · 이야기가 도감 이야기와 다르면 요약을 막고 이야기만 저장하게 한다.
     */
    private static boolean sameConversation(Activity activity, SummaryContext expected) {
        if (activity.isFinishing() || activity.isDestroyed()
                || !expected.uid.equals(CollectionHooks.memberUid(activity))
                || !(activity instanceof NarrationActivity)) return false;
        QuestionController q = new ViewModelProvider((NarrationActivity) activity).get(NarrationViewModel.class).questions;
        return expected.contextId.equals(q.contextId()) && expected.chatSessionId.equals(q.sessionId())
                && expected.siteId.equals(q.siteId()) && expected.storyId.equals(q.storyId());
    }

    private static SummaryChoice summaryChoice(Activity activity, StoryRef story) {
        String uid = CollectionHooks.memberUid(activity);
        if (uid == null) return SummaryChoice.blocked(R.string.collection_summary_need_member);
        if (!(activity instanceof NarrationActivity)) {
            return SummaryChoice.blocked(R.string.collection_summary_only_narration);
        }
        NarrationViewModel model = new ViewModelProvider((NarrationActivity) activity).get(NarrationViewModel.class);
        if (!model.usingFirebaseAuth) return SummaryChoice.blocked(R.string.collection_summary_unavailable);
        QuestionController questions = model.questions;
        SummaryContext context = new SummaryContext(uid, questions.contextId(), questions.sessionId(),
                questions.siteId(), questions.storyId());
        if (!context.matches(story.siteId, story.storyId)) {
            return SummaryChoice.blocked(R.string.collection_summary_other_story);
        }
        if (!model.hasSummaryCandidates()) return SummaryChoice.blocked(R.string.collection_summary_no_answers);
        return new SummaryChoice(context, 0);
    }

    private static boolean isGuest(Activity activity) {
        return CollectionHooks.memberUid(activity) == null
                || activity.getIntent().getBooleanExtra(HomeActivity.EXTRA_GUEST, false);
    }

    /** 저장할 청취 구간 (저장 시점의 복사본). 초안에서 만든 것은 청취 기록과 연결하지 않는다(token 0). */
    private static final class Listen {
        final long token;
        final long durationMs;
        final List<long[]> segments;
        final int percent;
        final boolean collected;
        final long epoch;

        private Listen(long token, long durationMs, List<long[]> segments, int percent) {
            this(token, durationMs, segments, percent, false);
        }
        private Listen(long token, long durationMs, List<long[]> segments, int percent, boolean collected) {
            this.collected = collected;
            this.epoch = epoch();
            this.token = token;
            this.durationMs = durationMs;
            this.segments = segments;
            this.percent = percent;
        }

        static Listen empty() { return new Listen(0, 0, java.util.Collections.emptyList(), 0); }
        Listen asCollected(boolean collected) { return new Listen(token, durationMs, segments, percent, collected); }

        static Listen of(ListeningTracker tracker) {
            return new Listen(tracker.token, tracker.durationMs(), tracker.segments(), tracker.percent());
        }

        static Listen of(SaveDraft draft) {
            return new Listen(0, draft.durationMs, draft.segments, draft.percent);
        }
    }

    private static final class SummaryChoice {
        @Nullable final SummaryContext context;
        @StringRes final int blocked;

        SummaryChoice(@Nullable SummaryContext context, @StringRes int blocked) {
            this.context = context;
            this.blocked = blocked;
        }

        static SummaryChoice blocked(@StringRes int reason) {
            return new SummaryChoice(null, reason);
        }
    }

    /** 시트 하나의 미리보기 상태. ticket으로 늦게 온 미리보기 응답을 버린다. */
    private static final class SheetState {
        @Nullable SummaryPreview preview;
        @Nullable SummaryPreviewCache.Entry entry;
        boolean freshRequest;
        boolean retryNewGeneration;
        boolean saving;
        int ticket;
    }
}
