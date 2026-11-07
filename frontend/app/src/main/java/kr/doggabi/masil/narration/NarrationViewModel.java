package kr.doggabi.masil.narration;

import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.HashSet;
import java.util.Set;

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
import kr.doggabi.masil.voice.ServerPersonaVoice;

/**
 * 화면 회전·다크 모드·시스템 테마 변경으로 Activity가 다시 만들어져도
 * 해설 재생과 질문 진행 상태가 끊기지 않도록 플레이어와 질문 컨트롤러를 보관한다.
 * 해설·답변 음성은 한 번에 하나만 재생하고(D04), 답변이 끝나도 해설을 자동 재개하지 않는다.
 */
public class NarrationViewModel extends AndroidViewModel
        implements NarrationPlayer.Listener, QuestionController.Listener, AnswerVoice.Listener,
        AudioSettings.Listener {

    /** 질문 전송부터 첫 답변 음성까지 기다리는 한도. 인물 목소리가 그때까지 준비되지 않으면 기기 목소리로 읽는다. */
    public static final long FIRST_VOICE_LIMIT_MS = 20_000;

    public enum Mode { HIDDEN, EXPANDED, MINI, QUESTION }

    /** 답변 음성을 낼 수 없을 때 글자 아래에 보여줄 이유. */
    public enum VoiceNote { NONE, NOT_ON_SITE, DEVICE_VOICE, FAILED }

    /** 화면이 받는 재생·질문 이벤트. */
    public interface Host extends NarrationPlayer.Listener, QuestionController.Listener {
        void onVoiceChanged(boolean available, boolean speaking, VoiceNote note);

        /** 재생 대상이 기본 해설과 주제별 해설 사이에서 바뀌었을 때(제목·대본을 다시 그림). */
        void onNarrationChanged();
    }

    /** 장소 상세의 주제 카드가 그리는 재생 상태. currentId가 null이면 기본 해설. */
    public static final class TopicPlayback {
        public final String currentId;
        public final NarrationPlayer.State state;
        public final long positionMs;
        public final long durationMs;
        public final Set<String> completed;

        TopicPlayback(String currentId, NarrationPlayer.State state, long positionMs, long durationMs,
                      Set<String> completed) {
            this.currentId = currentId;
            this.state = state;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
            this.completed = completed;
        }
    }

    public final StoryContent story = StoryContent.jeongneung();
    public final NarrationPlayer player;
    public final QuestionController questions;
    public final PresenceGate presenceGate;
    /** 주제별 도슨트 해설 목록과 오디오 설정. */
    public final NarrationCatalog catalog;
    public final AudioSettings audioSettings;
    /** 개발 설정으로 실제 질문 서버에 연결했는지. false면 모의 응답. */
    public final boolean usingServer;

    // 화면을 다시 만들 때 되살릴 상태
    public Mode mode = Mode.HIDDEN;
    /** 장소 상세에서 해설을 열었으면 그 장소 id. 펼친 플레이어에서 뒤로 가면 이 상세로 돌아간다. */
    public String returnSiteId;
    public int speedIndex;
    public boolean largeTranscript;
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
    private VoiceNote voiceNote = VoiceNote.NONE;

    private Host host;

    private static final String TOPIC_PREFS = "narration_topics";
    private final AmbientMixer mixer;
    private final MutableLiveData<TopicPlayback> topicPlayback = new MutableLiveData<>();
    private final Set<String> completedTopics = new HashSet<>();
    /** 지금 플레이어에 올린 주제. null이면 기본 해설. */
    private NarrationTopic currentTopic;
    /** 주제를 고른 뒤 파일 준비가 끝나면 바로 재생한다(사용자가 카드를 눌러 요청한 경우만). */
    private boolean playWhenReady;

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
        // VOICE_API_BASE_URL이 설정된 빌드는 서버의 인물 목소리를 먼저 쓰고, 아니면 기기 목소리만 쓴다.
        voice = new AnswerVoice(application, this, ServerPersonaVoice.create(application));
        catalog = NarrationCatalog.load(application);
        audioSettings = new AudioSettings(application);
        completedTopics.addAll(application.getSharedPreferences(TOPIC_PREFS, 0)
                .getStringSet("completed", new HashSet<>()));
        player = new NarrationPlayer(application, this);
        mixer = new AmbientMixer(application, audioSettings, player::getPositionMs);
        audioSettings.addListener(this);
        player.setVolume(MixerMath.narrationVolume(audioSettings.get()));
        player.load(story.audioAsset, story.siteName + " · " + story.title);
    }

    // --- 주제별 해설 ---

    public NarrationTopic currentTopic() {
        return currentTopic;
    }

    public LiveData<TopicPlayback> topicPlayback() {
        return topicPlayback;
    }

    /** 화면에 보여줄 지금 해설 제목. */
    public String nowPlayingTitle() {
        return currentTopic != null ? currentTopic.title : story.title;
    }

    /** 지금 해설의 대본(글자) 경로. */
    public String transcriptAsset() {
        return currentTopic != null ? currentTopic.scriptAsset : story.transcriptAsset();
    }

    /**
     * 주제 카드를 눌렀을 때. 같은 주제면 이어 듣기, 다른 주제면 이전 해설·배경음을 정리하고 새 파일을 준비한 뒤 재생한다.
     * 음성 파일이 없는 주제는 재생하지 않는다(화면은 "준비 중"). 이때 null을 돌려준다.
     */
    public PresenceGate.Verdict playTopic(String narrationId) {
        NarrationTopic topic = catalog.find(narrationId);
        if (topic == null || !topic.hasAudio()) return null;
        PresenceGate.Verdict verdict = presenceGate.check();
        if (verdict != PresenceGate.Verdict.ON_SITE) return verdict;
        voice.stop();
        if (topic == currentTopic && player.getState() != NarrationPlayer.State.ERROR) {
            if (player.getState() == NarrationPlayer.State.LOADING) playWhenReady = true;
            else if (player.getState() != NarrationPlayer.State.PLAYING) player.play();
            return verdict;
        }
        switchTo(topic);
        return verdict;
    }

    /** 장소 상세의 기본 해설 시작. 주제를 듣던 중이면 기본 해설로 바꿔 재생한다. */
    public PresenceGate.Verdict playBasic() {
        if (currentTopic == null) return playNarration();
        PresenceGate.Verdict verdict = presenceGate.check();
        if (verdict != PresenceGate.Verdict.ON_SITE) return verdict;
        voice.stop();
        switchTo(null);
        return verdict;
    }

    private void switchTo(NarrationTopic topic) {
        player.pause();
        mixer.setTopic(topic);
        currentTopic = topic;
        playWhenReady = true;
        positionMs = 0;
        durationMs = topic != null ? topic.durationMs : 0;
        String audio = topic != null ? topic.audioAsset : story.audioAsset;
        String title = topic != null ? topic.title : story.title;
        player.load(audio, story.siteName + " · " + title);
        if (host != null) host.onNarrationChanged();
        publishTopic();
    }

    @Override
    public void onAudioSettingsChanged(AudioSettings.Levels levels) {
        player.setVolume(MixerMath.narrationVolume(levels));
    }

    private void publishTopic() {
        topicPlayback.setValue(new TopicPlayback(currentTopic == null ? null : currentTopic.narrationId,
                player == null ? NarrationPlayer.State.IDLE : player.getState(), positionMs, durationMs,
                new HashSet<>(completedTopics)));
    }

    private void markCompleted(NarrationTopic topic) {
        if (topic == null || !completedTopics.add(topic.narrationId)) return;
        getApplication().getSharedPreferences(TOPIC_PREFS, 0).edit()
                .putStringSet("completed", new HashSet<>(completedTopics)).apply();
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
        questions.close();
        voice.release();
        audioSettings.removeListener(this);
        mixer.release();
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

    /** Explicitly dismissing the player stops both audio channels without auto-resume. */
    public void stopForMap() {
        player.pause();
        voice.stop();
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
    public void setAnswerSpeed(float value) { voice.setSpeed(value); }

    public void toggleAnswerVoice() {
        if (voice.isActive()) {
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
            playWhenReady = false;
        }
        // 생성자에서 player를 만들기 전(LOADING 첫 알림)에는 믹서가 아직 없다.
        if (mixer != null) {
            switch (state) {
                case PLAYING:
                    mixer.onNarrationPlaying();
                    break;
                case PAUSED:
                    mixer.onNarrationPaused();
                    break;
                case COMPLETED:
                    mixer.onNarrationCompleted();
                    markCompleted(currentTopic);
                    break;
                case ERROR:
                    mixer.stopNow();
                    break;
                default:
                    break;
            }
        }
        if (host != null) host.onStateChanged(state);
        publishTopic();
        if (state == NarrationPlayer.State.READY && playWhenReady) {
            // 카드·시작 버튼으로 요청한 재생. 현장 확인은 요청 시점에 이미 통과했다.
            playWhenReady = false;
            player.play();
        }
    }

    @Override
    public void onProgress(long positionMs, long durationMs) {
        this.positionMs = positionMs;
        this.durationMs = durationMs;
        if (host != null) host.onProgress(positionMs, durationMs);
        publishTopic();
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
     * 정상·부분 답변만 음성으로 낸다. 전면 화면·현재 질문·현장 확인을 다시 확인한다.
     * 인물 목소리는 질문 전송 후 20초까지만 기다리고, 넘거나 실패하면 기기 목소리로 대신 읽는다(AUDIO03).
     */
    private void speakIfAllowed(QuestionResult result, boolean firstDelivery) {
        if (result == null || result != lastResult || !result.voiceEligible
                || !result.status.hasAnswer() || result.text == null) return;
        if (!foreground || (firstDelivery && mode != Mode.QUESTION)) return;
        if (presenceGate.check() != PresenceGate.Verdict.ON_SITE) {
            voiceNote = VoiceNote.NOT_ON_SITE;
            notifyVoice();
            return;
        }
        // 다시 듣기는 새로 20초를 기다린다. 첫 음성 기한이 이미 지났으면 바로 기기 목소리로 읽는다.
        long personaWait = firstDelivery
                ? FIRST_VOICE_LIMIT_MS - (SystemClock.elapsedRealtime() - sentAtMs)
                : FIRST_VOICE_LIMIT_MS;
        voiceNote = VoiceNote.NONE;
        player.pause();
        voice.speak(story.siteId, result.text, result.clientRequestId, personaWait);
        notifyVoice();
    }

    @Override
    public void onVoiceStarted(String utteranceId, AnswerVoice.Kind kind) {
        // 인물 목소리를 쓸 수 있는 빌드에서 기기 목소리로 대신 읽으면 목소리가 다름을 알린다.
        voiceNote = kind == AnswerVoice.Kind.DEVICE && voice.hasPersonaVoice()
                ? VoiceNote.DEVICE_VOICE : VoiceNote.NONE;
        notifyVoice();
    }

    @Override
    public void onVoiceFinished(String utteranceId) {
        notifyVoice();
    }

    @Override
    public void onVoiceFailed(String utteranceId) {
        voiceNote = VoiceNote.FAILED;
        notifyVoice();
    }

    private void notifyVoice() {
        if (host == null) return;
        boolean available = lastResult != null && lastResult.voiceEligible && lastResult.status.hasAnswer();
        host.onVoiceChanged(available, voice.isActive(), voiceNote);
    }
}
