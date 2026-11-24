package kr.doggabi.masil.narration;

import android.app.Application;
import android.os.SystemClock;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.chat.FirebaseQuestionTokenProvider;
import kr.doggabi.masil.chat.QuestionEndpoint;
import kr.doggabi.masil.chat.UnavailableQuestionApi;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import kr.doggabi.masil.chat.AiDevConfig;
import kr.doggabi.masil.chat.AnswerStatus;
import kr.doggabi.masil.chat.HttpQuestionApi;
import kr.doggabi.masil.chat.MainThreadScheduler;
import kr.doggabi.masil.chat.QuestionApi;
import kr.doggabi.masil.chat.QuestionController;
import kr.doggabi.masil.chat.QuestionResult;
import kr.doggabi.masil.chat.ConversationLog;
import kr.doggabi.masil.chat.Scheduler;
import kr.doggabi.masil.chat.ReportTracker;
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
        default void onConversationCleared() { }
        default void onIdentityChanged() { }
        /** 다른 장소 이야기로 바뀌었을 때(인물·사진·추천 질문·인사말을 다시 그린다). */
        default void onStoryChanged() { }
        void onVoiceChanged(boolean available, boolean speaking, VoiceNote note);

        /** 재생 대상이 기본 해설과 주제별 해설 사이에서 바뀌었을 때(제목·대본을 다시 그림). */
        void onNarrationChanged();

        /** 신고 접수 완료. answerId는 이미 신고된 답변 ID. */
        default void onReported(String answerId) { }
        /** 신고 실패. retryable이면 같은 clientReportId로 재전송 가능. */
        default void onReportFailed(boolean retryable) { }
    }

    /** 장소 상세의 기본 해설과 주제 카드가 공유하는 재생 상태. */
    public static final class TopicPlayback {
        public final String currentId;
        public final NarrationPlayer.State state;
        public final long positionMs;
        public final long durationMs;
        public final Set<String> completed;
        public final Set<String> started;

        TopicPlayback(String currentId, NarrationPlayer.State state, long positionMs, long durationMs,
                      Set<String> completed, Set<String> started) {
            this.currentId = currentId;
            this.state = state;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
            this.completed = completed;
            this.started = started;
        }
    }

    public final ConversationLog conversation = new ConversationLog(SystemClock::elapsedRealtime);
    public StoryContent story = StoryContent.jeongneung();
    /** 현장 확인을 통과해 해설을 시작한 장소. 같은 장소 해설을 멈췄다 다시 들을 때는 위치를 다시 확인하지 않는다. */
    private String verifiedSiteId;
    public final NarrationPlayer player;
    public QuestionController questions;
    private QuestionApi questionApi;
    private final String endpoint;
    private FirebaseAuth firebaseAuth;
    private FirebaseAuth.AuthStateListener authListener;
    private String observedUid;
    private String questionSiteId, questionStoryId;
    /** 현재 선택한 장소의 해설·질문·답변 음성에 적용하는 현장 판정. */
    public final PresenceGate presenceGate;
    /** 주제별 해설 목록과 오디오 설정. */
    public NarrationCatalog catalog;
    /** catalog·suggestions를 읽은 화면 언어. */
    private String contentLanguage;
    public kr.doggabi.masil.collection.ListeningBundle collectionBundle;
    public final AudioSettings audioSettings;
    /** 인증 방식과 질문 서버 주소가 구성되어 있는지. 실제 호출 성공과는 구분한다. */
    public final boolean usingServer;
    public final boolean usingFirebaseAuth;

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
    private kr.doggabi.masil.chat.SuggestedAnswers suggestions;
    private boolean lastCanRetry;

    private final Scheduler scheduler = new MainThreadScheduler();
    private final AnswerVoice voice;
    private boolean foreground;
    private long sentAtMs;
    private Scheduler.Task sessionExpiry;
    private VoiceNote voiceNote = VoiceNote.NONE;

    private final ReportTracker reports = new ReportTracker();

    private Host host;

    private static final String TOPIC_PREFS = "narration_topics";
    /** 주제별 '다 들음' 표시를 남긴 화면 언어. */
    private static final String HEARD_LANGUAGE = "language";
    private final AmbientMixer mixer;
    private final MutableLiveData<TopicPlayback> topicPlayback = new MutableLiveData<>();
    private final Set<String> completedTopics = new HashSet<>();
    private final Map<String, Long> resumePositions = new HashMap<>();
    /** 지금 플레이어에 올린 주제. null이면 기본 해설. */
    private NarrationTopic currentTopic;
    /** One record per story playback session; pause/resume does not create another start. */
    private boolean narrationStartRecorded;
    /** 기본 해설에 깔 배경음(없으면 null). 믹서에만 쓰고 재생 목록·완료 기록에는 넣지 않는다. */
    private NarrationTopic basicAmbience;
    /** 주제를 고른 뒤 파일 준비가 끝나면 바로 재생한다(사용자가 카드를 눌러 요청한 경우만). */
    private final PendingPlay pendingPlay = new PendingPlay();

    /** 화면 언어가 바뀐 뒤 화면이 다시 그려질 때 부른다: 주제 목록과 추천 질문을 그 언어로 다시 읽는다. */
    public void refreshContentLanguage() {
        String now = kr.doggabi.masil.auth.AppLanguage.current(getApplication()).tag;
        if (now.equals(contentLanguage)) return;
        contentLanguage = now;
        catalog = NarrationCatalog.load(getApplication());
        suggestions = kr.doggabi.masil.chat.SuggestedAnswers.load(getApplication(), story.siteId, story.storyId);
        collectionBundle = kr.doggabi.masil.collection.ListeningBundle.load(getApplication(), story.storyId);
        basicAmbience = BasicAmbience.load(getApplication(), story.siteId, story.audioAsset);
        if (currentTopic != null) {
            for (NarrationTopic topic : catalog.forSite(currentTopic.siteId)) {
                if (topic.narrationId.equals(currentTopic.narrationId)) currentTopic = topic;
            }
        }
        // 이 ViewModel은 화면이 다시 그려져도 살아 있어서, 이미 불러 둔 음원은 예전 언어의 것이다.
        // 같은 이야기(또는 주제)를 새 언어의 음원으로 다시 불러 처음부터 듣게 하고, 그동안 들은 기록은 지운다.
        forgetListening();
        player.pause();
        pendingPlay.cancel();
        positionMs = 0;
        durationMs = currentTopic != null ? currentTopic.durationMs : 0;
        String audio = currentTopic != null ? currentTopic.audioAsset
                : kr.doggabi.masil.site.LocalizedContent.audio(getApplication(), story.audioAsset);
        String title = currentTopic != null ? currentTopic.title
                : kr.doggabi.masil.site.LocalizedContent.phrase(getApplication(), story.title);
        player.load(audio, siteLabel(story) + " · " + title);
        if (host != null) host.onNarrationChanged();
        publishTopic();
    }

    /**
     * 듣던 중에 화면 언어를 바꾸면 그동안 들은 기록을 지우고 새 언어로 처음부터 듣게 한다(2026-11-24 결정).
     * 지우는 것: 도감에 담기 전의 청취 구간(80% 계산), 이어 듣기 위치, 주제별 '다 들음' 표시.
     * 이미 도감에 담은 이야기는 서버에 있으므로 그대로다.
     */
    private void forgetListening() {
        kr.doggabi.masil.collection.CollectionHooks.onNarrationSessionEnded(this);
        resumePositions.clear();
        completedTopics.clear();
        getApplication().getSharedPreferences(TOPIC_PREFS, 0).edit()
                .putStringSet("completed", new HashSet<>()).putString(HEARD_LANGUAGE, contentLanguage).apply();
    }

    /** 재생 알림에 쓰는 장소 이름(화면 언어). */
    private String siteLabel(StoryContent content) {
        return kr.doggabi.masil.site.SiteNames.site(getApplication(), content.siteId, content.siteName);
    }

    public NarrationViewModel(@NonNull Application application) {
        super(application);
        AiDevConfig config = AiDevConfig.load(application);
        presenceGate = PresenceGate.forBuild(application, config);
        presenceGate.selectSite(story.siteId);
        endpoint = config != null ? config.baseUrl : BuildConfig.API_BASE_URL;
        usingFirebaseAuth = (config == null || config.firebaseAuth)
                && QuestionEndpoint.allowed(endpoint, BuildConfig.DEBUG)
                && AuthSession.isConfigured(application);
        usingServer = config != null && !config.firebaseAuth || usingFirebaseAuth;
        questionApi = usingFirebaseAuth ? firebaseApi()
                : config != null && !config.firebaseAuth ? new HttpQuestionApi(config, presenceGate)
                : new UnavailableQuestionApi(scheduler);
        questionSiteId = story.siteId;
        questionStoryId = story.storyId;
        questions = new QuestionController(questionApi, scheduler, this, questionSiteId, questionStoryId, this::answerLanguage);
        // VOICE_API_BASE_URL이 설정된 빌드는 서버의 인물 목소리를 먼저 쓰고, 아니면 기기 목소리만 쓴다.
        voice = new AnswerVoice(application, this, ServerPersonaVoice.create(application));
        catalog = NarrationCatalog.load(application);
        contentLanguage = kr.doggabi.masil.auth.AppLanguage.current(application).tag;
        suggestions = kr.doggabi.masil.chat.SuggestedAnswers.load(application, story.siteId, story.storyId);
        collectionBundle = kr.doggabi.masil.collection.ListeningBundle.load(application, story.storyId);
        audioSettings = new AudioSettings(application);
        android.content.SharedPreferences topics = application.getSharedPreferences(TOPIC_PREFS, 0);
        // '다 들음' 표시는 그것을 들은 언어의 것이다. 앱을 껐다 켠 사이에 화면 언어가 바뀌었으면 지운다
        // (언어를 적어 두기 전의 기록은 한국어로 들은 것이다).
        if (contentLanguage.equals(topics.getString(HEARD_LANGUAGE, "ko"))) {
            completedTopics.addAll(topics.getStringSet("completed", new HashSet<>()));
        } else {
            topics.edit().putStringSet("completed", new HashSet<>()).apply();
        }
        topics.edit().putString(HEARD_LANGUAGE, contentLanguage).apply();
        basicAmbience = BasicAmbience.load(application, story.siteId, story.audioAsset);
        player = new NarrationPlayer(application, this);
        mixer = new AmbientMixer(application, audioSettings, player::getPositionMs);
        audioSettings.addListener(this);
        player.setVolume(MixerMath.narrationVolume(audioSettings.get()));
        player.load(kr.doggabi.masil.site.LocalizedContent.audio(getApplication(), story.audioAsset), siteLabel(story) + " · " + kr.doggabi.masil.site.LocalizedContent.phrase(getApplication(), story.title));
        if (usingFirebaseAuth) {
            firebaseAuth = FirebaseAuth.getInstance();
            observedUid = uid(firebaseAuth.getCurrentUser());
            authListener = auth -> {
                FirebaseUser user = auth.getCurrentUser();
                String next = uid(user), previous = observedUid;
                observedUid = next;
                if (java.util.Objects.equals(previous, next)) return;
                // First anonymous identity belongs to this explicit first question.
                if (previous == null && user != null && user.isAnonymous()) return;
                resetIdentity();
            };
            firebaseAuth.addAuthStateListener(authListener);
        }
    }

    private static String uid(FirebaseUser user) { return user == null ? null : user.getUid(); }

    /** 지금 앱 언어로 답변을 받는다(한국어는 null). 대화 도중 언어를 바꾸면 다음 질문부터 새 언어다. */
    private String answerLanguage() {
        return kr.doggabi.masil.auth.AppLanguage.current(getApplication()).answerLanguage();
    }

    private QuestionApi firebaseApi() {
        return new HttpQuestionApi(endpoint, presenceGate, new FirebaseQuestionTokenProvider(getApplication()));
    }

    private void resetIdentity() {
        questions.close();
        if (sessionExpiry != null) sessionExpiry.cancel();
        conversation.clear();
        myQuestion = null; lastResult = null; lastCanRetry = false; slow = false; sending = false;
        reports.reset();
        voice.stop(); pausePlayback();
        questionApi = firebaseApi();
        questions = new QuestionController(questionApi, scheduler, this, questionSiteId, questionStoryId, this::answerLanguage);
        if (host != null) {
            host.onSendingChanged(false);
            host.onIdentityChanged();
        }
        notifyVoice();
    }

    // --- 장소(이야기) 전환 ---

    /**
     * 다른 장소의 기본 이야기로 바꾼다(정릉 ↔ 심우장). 같은 이야기면 아무것도 하지 않는다.
     * 재생 중인 해설·답변 음성·배경음을 멈추고, 대화·추천 질문·도감 묶음·질문 장소를 새 장소 것으로 바꾼다.
     * 새 음원은 불러오기만 하고 재생은 호출한 쪽(기본 해설 시작·주제 카드)이 요청한다.
     * @return 장소가 바뀌었으면 true
     */
    public boolean selectStory(StoryContent next) {
        if (next == null || (next.siteId.equals(story.siteId) && next.storyId.equals(story.storyId))) return false;
        voice.stop();
        player.pause();
        pendingPlay.cancel();
        questions.close();
        if (sessionExpiry != null) sessionExpiry.cancel();
        conversation.clear();
        myQuestion = null; lastResult = null; lastCanRetry = false; slow = false; sending = false;
        reports.reset();
        story = next;
        narrationStartRecorded = false;
        currentTopic = null;
        returnSiteId = next.siteId;
        suggestions = kr.doggabi.masil.chat.SuggestedAnswers.load(getApplication(), next.siteId, next.storyId);
        collectionBundle = kr.doggabi.masil.collection.ListeningBundle.load(getApplication(), next.storyId);
        basicAmbience = BasicAmbience.load(getApplication(), next.siteId, next.audioAsset);
        // 서버 연결 설정은 선택한 장소/이야기를 덮어쓰지 않는다.
        questionSiteId = next.siteId;
        questionStoryId = next.storyId;
        presenceGate.selectSite(next.siteId);
        questions = new QuestionController(questionApi, scheduler, this, questionSiteId, questionStoryId, this::answerLanguage);
        positionMs = 0;
        durationMs = 0;
        player.load(kr.doggabi.masil.site.LocalizedContent.audio(getApplication(), next.audioAsset), siteLabel(next) + " · " + kr.doggabi.masil.site.LocalizedContent.phrase(getApplication(), next.title));
        if (host != null) {
            host.onSendingChanged(false);
            host.onStoryChanged();
            host.onNarrationChanged();
        }
        notifyVoice();
        publishTopic();
        return true;
    }

    // --- 주제별 해설 ---

    public NarrationTopic currentTopic() {
        return currentTopic;
    }

    /** 지금 해설 음원의 말소리 구간(ms). 대본의 읽는 문장 표시에 쓴다. 없으면 null. */
    public long[][] currentSpeech() {
        NarrationTopic track = currentTopic != null ? currentTopic : basicAmbience;
        return track == null ? null : track.speech;
    }

    public LiveData<TopicPlayback> topicPlayback() {
        return topicPlayback;
    }

    /** 화면에 보여줄 지금 해설 제목. */
    public String nowPlayingTitle() {
        return currentTopic != null ? currentTopic.title : kr.doggabi.masil.site.LocalizedContent.phrase(getApplication(), story.title);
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
        PresenceGate.Verdict verdict = presenceGate.check(topic.siteId);
        if (verdict != PresenceGate.Verdict.ON_SITE) return verdict;
        verifiedSiteId = topic.siteId;
        // 다른 장소의 주제를 고르면 그 장소 이야기로 먼저 바꾼다(이전 장소 해설·배경음·대화 정리).
        if (!topic.siteId.equals(story.siteId)) selectStory(StoryContent.forSite(topic.siteId));
        voice.stop();
        if (topic == currentTopic && player.getState() != NarrationPlayer.State.ERROR) {
            if (player.getState() == NarrationPlayer.State.LOADING) pendingPlay.request();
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
        verifiedSiteId = story.siteId;
        voice.stop();
        switchTo(null);
        return verdict;
    }

    private void switchTo(NarrationTopic topic) {
        player.pause();
        currentTopic = topic;
        pendingPlay.request();
        positionMs = 0;
        durationMs = topic != null ? topic.durationMs : 0;
        String audio = topic != null ? topic.audioAsset : kr.doggabi.masil.site.LocalizedContent.audio(getApplication(), story.audioAsset);
        String title = topic != null ? topic.title : story.title;
        player.load(audio, siteLabel(story) + " · " + title);
        if (host != null) host.onNarrationChanged();
        publishTopic();
    }

    @Override
    public void onAudioSettingsChanged(AudioSettings.Levels levels) {
        player.setVolume(MixerMath.narrationVolume(levels));
    }

    private void publishTopic() {
        topicPlayback.setValue(new TopicPlayback(currentTrackId(),
                player == null ? NarrationPlayer.State.IDLE : player.getState(), positionMs, durationMs,
                new HashSet<>(completedTopics), new HashSet<>(resumePositions.keySet())));
    }

    private String currentTrackId() {
        return currentTopic == null ? story.storyId : currentTopic.narrationId;
    }

    private void markCompleted(String trackId) {
        resumePositions.remove(trackId);
        if (!completedTopics.add(trackId)) return;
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
        kr.doggabi.masil.collection.CollectionHooks.onNarrationSessionEnded(this); // 저장 안 한 도감 청취 기록 정리 (지훈)
        if (firebaseAuth != null && authListener != null) firebaseAuth.removeAuthStateListener(authListener);
        questions.close();
        if (sessionExpiry != null) sessionExpiry.cancel();
        conversation.clear();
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
        verifiedSiteId = story.siteId;
        voice.stop();
        // 방금 다른 장소로 바꿔 음원을 불러오는 중이면 준비가 끝나는 즉시 재생한다.
        if (player.getState() == NarrationPlayer.State.LOADING) pendingPlay.request();
        else player.play();
        return verdict;
    }

    /** 일시정지한 해설을 이어 들을 수 있는지. 이 장소에서 이미 현장 확인을 통과해 시작한 해설만 해당한다. */
    public boolean canResumeWithoutPresence() {
        return player.getState() == NarrationPlayer.State.PAUSED && story.siteId.equals(verifiedSiteId);
    }

    /** 일시정지한 해설을 위치 확인 없이 이어서 재생한다(시작할 때 이미 확인함). */
    public void resumeNarration() {
        if (!canResumeWithoutPresence()) return;
        voice.stop();
        player.play();
    }

    /**
     * 해설을 멈추고, 음원을 불러오는 중(LOADING)에 예약해 둔 재생도 취소한다.
     * LOADING 중에는 player.pause()가 아무 일도 하지 않으므로 예약을 지우지 않으면 READY가 될 때 재생이 시작된다.
     */
    public void pausePlayback() {
        pendingPlay.cancel();
        player.pause();
    }

    /** 예약된 재생만 취소한다. 이미 재생 중인 해설은 그대로 둔다(질문 화면 전환). */
    public void cancelPendingPlay() {
        pendingPlay.cancel();
    }

    /** Explicitly dismissing the player stops both audio channels without auto-resume. */
    public void stopForMap() {
        pausePlayback();
        voice.stop();
    }

    /** Client-side candidates only; the server rechecks receipt, ownership, reporting and expiry. */
    public boolean hasSummaryCandidates() {
        expireConversationIfIdle();
        if (summaryCandidate(lastResult)) return true;
        for (ConversationLog.Turn turn : conversation.previous()) {
            if (summaryCandidate(turn.result)) return true;
        }
        return false;
    }

    private static boolean summaryCandidate(QuestionResult result) {
        return result != null && result.status != null && result.status.hasAnswer()
                && result.needsReceipt() && !result.sources.isEmpty() && result.errorCode == null
                && result.text != null && !result.text.isBlank();
    }

    public boolean hasSessionData() {
        return myQuestion != null || player.getState() == NarrationPlayer.State.PLAYING
                || player.getState() == NarrationPlayer.State.PAUSED
                || player.getState() == NarrationPlayer.State.COMPLETED;
    }

    /** Only after explicit discard. The old controller rejects late replies. */
    public void discardSessionForPlaceChange() {
        // Same ViewModel survives map changes: explicitly end collection state before player reload
        // emits another position=0 progress event under this object.
        kr.doggabi.masil.collection.CollectionHooks.onNarrationSessionEnded(this);
        questions.close();
        if (sessionExpiry != null) sessionExpiry.cancel();
        conversation.clear();
        myQuestion = null; lastResult = null; lastCanRetry = false; slow = false; sending = false;
        voice.stop(); voiceNote = VoiceNote.NONE;
        questions = new QuestionController(questionApi, scheduler, this, questionSiteId, questionStoryId, this::answerLanguage);
        positionMs = 0; durationMs = 0;
        player.load(kr.doggabi.masil.site.LocalizedContent.audio(getApplication(), story.audioAsset), siteLabel(story) + " · " + kr.doggabi.masil.site.LocalizedContent.phrase(getApplication(), story.title));
        notifyVoice();
    }

    /** 인증 준비를 질문 생성·15초 응답 제한과 분리한다. 자동 질문은 보내지 않는다. */
    public void prepareQuestionIdentity() {
        if (questionApi instanceof HttpQuestionApi api) api.prepareIdentity();
    }

    public QuestionResult getLastResult() { return lastResult; }

    /** 현재 답변을 지정한 사유로 신고한다. 이미 신고됐거나 진행 중이면 무시한다. */
    public void submitReport(String answerId, String reason) {
        if (lastResult == null || answerId == null || !answerId.equals(lastResult.answerId)) return;
        if (reports.isReported(answerId)) {
            if (host != null) host.onReported(answerId);
            return;
        }
        ReportTracker.Attempt attempt = reports.begin(answerId, reason);
        if (attempt == null) return;
        questionApi.report(answerId, reason, attempt.clientReportId, new QuestionApi.ReportCallback() {
            @Override public void onReported() {
                if (!reports.succeed(attempt)) return;
                if (host != null && lastResult != null && answerId.equals(lastResult.answerId))
                    host.onReported(answerId);
            }
            @Override public void onReportFailed(boolean retryable) {
                if (!reports.fail(attempt, retryable)) return;
                if (host != null && lastResult != null && answerId.equals(lastResult.answerId))
                    host.onReportFailed(retryable);
            }
        });
    }

    /** 현재 답변이 이미 신고 완료됐는지. */
    public boolean isCurrentAnswerReported() {
        return lastResult != null && reports.isReported(lastResult.answerId);
    }

    /** 질문 입력을 시작하면 해설을 멈춘다. */
    public void onQuestionInputStarted() {
        pausePlayback();
    }

    public QuestionController.SubmitResult submit(String text) {
        expireConversationIfIdle();
        QuestionController.SubmitResult result = questions.submit(text);
        if (result == QuestionController.SubmitResult.SENT) {
            myQuestion = QuestionController.normalize(text);
            pausePlayback();
            voice.stop();
        }
        return result;
    }

    public kr.doggabi.masil.chat.SuggestedAnswers getSuggestions() { return suggestions; }

    /** 추천 질문 칩: 검수 답변을 바로 보여 주고 미리 만든 음성을 재생한다. 서버 질문·차감 없음. */
    public boolean askSuggested(String id) {
        kr.doggabi.masil.chat.SuggestedAnswers.Item item = suggestions.find(id);
        if (item == null || questions.isSending()) return false;
        expireConversationIfIdle();
        QuestionResult result = item.toResult(java.util.UUID.randomUUID().toString());
        conversation.addCompleted(item.question, result);
        scheduleSessionExpiry();
        myQuestion = item.question;
        lastResult = result;
        lastCanRetry = false;
        slow = false;
        sentAtMs = SystemClock.elapsedRealtime();
        voiceNote = VoiceNote.NONE;
        pausePlayback();
        voice.stop();
        if (host != null) host.onResult(result, false);
        speakIfAllowed(result, true);
        notifyVoice();
        return true;
    }

    public void retry() {
        if (questions.retry()) {
            pausePlayback();
            voice.stop();
        }
    }

    public void cancelQuestion() {
        questions.cancel();
    }

    /** 답변 듣기/멈추기 버튼. */
    public void setAnswerSpeed(float value) { voice.setSpeed(value); }

    public boolean answerVoiceActive() { return voice.isActive(); }

    /** 지금 나오는 답변 목소리의 크기(0~1, 알 수 없으면 -1). 질문 화면의 파형이 읽는다. */
    public float answerVoiceLevel() { return voice.level(); }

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
        if (foreground) expireConversationIfIdle();
        if (!foreground) voice.stop();
    }

    private void expireConversationIfIdle() {
        if (!questions.isSending() && conversation.expireIfIdle()) {
            questions.close();
            questions = new QuestionController(questionApi, scheduler, this, questionSiteId, questionStoryId, this::answerLanguage);
            myQuestion = null; lastResult = null; lastCanRetry = false; slow = false;
            voice.stop();
            if (host != null) host.onConversationCleared();
        }
    }

    private void scheduleSessionExpiry() {
        if (sessionExpiry != null) sessionExpiry.cancel();
        sessionExpiry = scheduler.schedule(this::expireConversationIfIdle, ConversationLog.IDLE_LIMIT_MS + 1);
    }

    // --- 해설 ---

    @Override
    public void onStateChanged(NarrationPlayer.State state) {
        if (state == NarrationPlayer.State.PLAYING && !narrationStartRecorded
                && NarrationStartApi.isConfigured()) {
            narrationStartRecorded = true;
            NarrationStartApi.record(story.siteId, story.storyId);
        }
        if (state == NarrationPlayer.State.ERROR) {
            positionMs = 0;
            durationMs = 0;
            pendingPlay.cancel();
        }
        // 생성자에서 player를 만들기 전(LOADING 첫 알림)에는 믹서가 아직 없다.
        if (mixer != null) {
            switch (state) {
                case LOADING:
                    mixer.setTopic(currentTopic != null ? currentTopic : basicAmbience);
                    break;
                case PLAYING:
                    mixer.onNarrationPlaying();
                    break;
                case PAUSED:
                    mixer.onNarrationPaused();
                    break;
                case COMPLETED:
                    mixer.onNarrationCompleted();
                    markCompleted(currentTrackId());
                    break;
                case ERROR:
                    mixer.setTopic(null);
                    break;
                default:
                    break;
            }
        }
        if (host != null) host.onStateChanged(state);
        publishTopic();
        if (state == NarrationPlayer.State.READY) {
            Long resumePosition = resumePositions.get(currentTrackId());
            if (resumePosition != null) player.seekTo(resumePosition);
            if (pendingPlay.consumeOnReady()) player.play();
        }
    }

    @Override
    public void onProgress(long positionMs, long durationMs) {
        this.positionMs = positionMs;
        this.durationMs = durationMs;
        if ((player.getState() == NarrationPlayer.State.PLAYING
                || player.getState() == NarrationPlayer.State.PAUSED) && positionMs > 0 && positionMs < durationMs) {
            resumePositions.put(currentTrackId(), positionMs);
        }
        kr.doggabi.masil.collection.CollectionHooks.onBundleProgress(getApplication(), this, story.storyId,
                collectionBundle, currentTrackId(),
                positionMs, durationMs);
        if (host != null) host.onProgress(positionMs, durationMs);
        publishTopic();
    }

    // --- 질문 ---

    @Override
    public void onRequestStarted(kr.doggabi.masil.chat.QuestionRequest request, boolean retry) {
        if (sessionExpiry != null) sessionExpiry.cancel();
        conversation.start(request, retry);
        myQuestion = request.question;
    }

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
        conversation.complete(result);
        scheduleSessionExpiry();
        lastResult = result;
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
        pausePlayback();
        if (result.isSuggested()) playSuggested(result);
        else voice.speak(story.siteId, result.text, result.clientRequestId, personaWait, result.language);
        notifyVoice();
    }

    private void playSuggested(QuestionResult result) {
        byte[] wav;
        try (java.io.InputStream in = getApplication().getAssets().open(result.suggestedAudioAsset)) {
            wav = kr.doggabi.masil.core.Streams.bytes(in);
        } catch (java.io.IOException e) {
            voice.speak(story.siteId, result.text, result.clientRequestId, 0, result.language);
            return;
        }
        voice.playRecorded(wav, result.text, result.clientRequestId);
    }

    @Override
    public void onVoiceStarted(String utteranceId, AnswerVoice.Kind kind) {
        // 인물 목소리를 쓸 수 있는 빌드에서 기기 목소리로 대신 읽으면 목소리가 다름을 알린다.
        voiceNote = kind == AnswerVoice.Kind.DEVICE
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
