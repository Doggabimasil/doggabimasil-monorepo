package kr.doggabi.masil.narration;

import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;

import kr.doggabi.masil.chat.AiDevConfig;
import kr.doggabi.masil.chat.AnswerStatus;
import kr.doggabi.masil.chat.HttpQuestionApi;
import kr.doggabi.masil.chat.MainThreadScheduler;
import kr.doggabi.masil.chat.MockQuestionApi;
import kr.doggabi.masil.chat.QuestionApi;
import kr.doggabi.masil.chat.QuestionController;
import kr.doggabi.masil.chat.QuestionResult;
import kr.doggabi.masil.chat.Scheduler;
import kr.doggabi.masil.site.PresenceGate;
import kr.doggabi.masil.site.StoryContent;
import kr.doggabi.masil.voice.AnswerVoice;

/**
 * 화면 회전·다크 모드·시스템 테마 변경으로 Activity가 다시 만들어져도
 * 해설 재생과 질문 진행 상태가 끊기지 않도록 플레이어와 질문 컨트롤러를 보관한다.
 * 해설·답변 음성은 한 번에 하나만 재생하고(D04), 답변이 끝나도 해설을 자동 재개하지 않는다.
 */
public class NarrationViewModel extends AndroidViewModel
        implements NarrationPlayer.Listener, QuestionController.Listener, AnswerVoice.Listener {

    /** 질문 전송부터 첫 답변 음성까지 기다리는 한도. 넘기면 글자·출처만 둔다. */
    public static final long FIRST_VOICE_LIMIT_MS = 20_000;

    public enum Mode { EXPANDED, MINI, QUESTION }

    /** 답변 음성을 낼 수 없을 때 글자 아래에 보여줄 이유. */
    public enum VoiceNote { NONE, NOT_ON_SITE, TOO_LATE, FAILED }

    /** 화면이 받는 재생·질문 이벤트. */
    public interface Host extends NarrationPlayer.Listener, QuestionController.Listener {
        void onVoiceChanged(boolean available, boolean speaking, VoiceNote note);
    }

    public final StoryContent story = StoryContent.jeongneung();
    public final NarrationPlayer player;
    public final QuestionController questions;
    public final PresenceGate presenceGate;
    /** 개발 설정으로 실제 질문 서버에 연결했는지. false면 모의 응답. */
    public final boolean usingServer;

    // 화면을 다시 만들 때 되살릴 상태
    public Mode mode = Mode.EXPANDED;
    public int speedIndex;
    public boolean notificationPermissionAsked;
    public String myQuestion;
    private long positionMs;
    private long durationMs;
    private boolean sending;
    private boolean slow;
    private QuestionResult lastResult;
    private boolean lastCanRetry;

    private final Scheduler scheduler = new MainThreadScheduler();
    private final AnswerVoice voice;
    private boolean foreground;
    private long sentAtMs;
    private boolean speaking;
    private VoiceNote voiceNote = VoiceNote.NONE;
    private Scheduler.Task firstVoiceDeadline;

    private Host host;

    public NarrationViewModel(@NonNull Application application) {
        super(application);
        AiDevConfig config = AiDevConfig.load(application);
        presenceGate = PresenceGate.forBuild(config);
        usingServer = config != null;
        QuestionApi api = usingServer ? new HttpQuestionApi(config, presenceGate)
                : new MockQuestionApi(scheduler);
        // 개발 설정이 있으면 서버의 내부 연동용 이야기 매핑을 쓴다.
        questions = new QuestionController(api, scheduler, this,
                usingServer ? config.siteId : story.siteId,
                usingServer ? config.storyId : story.storyId);
        voice = new AnswerVoice(application, this);
        player = new NarrationPlayer(application, this);
        player.load(story.audioAsset, story.siteName + " · " + story.title);
    }

    /** 새 화면을 연결하고 지금까지의 상태를 한 번에 보낸다. */
    public void attach(Host host) {
        this.host = host;
        host.onStateChanged(player.getState());
        host.onProgress(positionMs, durationMs);
        if (sending) {
            host.onSendingChanged(true);
            if (slow) host.onSlow();
        } else if (lastResult != null) {
            host.onResult(lastResult, lastCanRetry);
            questions.acknowledge(lastResult);
        }
        notifyVoice();
    }

    public void detach(Host host) {
        if (this.host == host) this.host = null;
    }

    @Override
    protected void onCleared() {
        cancelFirstVoiceDeadline();
        questions.close();
        voice.release();
        player.release();
    }

    // --- 화면에서 부르는 동작 ---

    /** 사용자가 시작·재개를 눌렀을 때. 현장 확인을 통과해야 재생한다. */
    public PresenceGate.Verdict playNarration() {
        PresenceGate.Verdict verdict = presenceGate.check();
        if (verdict != PresenceGate.Verdict.ON_SITE) return verdict;
        voice.stop();
        player.play();
        return verdict;
    }

    /** 질문 입력을 시작하면 해설을 멈춘다. */
    public void onQuestionInputStarted() {
        player.pause();
    }

    public QuestionController.SubmitResult submit(String text) {
        QuestionController.SubmitResult result = questions.submit(text);
        if (result == QuestionController.SubmitResult.SENT) {
            myQuestion = QuestionController.normalize(text);
            player.pause();
            voice.stop();
        }
        return result;
    }

    public void retry() {
        if (questions.retry()) {
            player.pause();
            voice.stop();
        }
    }

    public void cancelQuestion() {
        questions.cancel();
    }

    /** 답변 듣기/멈추기 버튼. */
    public void toggleAnswerVoice() {
        if (speaking) {
            voice.stop();
        } else {
            speakIfAllowed(lastResult, false);
        }
    }

    /** 화면이 전면에 있는지. 벗어나면 답변 음성을 멈추고 돌아와도 자동 재생하지 않는다. */
    public void setForeground(boolean foreground) {
        this.foreground = foreground;
        if (!foreground) voice.stop();
    }

    // --- 해설 ---

    @Override
    public void onStateChanged(NarrationPlayer.State state) {
        if (state == NarrationPlayer.State.ERROR) {
            positionMs = 0;
            durationMs = 0;
        }
        if (host != null) host.onStateChanged(state);
    }

    @Override
    public void onProgress(long positionMs, long durationMs) {
        this.positionMs = positionMs;
        this.durationMs = durationMs;
        if (host != null) host.onProgress(positionMs, durationMs);
    }

    // --- 질문 ---

    @Override
    public void onSendingChanged(boolean sending) {
        this.sending = sending;
        if (sending) {
            lastResult = null;
            slow = false;
            sentAtMs = SystemClock.elapsedRealtime();
            voiceNote = VoiceNote.NONE;
            cancelFirstVoiceDeadline();
            notifyVoice();
        }
        if (host != null) host.onSendingChanged(sending);
    }

    @Override
    public void onSlow() {
        slow = true;
        if (host != null) host.onSlow();
    }

    @Override
    public void onResult(QuestionResult result, boolean canRetry) {
        lastResult = result.status == AnswerStatus.CANCELLED ? null : result;
        lastCanRetry = canRetry;
        if (host != null) {
            host.onResult(result, canRetry);
            // 글자·출처를 표시한 직후 수신 확인. 음성 결과를 기다리지 않는다.
            questions.acknowledge(result);
        }
        speakIfAllowed(lastResult, true);
        notifyVoice();
    }

    /**
     * 정상·부분 답변만 음성으로 낸다. 전면 화면·현재 질문·현장 확인을 다시 확인하고,
     * 첫 음성은 질문 전송 후 20초 안에 시작하지 못하면 글자·출처만 남긴다.
     */
    private void speakIfAllowed(QuestionResult result, boolean firstDelivery) {
        if (result == null || result != lastResult || !result.voiceEligible
                || !result.status.hasAnswer() || result.text == null) return;
        if (!foreground) return;
        if (presenceGate.check() != PresenceGate.Verdict.ON_SITE) {
            voiceNote = VoiceNote.NOT_ON_SITE;
            notifyVoice();
            return;
        }
        long remaining = FIRST_VOICE_LIMIT_MS - (SystemClock.elapsedRealtime() - sentAtMs);
        if (firstDelivery && remaining <= 0) {
            voiceNote = VoiceNote.TOO_LATE;
            notifyVoice();
            return;
        }
        voiceNote = VoiceNote.NONE;
        player.pause();
        voice.speak(result.text, result.clientRequestId);
        if (firstDelivery) {
            cancelFirstVoiceDeadline();
            firstVoiceDeadline = scheduler.schedule(() -> {
                firstVoiceDeadline = null;
                if (speaking) return;
                voice.stop();
                voiceNote = VoiceNote.TOO_LATE;
                notifyVoice();
            }, remaining);
        }
    }

    private void cancelFirstVoiceDeadline() {
        if (firstVoiceDeadline != null) firstVoiceDeadline.cancel();
        firstVoiceDeadline = null;
    }

    @Override
    public void onVoiceStarted(String utteranceId) {
        cancelFirstVoiceDeadline();
        speaking = true;
        notifyVoice();
    }

    @Override
    public void onVoiceFinished(String utteranceId) {
        speaking = false;
        notifyVoice();
    }

    @Override
    public void onVoiceFailed(String utteranceId) {
        cancelFirstVoiceDeadline();
        speaking = false;
        voiceNote = VoiceNote.FAILED;
        notifyVoice();
    }

    private void notifyVoice() {
        if (host == null) return;
        boolean available = lastResult != null && lastResult.voiceEligible && lastResult.status.hasAnswer();
        host.onVoiceChanged(available, speaking, voiceNote);
    }
}
