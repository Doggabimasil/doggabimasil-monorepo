package kr.doggabi.masil.narration;

import android.Manifest;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.constraintlayout.widget.Guideline;
import kr.doggabi.masil.map.HeritageMapFragment;
import kr.doggabi.masil.map.MapFocusRequest;
import kr.doggabi.masil.ui.SystemInsets;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import kr.doggabi.masil.ui.AppTextActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.text.DecimalFormat;
import java.util.Locale;

import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.auth.LoginRequiredDialog;
import kr.doggabi.masil.narration.NarrationViewModel.Mode;
import kr.doggabi.masil.chat.AnswerSource;
import kr.doggabi.masil.chat.ConversationLog;
import kr.doggabi.masil.chat.AnswerStatus;
import kr.doggabi.masil.chat.QuestionController;
import kr.doggabi.masil.chat.QuestionResult;
import kr.doggabi.masil.collection.CollectionSaver;
import kr.doggabi.masil.site.PresenceGate;
import kr.doggabi.masil.site.StoryContent;

/**
 * 도깨비불: 선택한 장소의 기본 해설 재생과 인물 질문.
 * 연주 Figma 48:1755 · 51:1942 기준으로 전체 해설·미니·대화를 오간다.
 */
public class NarrationActivity extends AppTextActivity implements NarrationViewModel.Host {

    private static final long SEEK_STEP_MS = 5_000;
    /** 배속 버튼을 누를 때마다 이 순서로 바뀐다(최대 2배). */
    private static final float[] SPEEDS = {1f, 1.25f, 1.5f, 1.75f, 2f, 0.75f};

    private final DecimalFormat speedFormat = new DecimalFormat("0.0#");

    private kr.doggabi.masil.location.LocationPermissionController locationPermission;
    private volatile int playbackLocationTicket;
    private com.google.android.material.snackbar.Snackbar locatingNotice;
    private boolean placeStartPending;
    private NarrationViewModel model;
    private StoryContent story;
    private NarrationPlayer player;

    private long positionMs;
    private long durationMs;

    private View expandedPlayer;
    private View miniPlayer;
    private View questionSheet;

    private TextView expandedMeta;
    private boolean imeVisible;
    private TextView transcript;
    private com.google.android.material.button.MaterialButton audioSettingsButton; // 재생 속도 버튼
    private android.widget.SeekBar expandedProgress;
    /** 사용자가 진행 막대를 끄는 중이면 재생 위치 갱신으로 막대가 튀지 않게 한다. */
    private boolean draggingProgress;
    private TextView expandedPosition;
    private TextView expandedDuration;
    private TextView narrationStatus;
    private MaterialButton playButton;

    private LinearProgressIndicator miniProgress;
    private TextView miniMeta;
    private MaterialButton miniPlayButton;

    private TextView questionNowPlaying;
    private NestedScrollView chatScroll;
    private TextView myQuestion;
    private View answerRow;
    private CircularProgressIndicator sendingIndicator;
    private TextView answerText;
    private View sourceRow;
    private LinearLayout sourceList;
    private MaterialButton retryButton;
    private MaterialButton cancelButton;
    private View reportButton;
    private View voiceRow;
    private MaterialButton voiceButton;
    private TextView voiceNote;
    private View answerBubble;
    private View holdLabelRow;
    private kr.doggabi.masil.ui.SheetDialog sourceDetails;
    private VoiceQuestionUi voiceQuestion;
    private final ActivityResultLauncher<String> microphonePermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (voiceQuestion != null) voiceQuestion.permissionResult(granted);
            });
    private EditText questionInput;
    private View sendButton;
    private TextView questionError;

    // 재생 알림 권한. 거부해도 해설은 재생되며 알림만 보이지 않는다.
    private final ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) NarrationPlaybackService.refresh(this);
            });

    public static final int TAB_COLLECTION = 0;
    public static final int TAB_MAP = 1;
    public static final int TAB_ACCOUNT = 2;
    private static final String TAB_STATE = "home.selectedTab";
    private int homeTab = TAB_MAP;
    private final Runnable hideHomeTabBody = () -> {
        if (homeTab == TAB_MAP) findViewById(R.id.homeTabBody).setVisibility(View.GONE);
    };
    private boolean restoreMiniPlayer;
    private final OnBackPressedCallback returnToMapOnBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { selectHomeTab(TAB_MAP); }
    };

    private final OnBackPressedCallback closeQuestionOnBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            if (model.mode == Mode.QUESTION) closeQuestion();
            else if (model.mode == Mode.EXPANDED) leaveExpandedPlayer();
            else { // 해설을 끝내기 전에 들은 이야기를 도감에 담을지 묻는다 (지훈 · collection/CollectionSaver)
                kr.doggabi.masil.collection.CollectionSaver.confirmLeave(NarrationActivity.this, story.storyId, story.siteId,
                        story.siteName, story.persona, story.title,
                        NarrationActivity.this::finishNarrationSession, () -> setMode(Mode.EXPANDED));
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SystemInsets.enableDarkEdgeToEdge(this);
        super.onCreate(savedInstanceState);
        locationPermission = new kr.doggabi.masil.location.LocationPermissionController(this);
        setContentView(R.layout.activity_narration);
        // 해설이 멈춰 있을 때도 볼륨 키가 벨소리가 아닌 미디어 볼륨을 조절하게 한다.
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        View root = findViewById(R.id.narration_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime());
            updateOverlayChrome();
            v.post(this::syncMapOverlay);
            return WindowInsetsCompat.CONSUMED;
        });

        model = new ViewModelProvider(this).get(NarrationViewModel.class);
        if (savedInstanceState != null && savedInstanceState.containsKey("narration.mode")) {
            model.mode = Mode.valueOf(savedInstanceState.getString("narration.mode"));
        } else if (opensNarrationOnEntry()) {
            model.mode = Mode.EXPANDED;
        }
        model.refreshContentLanguage();
        story = model.story;
        player = model.player;
        bindViews();
        watchTranscriptScroll();
        View expandedContent = findViewById(R.id.expanded_content);
        expandedContent.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot) v.post(this::fitTranscript);
        });
        kr.doggabi.masil.ui.PhotoAppBar.bind(findViewById(R.id.expanded_content),
                findViewById(R.id.expanded_photo), findViewById(R.id.expanded_app_bar_surface));
        bindStory();
        voiceQuestion = new VoiceQuestionUi(this, new VoiceQuestionUi.Host() {
            @Override public void requestPermission() { microphonePermission.launch(Manifest.permission.RECORD_AUDIO); }
            @Override public void pauseAudio() { model.stopForMap(); }
            @Override public void stopAnswer() { model.toggleAnswerVoice(); }
            @Override public void speed(float value) { model.setAnswerSpeed(value); }
            @Override public void askSuggested(String id) { model.askSuggested(id); }
            @Override public float voiceLevel() { return model.answerVoiceLevel(); }
        });
        voiceQuestion.setSuggestions(model.getSuggestions().items);

        playButton.setOnClickListener(v -> onPlayButton());
        miniPlayButton.setOnClickListener(v -> onPlayButton());
        findViewById(R.id.back_5_button).setOnClickListener(v -> player.seekBy(-SEEK_STEP_MS));
        findViewById(R.id.forward_5_button).setOnClickListener(v -> player.seekBy(SEEK_STEP_MS));
        expandedProgress.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) expandedPosition.setText(formatTime(progress)); // 끄는 동안 이동할 시각을 미리 보여 준다
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) { draggingProgress = true; }
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {
                draggingProgress = false;
                player.seekTo(bar.getProgress()); // 손을 뗀 위치로 한 번만 이동(재생·일시정지 상태는 그대로)
            }
        });
        // 재생 속도: 누르면 속도 목록이 아래로 펼쳐진다(느린 것부터, 지금 속도에 표시).
        audioSettingsButton.setOnClickListener(this::showSpeedMenu);
        findViewById(R.id.minimize_button).setOnClickListener(v -> leaveExpandedPlayer());
        findViewById(R.id.mini_row).setOnClickListener(v -> setMode(Mode.EXPANDED));
        findViewById(R.id.expanded_ask_button).setOnClickListener(v -> openQuestion());
        findViewById(R.id.question_close).setOnClickListener(v -> closeQuestion());
        reportButton.setOnClickListener(v -> {
            if (model.isCurrentAnswerReported()) {
                Toast.makeText(this, R.string.report_already_reported, Toast.LENGTH_SHORT).show();
                return;
            }
            kr.doggabi.masil.chat.QuestionResult r = model.getLastResult();
            if (r == null || r.answerId == null) return;
            String preview = r.text;
            String sourceLabel = (!r.sources.isEmpty())
                    ? kr.doggabi.masil.site.LocalizedContent.phrase(this, r.sources.get(0).publisher) + " · "
                            + kr.doggabi.masil.site.LocalizedContent.phrase(this, r.sources.get(0).title) : null;
            ReportSheetDialog.show(this, preview, sourceLabel, reason -> model.submitReport(r.answerId, reason));
        });
        sendButton.setOnClickListener(v -> onSend());
        questionInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEND) return false;
            onSend();
            return true;
        });
        questionInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                // 질문을 적기 시작하면 해설을 멈춘다(D04). 답변 뒤에도 자동 재개하지 않는다.
                if (count > 0 && questionInput.hasFocus()) model.onQuestionInputStarted();
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateComposer();
            }
        });
        retryButton.setOnClickListener(v -> locationPermission.run(() -> {
            retryButton.setVisibility(View.GONE);
            model.retry();
        }));
        cancelButton.setOnClickListener(v -> model.cancelQuestion());
        voiceButton.setOnClickListener(v -> {
            if (model.answerVoiceActive()) model.toggleAnswerVoice();
            else withPlaybackLocation(story.siteId, () -> model.toggleAnswerVoice());
        });
        getOnBackPressedDispatcher().addCallback(this, closeQuestionOnBack);

        showSpeed();
        if (model.myQuestion != null) {
            myQuestion.setText(model.myQuestion);
            myQuestion.setVisibility(View.VISIBLE);
        }
        showConnectionNote();
        if (getSupportFragmentManager().findFragmentById(R.id.homeMapHost) == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.homeMapHost, new HeritageMapFragment()).commitNow();
        }
        for (View overlay : new View[]{expandedPlayer, miniPlayer, questionSheet}) {
            overlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, oright, ob) -> syncMapOverlay());
        }
        renderHistory();
        updateComposer();
        setMode(model.mode);
        if (model.mode == Mode.QUESTION) voiceQuestion.open(model.myQuestion != null);
        model.attach(this);
        findViewById(R.id.collectionTab).setOnClickListener(v -> selectHomeTab(TAB_COLLECTION));
        findViewById(R.id.mapTab).setOnClickListener(v -> selectHomeTab(TAB_MAP));
        findViewById(R.id.accountTab).setOnClickListener(v -> selectHomeTab(TAB_ACCOUNT));
        getOnBackPressedDispatcher().addCallback(this, returnToMapOnBack);
        restoreMiniPlayer = savedInstanceState != null && savedInstanceState.getBoolean("home.restoreMini");
        showHomeTab(savedInstanceState == null ? TAB_MAP : savedInstanceState.getInt(TAB_STATE, TAB_MAP));
    }

    public void showSiteOnMap(String siteId) {
        if (!MapFocusRequest.isKnownSite(siteId)) return;
        selectHomeTab(TAB_MAP);
        Bundle request = new Bundle();
        request.putString(MapFocusRequest.SITE_ID_KEY, siteId);
        getSupportFragmentManager().setFragmentResult(MapFocusRequest.RESULT_KEY, request);
    }

    public void selectHomeTab(int index) {
        if (getSupportFragmentManager().isStateSaved()) return;
        if (index == homeTab) {
            // 해설 펼침·질문 화면에서 '지도'를 누르면 미니 플레이어로 내리고 지도를 보여 준다.
            if (index == TAB_MAP && model.mode == Mode.QUESTION) closeQuestion();
            else if (index == TAB_MAP && model.mode == Mode.EXPANDED) setMode(Mode.MINI);
            if (index == TAB_MAP && getSupportFragmentManager().findFragmentById(R.id.homeMapHost)
                    instanceof HeritageMapFragment map) map.showMainMap();
            return;
        }
        if (homeTab == TAB_MAP) {
            if (getSupportFragmentManager().findFragmentById(R.id.homeMapHost)
                    instanceof HeritageMapFragment map) map.clearTransientMapState();
            cancelLocationStart();
            // 해설은 다른 탭에서도 계속 재생한다(PRD AUDIO02·D04). 돌아오면 미니 플레이어로 다시 보여 준다.
            // 답변 음성은 아래 setForeground(false)에서 멈추고, 불러오는 중 예약된 재생만 취소한다.
            restoreMiniPlayer = model.mode != Mode.HIDDEN || hasUnsavedSession();
            model.cancelPendingPlay();
            hideKeyboard();
            setMode(Mode.HIDDEN);
        }
        showHomeTab(index);
        model.setForeground(index == TAB_MAP);
        if (index == TAB_MAP && restoreMiniPlayer) {
            restoreMiniPlayer = false;
            onPlaceDetailClosed();
        }
    }

    private void showHomeTab(int index) {
        homeTab = index;
        boolean mapSelected = index == TAB_MAP;
        var fragments = getSupportFragmentManager();
        var transaction = fragments.beginTransaction().setReorderingAllowed(true);
        var map = fragments.findFragmentById(R.id.homeMapHost);
        if (mapSelected) transaction.show(map);
        else transaction.hide(map);
        transaction.setMaxLifecycle(map, mapSelected ? androidx.lifecycle.Lifecycle.State.RESUMED
                : androidx.lifecycle.Lifecycle.State.STARTED);

        // 도감·설정 탭은 바로 바뀌지 않고 겹쳐 흐려지며 넘어간다(fade through). 지도는 움직이지 않는다.
        transaction.setCustomAnimations(R.animator.masil_tab_in, R.animator.masil_tab_out);
        for (int tab : new int[]{TAB_COLLECTION, TAB_ACCOUNT}) {
            String tag = "home.tab." + tab;
            var fragment = fragments.findFragmentByTag(tag);
            if (tab == index) {
                if (fragment == null) {
                    fragment = tab == TAB_COLLECTION ? new kr.doggabi.masil.collection.CollectionFragment()
                            : new kr.doggabi.masil.auth.MyPageFragment();
                    transaction.add(R.id.homeTabBody, fragment, tag);
                }
                transaction.show(fragment).setMaxLifecycle(fragment, androidx.lifecycle.Lifecycle.State.RESUMED);
            } else if (fragment != null) {
                transaction.hide(fragment).setMaxLifecycle(fragment, androidx.lifecycle.Lifecycle.State.STARTED);
            }
        }
        findViewById(R.id.homeMapHost).setVisibility(mapSelected ? View.VISIBLE : View.GONE);
        View tabBody = findViewById(R.id.homeTabBody);
        tabBody.removeCallbacks(hideHomeTabBody);
        if (mapSelected) {
            // 떠나는 탭이 흐려지는 동안은 그 위에 남겨 두고, 다 사라진 뒤에 치운다.
            tabBody.postDelayed(hideHomeTabBody, kr.doggabi.masil.ui.Motion.EXIT_MS);
        } else {
            tabBody.setVisibility(View.VISIBLE);
        }
        returnToMapOnBack.setEnabled(!mapSelected);
        transaction.commitNow();
        if (!mapSelected) updateFireTabGeometry(false);
        int[] tabIds = {R.id.collectionTab, R.id.mapTab, R.id.accountTab};
        for (int tab = 0; tab < tabIds.length; tab++) {
            ViewGroup item = findViewById(tabIds[tab]);
            boolean selected = tab == index;
            item.setSelected(selected);
            if (tab == TAB_MAP) {
                findViewById(R.id.fireGlow).setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
                continue;
            }
            item.getChildAt(0).setAlpha(selected ? 1f : .65f);
            TextView label = (TextView) item.getChildAt(1);
            label.setTextColor(getColor(selected ? R.color.accent_dokkaebi : R.color.text_muted));
            label.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    private void bindViews() {
        expandedPlayer = findViewById(R.id.player_expanded);
        miniPlayer = findViewById(R.id.player_mini);
        questionSheet = findViewById(R.id.question_sheet);

        expandedMeta = findViewById(R.id.expanded_meta);
        transcript = findViewById(R.id.expanded_transcript);
        audioSettingsButton = findViewById(R.id.speed_button);
        expandedProgress = findViewById(R.id.expanded_progress);
        expandedPosition = findViewById(R.id.expanded_position);
        expandedDuration = findViewById(R.id.expanded_duration);
        narrationStatus = findViewById(R.id.narration_status);
        playButton = findViewById(R.id.play_button);

        miniProgress = findViewById(R.id.mini_progress);
        miniMeta = findViewById(R.id.mini_meta);
        miniPlayButton = findViewById(R.id.mini_play_button);

        questionNowPlaying = findViewById(R.id.question_now_playing);
        chatScroll = findViewById(R.id.chat_scroll);
        myQuestion = findViewById(R.id.my_question);
        answerRow = findViewById(R.id.answer_row);
        sendingIndicator = findViewById(R.id.sending_indicator);
        answerText = findViewById(R.id.answer_text);
        sourceRow = findViewById(R.id.source_row);
        sourceList = findViewById(R.id.source_list);
        retryButton = findViewById(R.id.retry_button);
        cancelButton = findViewById(R.id.cancel_button);
        reportButton = findViewById(R.id.report_button);
        answerBubble = findViewById(R.id.answer_bubble);
        holdLabelRow = findViewById(R.id.hold_label_row);
        voiceRow = findViewById(R.id.voice_row);
        voiceButton = findViewById(R.id.voice_button);
        voiceNote = findViewById(R.id.voice_note);
        questionInput = findViewById(R.id.question_input);
        sendButton = findViewById(R.id.send_button);
        questionError = findViewById(R.id.question_error);
    }

    private void bindStory() {
        String ask = getString(R.string.ask_persona, personaName());
        ((ImageView) findViewById(R.id.expanded_photo)).setImageResource(story.photoRes);
        ((TextView) findViewById(R.id.expanded_site)).setText(siteName());
        ((MaterialButton) findViewById(R.id.expanded_ask_button)).setText(ask);
        ((TextView) findViewById(R.id.question_title)).setText(getString(R.string.persona_chat_title, withParticle(personaName(), "과", "와")));
        ((TextView) findViewById(R.id.persona_name)).setText(personaName());
        ((ImageView) findViewById(R.id.persona_avatar)).setImageResource(story.personaAvatarRes);
        questionInput.setHint(getString(R.string.question_hint, personaName()));
        boolean simwoojang = "SIMWOOJANG".equals(story.siteId);
        boolean uireung = "UIREUNG".equals(story.siteId);
        ((TextView) findViewById(R.id.question_empty_hint)).setText(simwoojang ? R.string.voice_greeting_simwoojang
                : uireung ? R.string.voice_greeting_uireung : R.string.voice_greeting);
        // 심우장은 한용운, 의릉은 경종 캐릭터 그림을 쓴다(실제 초상·복원 이미지로 오해되지 않게 사진 대신 캐릭터 그림).
        boolean ownAvatar = simwoojang || uireung;
        ((ImageView) findViewById(R.id.voice_portrait)).setImageResource(ownAvatar ? story.personaAvatarRes : R.drawable.yeon_voice_portrait);
        ((ImageView) findViewById(R.id.voice_intro_avatar)).setImageResource(ownAvatar ? story.personaAvatarRes : R.drawable.avatar_sindeok);
        ((TextView) findViewById(R.id.voice_persona_label)).setText(personaName());
        ((TextView) findViewById(R.id.voice_greeting_text)).setText(simwoojang ? R.string.voice_greeting_bubble_simwoojang
                : uireung ? R.string.voice_greeting_bubble_uireung : R.string.voice_greeting_bubble);
        ((ImageView) findViewById(R.id.expanded_persona_avatar)).setImageResource(story.personaAvatarRes);
        findViewById(R.id.question_empty_hint).setVisibility(model.myQuestion == null ? View.VISIBLE : View.GONE);
        bindNowPlaying();
        findViewById(R.id.transcript_size_button).setOnClickListener(v -> {
            model.largeTranscript = !model.largeTranscript;
            AudioSettings.setLargeTranscript(this, model.largeTranscript);
            showTranscriptSize();
        });
        showTranscriptSize();
        findViewById(R.id.narration_photo_credit).setOnClickListener(v -> {
            TextView credit = new TextView(this);
            int padding = Math.round(20 * getResources().getDisplayMetrics().density);
            credit.setPadding(padding, padding, padding, padding);
            credit.setText(android.text.Html.fromHtml(kr.doggabi.masil.map.SiteArtwork.credit(this, story.siteId), android.text.Html.FROM_HTML_MODE_LEGACY));
            credit.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle(R.string.site_photo_credit_dialog)
                    .setView(credit).setPositiveButton(R.string.map_close, null).show();
        });
    }

    /** 지금 해설(기본 해설 또는 주제별 해설)의 제목·해설자·대본을 그린다. */
    private void bindNowPlaying() {
        String title = model.nowPlayingTitle();
        TextView expandedTitle = findViewById(R.id.expanded_title);
        expandedTitle.setText(title);
        fitTitle(expandedTitle);
        TextView miniTitle = findViewById(R.id.mini_title);
        miniTitle.setText(title);
        miniTitle.setSelected(true); // 한 줄에 다 들어가지 않는 제목(영어)은 옆으로 흘러가며 끝까지 보인다
        // 기본 해설과 주제별 해설 모두 이야기꾼(정릉은 신덕왕후)이 1인칭으로 들려준다.
        ((TextView) findViewById(R.id.expanded_narrator)).setText(getString(R.string.narration_narrator, withParticle(personaName(), "이", "가")));
        try {
            String script = kr.doggabi.masil.core.AppAssets.text(this,
                    kr.doggabi.masil.site.LocalizedContent.asset(this, model.transcriptAsset())).replace("\r\n", "\n").trim();
            transcript.setText(script, TextView.BufferType.SPANNABLE);
            transcriptScript = script;
        } catch (java.io.IOException e) {
            transcript.setText(R.string.narration_transcript_unavailable);
            transcriptScript = null;
        }
        transcriptSync = null;
        syncAsset = null;
        readingSentence = -1;
        ((NestedScrollView) findViewById(R.id.transcript_scroll)).scrollTo(0, 0);
        showProgress();
    }

    @Override
    public void onNarrationChanged() {
        bindNowPlaying();
    }

    private String narratorName() {
        return personaName();
    }

    /** 화면 언어에 맞는 인물·장소 이름. 서버와 도감 저장에는 story의 한국어 이름을 그대로 쓴다. */
    private String personaName() {
        return kr.doggabi.masil.site.SiteNames.persona(this, story.siteId, story.persona);
    }

    private String siteName() {
        return kr.doggabi.masil.site.SiteNames.site(this, story.siteId, story.siteName);
    }

    /**
     * 대본 칸을 재생부 바로 위까지 늘린다(최소 140dp). 바깥 화면이 스크롤되는 구조라 layout_weight로는 대본 길이만큼
     * 늘어나 아래가 잘려 보였다. 화면 높이가 바뀔 때(하단 바·키보드·회전)마다 다시 맞춘다.
     */
    private void fitTranscript() {
        View content = findViewById(R.id.expanded_content);
        View box = findViewById(R.id.transcript_scroll);
        if (content == null || box == null || content.getHeight() == 0 || box.getVisibility() != View.VISIBLE) return;
        ViewGroup column = (ViewGroup) box.getParent();
        int others = column.getPaddingTop() + column.getPaddingBottom();
        for (int i = 0; i < column.getChildCount(); i++) {
            View child = column.getChildAt(i);
            if (child == box || child.getVisibility() == View.GONE) continue;
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
            others += child.getHeight() + lp.topMargin + lp.bottomMargin;
        }
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) box.getLayoutParams();
        int height = Math.max(fireDp(140), content.getHeight() - others - params.topMargin - params.bottomMargin);
        if (params.height != height) {
            params.height = height;
            box.setLayoutParams(params);
        }
    }

    /** 긴 번역 제목은 2줄 안에 다 들어갈 때까지 글자를 줄인다(24sp → 최소 17sp). */
    private void fitTitle(TextView title) {
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24);
        title.post(new Runnable() {
            @Override public void run() {
                android.text.Layout layout = title.getLayout();
                if (layout == null) return;
                float size = title.getTextSize() / getResources().getDisplayMetrics().scaledDensity;
                boolean cut = layout.getLineCount() > 2 || (layout.getLineCount() == 2 && layout.getEllipsisCount(1) > 0);
                if (cut && size > 17) {
                    title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, size - 1);
                    title.post(this);
                }
            }
        });
    }

    private void showTranscriptSize() {
        transcript.setTextSize(model.largeTranscript ? 21 : 17);
        MaterialButton size = findViewById(R.id.transcript_size_button);
        size.setSelected(model.largeTranscript); // 크게 보는 중이면 아이콘을 도깨비불 색으로
        size.setContentDescription(getString(model.largeTranscript ? R.string.narration_smaller_text : R.string.narration_larger_text));
    }

    /** 지도 화면이 장소 카드·상세를 띄웠을 때 도깨비불 탭을 바 높이로 낮추라고 알린다. */
    public void updateFireTabGeometry(boolean docked) {
        mapWantsDockedFire = docked;
        applyFireTabGeometry();
    }

    private boolean mapWantsDockedFire;

    /** 해설 펼침·질문 화면도 하단 바 위에 놓이므로, 도깨비불이 그 화면의 아래 버튼을 가리지 않게 같이 낮춘다. */
    private void applyFireTabGeometry() {
        boolean full = model != null && (model.mode == Mode.EXPANDED || model.mode == Mode.QUESTION);
        boolean docked = homeTab == TAB_MAP && (mapWantsDockedFire || full);
        View fire = findViewById(R.id.mapTab);
        ViewGroup.LayoutParams params = fire.getLayoutParams();
        int height = fireDp(docked ? 66 : 111);
        if (params.height != height) {
            params.height = height;
            fire.setLayoutParams(params);
        }
        setFireGeometry(R.id.fireGlow, 108, docked ? -21 : 0);
        // 해설 펼침·질문 화면에서는 바 위로 솟은 빛이 네모나게 잘려 보이므로 숨긴다(불 아이콘은 그대로).
        if (homeTab == TAB_MAP) findViewById(R.id.fireGlow).setVisibility(full ? View.INVISIBLE : View.VISIBLE);
        setFireGeometry(R.id.fireRing, docked ? 44 : 60, docked ? 0 : 24);
        setFireGeometry(R.id.fireIcon, docked ? 24 : 30, docked ? 10 : 39);
        TextView label = findViewById(R.id.fireLabel);
        ViewGroup.MarginLayoutParams labelParams = (ViewGroup.MarginLayoutParams) label.getLayoutParams();
        int top = fireDp(docked ? 48 : 94);
        if (labelParams.topMargin != top) {
            labelParams.topMargin = top;
            label.setLayoutParams(labelParams);
        }
        label.setTextColor(getColor(docked ? R.color.text_primary : R.color.text_muted));
    }

    private void setFireGeometry(int id, int sizeDp, int topDp) {
        View view = findViewById(id);
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        int size = fireDp(sizeDp), top = fireDp(topDp);
        if (params.width == size && params.height == size && params.topMargin == top) return;
        params.width = size;
        params.height = size;
        params.topMargin = top;
        view.setLayoutParams(params);
    }

    private int fireDp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void updateOverlayChrome() {
        if (model == null) return;
        boolean full = model.mode == Mode.EXPANDED || model.mode == Mode.QUESTION;
        // 해설 펼침·질문 화면에서도 하단 바를 남겨 두고 그 위에 화면을 놓는다(2026-11-24 민섭 결정). 키보드가 뜨면 바를 숨긴다.
        ((Guideline) findViewById(R.id.narration_overlay_bottom)).setGuidelineEnd(
                imeVisible ? 0 : Math.round(66 * getResources().getDisplayMetrics().density));
        int tabVisibility = imeVisible ? View.INVISIBLE : View.VISIBLE;
        applyFireTabGeometry();
        findViewById(R.id.homeBottomNav).setVisibility(tabVisibility);
        findViewById(R.id.mapTab).setVisibility(tabVisibility);
        findViewById(R.id.homeMapHost).setImportantForAccessibility(full
                ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    }

    private void showConnectionNote() {
        TextView note = findViewById(R.id.connection_note);
        @StringRes int text = !model.usingServer ? R.string.connection_unavailable
                : model.presenceGate.isInternalTest() ? (model.usingFirebaseAuth ? R.string.connection_firebase_test : R.string.connection_internal_test) : 0;
        note.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
        if (text != 0) note.setText(text);
    }

    @Override
    protected void onResume() {
        super.onResume();
        model.audioSettings.reload();
        model.largeTranscript = AudioSettings.largeTranscript(this);
        showTranscriptSize();
        boolean showCaptions = AudioSettings.captionsEnabled(this) || !model.audioSettings.get().narrationEnabled;
        findViewById(R.id.transcript_scroll).setVisibility(showCaptions ? View.VISIBLE : View.GONE);
        findViewById(R.id.transcript_size_button).setVisibility(showCaptions ? View.VISIBLE : View.GONE);
        model.setForeground(homeTab == TAB_MAP);
    }

    @Override
    protected void onPause() {
        super.onPause();
        playbackLocationTicket++;
        hideLocatingNotice();
        if (voiceQuestion != null) voiceQuestion.cancel();
        model.setForeground(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 화면 회전 같은 구성 변경은 같은 해설을 이어 가야 하므로 멈추지 않는다(ViewModel·플레이어는 그대로 유지).
        if (isChangingConfigurations()) return;
        // 해설(배경음 포함)은 탭 전환·백그라운드에서도 계속 재생한다(2026-11-15 팀 결정, PRD AUDIO02·D04).
        // 재생 중에는 NarrationPlaybackService가 알림(일시정지 버튼)과 함께 전면 서비스로 유지한다.
        // 다만 불러오는 중 예약된 재생은 취소해, 화면이 없을 때 새로 시작되지는 않게 한다.
        // 답변 음성·녹음은 onPause에서 멈춘다(D04).
        model.cancelPendingPlay();
    }

    @Override
    protected void onDestroy() {
        findViewById(R.id.homeTabBody).removeCallbacks(hideHomeTabBody);
        CollectionSaver.cancelPendingLeave(this);
        super.onDestroy();
        // 재생·질문 정리는 화면이 완전히 끝날 때 NarrationViewModel.onCleared에서 한다.
        if (sourceDetails != null) sourceDetails.dismiss();
        if (voiceQuestion != null) voiceQuestion.destroy();
        model.detach(this);
    }

    /** Direct legacy narration entry still opens the same map host. */
    protected boolean opensNarrationOnEntry() { return true; }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putString("narration.mode", model.mode.name());
        outState.putInt(TAB_STATE, homeTab);
        outState.putBoolean("home.restoreMini", restoreMiniPlayer);
        super.onSaveInstanceState(outState);
    }

    /** A place/card selection opens existing controls without a new activity or auto-play. */
    public void showNarration(String siteId) {
        if (!story.siteId.equals(siteId)) return;
        hideKeyboard();
        questionInput.clearFocus();
        setMode(Mode.EXPANDED);
    }

    /** Only the explicit start action on the place detail screen requests playback. */
    public void startNarration(StoryContent content) {
        if (content == null) return;
        startAtPlace(content.siteId, () -> {
            // 다른 장소의 해설을 시작하면 그 장소 이야기로 바꾼 뒤(이전 해설·배경음·대화 정리) 재생한다.
            model.selectStory(content);
            // 주제별 해설을 듣던 중이면 기본 해설로 바꿔 재생한다.
            PresenceGate.Verdict verdict = model.playBasic();
            if (verdict != PresenceGate.Verdict.ON_SITE) {
                Toast.makeText(this, R.string.narration_presence_unverified, Toast.LENGTH_LONG).show();
                return;
            }
            story = content;
            model.story = content;
            bindStory();
            showNarration(content.siteId);
            model.returnSiteId = content.siteId;
            askNotificationPermissionOnce();
        });
    }

    /**
     * 장소 상세의 "골라 듣기" 카드. 같은 주제면 이어 듣고, 다른 주제면 바꿔서 재생한다.
     * 기본 해설과 같이 위치 권한·현장 확인을 거친다. 음성이 준비되지 않은 주제는 false를 돌려주고 재생하지 않는다.
     */
    public boolean startTopic(String narrationId) {
        NarrationTopic topic = model.catalog.find(narrationId);
        if (topic == null || !topic.hasAudio()) return false;
        startAtPlace(topic.siteId, () -> {
            PresenceGate.Verdict verdict = model.playTopic(narrationId);
            if (verdict != PresenceGate.Verdict.ON_SITE) {
                Toast.makeText(this, R.string.narration_presence_unverified, Toast.LENGTH_LONG).show();
                return;
            }
            showNarration(story.siteId);
            model.returnSiteId = story.siteId;
            askNotificationPermissionOnce();
        });
        return true;
    }

    /**
     * 펼친 플레이어를 내릴 때(뒤로가기·내리기 버튼). 장소 상세에서 연 해설이면 그 상세로 돌아가고
     * (재생은 계속, 상세의 카드에 재생 상태가 보임), 지도·미니 플레이어에서 펼친 경우에는 미니 플레이어로 내린다.
     */
    private void leaveExpandedPlayer() {
        String siteId = model.returnSiteId;
        model.returnSiteId = null;
        androidx.fragment.app.Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.homeMapHost);
        if (siteId != null && fragment instanceof HeritageMapFragment
                && ((HeritageMapFragment) fragment).returnToDetail(siteId)) return;
        setMode(Mode.MINI);
    }

    /** Opening a different full screen pauses audio and never resumes it automatically. */
    public void cancelLocationStart() {
        playbackLocationTicket++;
        hideLocatingNotice();
        if (locationPermission != null) locationPermission.cancel();
        if (placeStartPending) CollectionSaver.cancelPendingLeave(this);
    }

    public boolean hasUnsentQuestion() {
        return !questionInput.getText().toString().trim().isEmpty();
    }

    private void startAtPlace(String siteId, Runnable start) {
        cancelLocationStart();
        withPlaybackLocation(siteId, () -> {
            if (!NarrationSessionPolicy.mustConfirmBeforeOtherPlace(story.siteId.equals(siteId),
                    model.hasSessionData(), hasUnsavedSession())) {
                start.run();
                return;
            }
            model.stopForMap();
            placeStartPending = true;
            CollectionSaver.confirmLeave(this, story.storyId, story.siteId, story.siteName,
                    story.persona, story.title, () -> {
                        placeStartPending = false;
                        Runnable switchSession = () -> {
                            finishNarrationSession();
                            start.run();
                        };
                        if (model.presenceGate.check(siteId) == PresenceGate.Verdict.ON_SITE) switchSession.run();
                        else withPlaybackLocation(siteId, switchSession);
                    }, () -> {
                        placeStartPending = false;
                        returnToCurrentNarration();
                    }, () -> placeStartPending = false);
        });
    }

    private void finishNarrationSession() {
        cancelLocationStart();
        setMode(Mode.HIDDEN);
        questionInput.setText("");
        model.discardSessionForPlaceChange();
        clearConversationViews();
    }

    public void returnToCurrentNarration() { showNarration(story.siteId); }

    public void onPlaceDetailOpened() {
        cancelLocationStart();
        hideKeyboard();
        questionInput.clearFocus();
        setMode(Mode.HIDDEN);
    }

    /**
     * 상세를 닫고 지도로 돌아오면, 듣던 해설이나 저장하지 않은 청취 기록·대화가 있으면 미니 플레이어를 다시 보여준다.
     * 미니 플레이어가 있어야 뒤로가기로 해설을 끝낼 때 도감 저장·버리기·취소를 다시 물을 수 있다.
     */
    public void onPlaceDetailClosed() {
        if (model.mode == Mode.HIDDEN && NarrationSessionPolicy.shouldRestoreMiniPlayer(player.getState(), hasUnsavedSession())) {
            setMode(Mode.MINI);
        }
    }

    /** 해설을 끝낼 때 물어봐야 할 것이 남았는지: 저장하지 않은 청취 기록, 질문 대화, 입력 중인 질문. */
    private boolean hasUnsavedSession() {
        return model.myQuestion != null || hasUnsentQuestion()
                || CollectionSaver.hasUnsavedListening(this, story.storyId);
    }

    /** Browsing another candidate never changes the playing story or AI context. */
    public void onMapCandidateSelected() {
        cancelLocationStart();
        if (model.mode == Mode.HIDDEN) return;
        hideKeyboard();
        questionInput.clearFocus();
        setMode(Mode.MINI);
    }

    private void syncMapOverlay() {
        androidx.fragment.app.Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.homeMapHost);
        if (!(fragment instanceof HeritageMapFragment)) return;
        View overlay = model.mode == Mode.EXPANDED ? expandedPlayer
                : model.mode == Mode.MINI ? miniPlayer : model.mode == Mode.QUESTION ? questionSheet : null;
        View root = findViewById(R.id.narration_root);
        int height = overlay == null || overlay.getVisibility() != View.VISIBLE ? 0 : Math.max(0, root.getHeight() - root.getPaddingBottom() - overlay.getTop());
        ((HeritageMapFragment) fragment).setNarrationOverlayInset(height, model.mode == Mode.MINI || model.mode == Mode.HIDDEN);
    }

    // --- 화면 모양 ---

    private void setMode(Mode newMode) {
        if (model.mode != newMode) cancelLocationStart();
        if (voiceQuestion != null && newMode != Mode.QUESTION) voiceQuestion.close();
        model.mode = newMode;
        // 미니 플레이어로 내려간 뒤에는 지도 흐름이므로, 다시 펼쳐도 뒤로가기는 미니 플레이어로 간다.
        if (newMode == Mode.MINI) model.returnSiteId = null;
        updateOverlayChrome();
        // 덮어쓰듯 바뀌지 않게 떠나는 창은 내려가며 사라지고, 새 창은 올라오며 나타난다(ui/Motion).
        kr.doggabi.masil.ui.Motion.setVisible(expandedPlayer, newMode == Mode.EXPANDED, kr.doggabi.masil.ui.Motion.Kind.SHEET);
        kr.doggabi.masil.ui.Motion.setVisible(miniPlayer, newMode == Mode.MINI, kr.doggabi.masil.ui.Motion.Kind.RISE);
        kr.doggabi.masil.ui.Motion.setVisible(questionSheet, newMode == Mode.QUESTION, kr.doggabi.masil.ui.Motion.Kind.SHEET);
        closeQuestionOnBack.setEnabled(newMode != Mode.HIDDEN);
        findViewById(R.id.narration_root).post(this::syncMapOverlay);
    }

    /** 인물 질문은 사용자가 명시적으로 열고, 해설 재생 상태는 그대로 둔다 (Figma 08). */
    private void openQuestion() {
        model.prepareQuestionIdentity();
        model.cancelPendingPlay(); // 불러오는 중이던 해설이 질문 화면에서 갑자기 시작되지 않게 한다.
        setMode(Mode.QUESTION);
        hideKeyboard();
        voiceQuestion.open(model.myQuestion != null);
    }

    private void closeQuestion() {
        hideKeyboard();
        questionInput.clearFocus();
        // Figma 09: 질문을 닫으면 같은 해설의 미니 플레이어로 돌아간다.
        setMode(Mode.MINI);
    }

    private void hideKeyboard() {
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(questionInput.getWindowToken(), 0);
    }

    // --- 해설 재생 ---

    private void onPlayButton() {
        switch (player.getState()) {
            case PLAYING:
                model.pausePlayback();
                break;
            case ERROR:
                player.retry();
                break;
            case READY:
            case PAUSED:
            case COMPLETED:
                // 이미 현장 확인을 통과해 시작한 해설을 멈췄다 다시 들을 때는 위치를 다시 확인하지 않는다.
                if (model.canResumeWithoutPresence()) { model.resumeNarration(); break; }
                // D10: 처음 시작(다시 처음부터 포함)은 사용자 동작과 현장 확인 후에만 재생한다.
                withPlaybackLocation(story.siteId, () -> {
                    PresenceGate.Verdict verdict = model.playNarration();
                    showNarrationBlocked(verdict);
                    if (verdict == PresenceGate.Verdict.ON_SITE) askNotificationPermissionOnce();
                });
                break;
            default:
                break;
        }
    }

    private void withPlaybackLocation(String siteId, Runnable action) {
        locationPermission.run(() -> {
            final int ticket = ++playbackLocationTicket;
            // 위치 확인은 최대 12초 걸릴 수 있어, 짧은 토스트 대신 결과가 나올 때까지 안내를 유지한다.
            showLocatingNotice();
            java.util.concurrent.CompletableFuture.runAsync(
                    () -> model.presenceGate.currentPresence(siteId, () -> ticket != playbackLocationTicket))
                    .whenComplete((unused, error) -> runOnUiThread(() -> {
                        if (ticket != playbackLocationTicket) return;
                        hideLocatingNotice();
                        if (isFinishing() || isDestroyed()) return;
                        PresenceGate.Verdict verdict = error == null ? model.presenceGate.check(siteId)
                                : PresenceGate.Verdict.UNVERIFIED;
                        if (verdict != PresenceGate.Verdict.ON_SITE) {
                            boolean offSite = verdict == PresenceGate.Verdict.OFF_SITE;
                            showPlaybackNotice(offSite ? R.string.narration_not_on_site
                                            : R.string.narration_presence_unverified,
                                    com.google.android.material.snackbar.Snackbar.LENGTH_LONG,
                                    offSite ? () -> openVisitDetails(siteId) : null);
                            return;
                        }
                        action.run();
                    }));
        });
    }

    private void showLocatingNotice() {
        showPlaybackNotice(R.string.narration_locating,
                com.google.android.material.snackbar.Snackbar.LENGTH_INDEFINITE, null);
    }

    private void openVisitDetails(String siteId) {
        if (getSupportFragmentManager().isStateSaved()) return;
        if (homeTab != TAB_MAP) selectHomeTab(TAB_MAP);
        if (getSupportFragmentManager().findFragmentById(R.id.homeMapHost) instanceof HeritageMapFragment map) {
            map.showVisitDetails(siteId);
        }
    }

    private void showPlaybackNotice(@StringRes int message, int duration, Runnable action) {
        hideLocatingNotice();
        View root = findViewById(android.R.id.content);
        if (root == null) return;
        locatingNotice = com.google.android.material.snackbar.Snackbar.make(root, message, duration)
                .setBackgroundTint(getColor(R.color.bg_surface))
                .setTextColor(getColor(R.color.text_primary));
        View nav = findViewById(R.id.homeBottomNav);
        if (nav != null && nav.getVisibility() == View.VISIBLE) locatingNotice.setAnchorView(nav);
        if (action != null) {
            locatingNotice.setAction(R.string.narration_visit_details, view -> action.run())
                    .setActionTextColor(getColor(R.color.accent_dokkaebi));
        }
        locatingNotice.show();
    }


    private void hideLocatingNotice() {
        if (locatingNotice != null) locatingNotice.dismiss();
        locatingNotice = null;
    }

    /** 화면 밖 재생 알림을 보여주기 위해 Android 13 이상에서 처음 한 번 묻는다. */
    private void askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || model.notificationPermissionAsked) return;
        model.notificationPermissionAsked = true;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    private void showNarrationBlocked(PresenceGate.Verdict verdict) {
        if (verdict == null) {
            narrationStatus.setText(R.string.topic_audio_pending);
            narrationStatus.setVisibility(View.VISIBLE);
            return;
        }
        if (verdict == PresenceGate.Verdict.ON_SITE) {
            narrationStatus.setVisibility(View.GONE);
            return;
        }
        narrationStatus.setText(verdict == PresenceGate.Verdict.OFF_SITE
                ? R.string.narration_not_on_site : R.string.narration_presence_unverified);
        narrationStatus.setVisibility(View.VISIBLE);
    }

    private void showSpeed() {
        String speed = speedFormat.format(SPEEDS[model.speedIndex]);
        audioSettingsButton.setText(getString(R.string.narration_speed, speed));
        audioSettingsButton.setContentDescription(getString(R.string.narration_speed_description, speed));
    }

    private void showSpeedMenu(View anchor) {
        SpeedMenu.show(anchor, SPEEDS, model.speedIndex,
                speed -> getString(R.string.narration_speed, speedFormat.format(speed)), index -> {
                    model.speedIndex = index;
                    player.setSpeed(SPEEDS[index]);
                    showSpeed();
                });
    }

    @Override
    public void onStateChanged(NarrationPlayer.State state) {
        // 기본 해설을 80% 이상 들었으면 「도감에 담기」 제안 (지훈 · collection/CollectionSaver). 주제별 해설이 끝난 것은 제안하지 않는다.
        if (state == NarrationPlayer.State.COMPLETED && story != null && model.currentTopic() == null) {
            kr.doggabi.masil.collection.CollectionSaver.onNarrationCompleted(this, story.storyId, story.siteId,
                    story.siteName, story.persona, story.title);
        }
        boolean enabled = state != NarrationPlayer.State.LOADING
                && state != NarrationPlayer.State.IDLE;
        boolean playing = state == NarrationPlayer.State.PLAYING;
        @DrawableRes int icon = playing ? R.drawable.ic_pause_large : R.drawable.ic_play_small;
        @StringRes int description = playing ? R.string.narration_pause
                : state == NarrationPlayer.State.ERROR ? R.string.narration_retry
                : R.string.narration_play;
        for (MaterialButton button : new MaterialButton[]{playButton, miniPlayButton}) {
            button.setEnabled(enabled);
            button.setIconResource(icon);
            button.setContentDescription(getString(description));
        }
        if (state == NarrationPlayer.State.ERROR) {
            narrationStatus.setText(R.string.narration_error);
            narrationStatus.setVisibility(View.VISIBLE);
        } else if (playing) {
            narrationStatus.setVisibility(View.GONE);
        }
        if (state == NarrationPlayer.State.ERROR) {
            positionMs = 0;
            durationMs = 0;
        }
        showProgress();
    }

    @Override
    public void onProgress(long positionMs, long durationMs) {
        this.positionMs = positionMs;
        this.durationMs = durationMs;
        showProgress();
    }

    // --- 읽는 문장 표시(가사 화면처럼) ---

    private TranscriptSync transcriptSync;
    private String transcriptScript, syncAsset;
    private int readingSentence = -1;

    /**
     * 지금 재생 중인 음원의 문장 시각을 고른다. 음원 옆의 .sentences.json(음성 인식으로 만든 시각)을 먼저 쓰고,
     * 없거나 대본과 맞지 않으면 말소리 구간으로 추정한다. 재생 음원이 바뀌면 다시 고른다.
     */
    private void ensureTranscriptSync() {
        String asset = player == null ? null : player.loadedAsset();
        if (transcriptScript == null || asset == null) {
            transcriptSync = null;
            return;
        }
        if (asset.equals(syncAsset)) return;
        syncAsset = asset;
        int dot = asset.lastIndexOf('.');
        String path = (dot < 0 ? asset : asset.substring(0, dot)) + ".sentences.json";
        long[] starts = kr.doggabi.masil.core.AppAssets.parsed(path, () -> {
            org.json.JSONObject timing = new org.json.JSONObject(kr.doggabi.masil.core.AppAssets.text(this, path));
            if (!timing.optString("audioSha256").equals(audioSha256(asset))) return new long[0];
            org.json.JSONArray array = timing.getJSONArray("startsMs");
            long[] out = new long[array.length()];
            for (int i = 0; i < out.length; i++) out[i] = array.getLong(i);
            return out;
        }, null);
        transcriptSync = TranscriptSync.fromStarts(transcriptScript, starts);
        if (transcriptSync == null) transcriptSync = TranscriptSync.build(transcriptScript, model.currentSpeech());
        readingSentence = -1;
    }

    private String audioSha256(String asset) throws java.io.IOException, java.security.NoSuchAlgorithmException {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        try (java.io.InputStream input = getAssets().open(asset)) {
            byte[] buffer = new byte[8192];
            int size;
            while ((size = input.read(buffer)) != -1) digest.update(buffer, 0, size);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) {
            hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
            hex.append(Character.forDigit(value & 0x0f, 16));
        }
        return hex.toString();
    }

    private long userScrolledAt;
    private android.animation.ValueAnimator readingFade;

    /** 대본 칸을 손으로 움직이면 잠시 자동 스크롤을 멈춘다. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void watchTranscriptScroll() {
        findViewById(R.id.transcript_scroll).setOnTouchListener((v, event) -> {
            userScrolledAt = android.os.SystemClock.uptimeMillis();
            return false;
        });
    }

    /** 재생 위치에 맞춰 읽는 문장은 밝게, 나머지는 흐리게 하고 그 문장이 보이게 스크롤한다. */
    private void showReadingSentence() {
        ensureTranscriptSync();
        if (transcriptSync == null || player == null || !(transcript.getText() instanceof android.text.Spannable)) return;
        NarrationPlayer.State state = player.getState();
        boolean started = state == NarrationPlayer.State.PLAYING
                || (state == NarrationPlayer.State.PAUSED && positionMs > 0);
        int index = started ? transcriptSync.indexAt(positionMs) : -1;
        if (index == readingSentence) return;
        int previous = readingSentence;
        readingSentence = index;
        android.text.Spannable text = (android.text.Spannable) transcript.getText();
        for (ReadingSpan span : text.getSpans(0, text.length(), ReadingSpan.class)) text.removeSpan(span);
        if (readingFade != null) readingFade.cancel();
        if (index < 0) return;
        int bright = getColor(R.color.narration_text_primary), dim = getColor(R.color.narration_text_muted);
        for (int i = 0; i < transcriptSync.ranges.length; i++) {
            if (i == index || i == previous) continue;
            mark(text, i, dim);
        }
        // 앞 문장은 흐려지고 지금 문장은 밝아지며 바뀐다. 선택 가능한 TextView는 글자를 덩어리로 캐시하므로
        // 색 값만 바꾸면 화면에 반영되지 않는다. 그래서 프레임마다 그 문장의 표시를 다시 붙인다.
        android.animation.ArgbEvaluator argb = new android.animation.ArgbEvaluator();
        mark(text, index, dim);
        if (previous >= 0 && previous < transcriptSync.ranges.length) mark(text, previous, bright);
        readingFade = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(250);
        readingFade.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            mark(text, index, (int) argb.evaluate(f, dim, bright));
            if (previous >= 0 && previous < transcriptSync.ranges.length)
                mark(text, previous, (int) argb.evaluate(f, bright, dim));
        });
        readingFade.start();
        if (android.os.SystemClock.uptimeMillis() - userScrolledAt < 3000) return;
        android.text.Layout layout = transcript.getLayout();
        NestedScrollView box = findViewById(R.id.transcript_scroll);
        if (layout == null || box.getHeight() == 0) return;
        int line = layout.getLineForOffset(transcriptSync.ranges[index][0]);
        int y = layout.getLineTop(line) + transcript.getPaddingTop() - box.getHeight() / 4;
        box.smoothScrollTo(0, Math.max(0, y));
    }

    /** 문장 하나의 글자 색을 바꾼다(그 문장의 표시를 떼고 새로 붙여 화면이 다시 그려지게 한다). */
    private void mark(android.text.Spannable text, int sentence, int color) {
        int start = transcriptSync.ranges[sentence][0], end = transcriptSync.ranges[sentence][1];
        for (ReadingSpan span : text.getSpans(start, end, ReadingSpan.class)) {
            if (text.getSpanStart(span) == start && text.getSpanEnd(span) == end) text.removeSpan(span);
        }
        text.setSpan(new ReadingSpan(color), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** 읽는 문장 표시용 글자 색. 다른 글자 색과 섞이지 않게 따로 둔다. */
    private static final class ReadingSpan extends android.text.style.ForegroundColorSpan {
        ReadingSpan(int color) {
            super(color);
        }
    }

    private void showProgress() {
        showReadingSentence();
        int max = (int) Math.max(1, durationMs);
        if (!draggingProgress) {
            expandedProgress.setMax(max);
            expandedProgress.setProgress((int) positionMs);
        }
        miniProgress.setMax(max);
        miniProgress.setProgress((int) positionMs);

        String position = formatTime(positionMs);
        String duration = formatTime(durationMs);
        String time = getString(R.string.time_progress, position, duration);
        NarrationPlayer.State state = player == null ? NarrationPlayer.State.IDLE : player.getState();
        String stateLabel = getString(stateLabel(state));
        // 확장형은 "해설 재생중"처럼 앞에 '해설'을 붙인다. "해설 종료"는 이미 붙어 있다.
        String expandedState = state == NarrationPlayer.State.COMPLETED
                ? stateLabel : getString(R.string.narration_state, stateLabel);
        if (!draggingProgress) expandedPosition.setText(position);
        expandedDuration.setText(duration);
        expandedMeta.setText(getString(R.string.expanded_meta, narratorName(), expandedState));
        miniMeta.setText(getString(R.string.mini_meta, narratorName(), stateLabel, time));
        questionNowPlaying.setText(getString(R.string.question_site_context, siteName(), personaName()));
    }

    @StringRes
    private static int stateLabel(NarrationPlayer.State state) {
        switch (state) {
            case READY:
                return R.string.state_ready;
            case PLAYING:
                return R.string.state_playing;
            case PAUSED:
                return R.string.state_paused;
            case COMPLETED:
                return R.string.state_completed;
            case ERROR:
                return R.string.state_error;
            default:
                return R.string.state_loading;
        }
    }

    // --- 인물 질문 ---

    private void onSend() {
        String text = questionInput.getText() == null ? "" : questionInput.getText().toString();
        if (QuestionController.normalize(text).isEmpty()) { showQuestionError(getString(R.string.question_empty)); return; }
        // 권한 승인 후 API worker가 실제 위치를 한 번 수집한다.
        withAiNotice(() -> locationPermission.run(() -> sendLocatedQuestion(text)));
    }

    /** AI기본법 제31조 사전 고지: 처음 질문하기 전에 한 번, 답변과 목소리가 AI로 만든 것임을 알린다. */
    private void withAiNotice(Runnable action) {
        android.content.SharedPreferences prefs = getSharedPreferences("ai_notice", MODE_PRIVATE);
        if (prefs.getBoolean("seen", false)) { action.run(); return; }
        hideKeyboard();
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ai_notice_title)
                .setMessage(R.string.ai_notice_body)
                .setPositiveButton(R.string.ai_notice_ok, (dialog, which) -> {
                    prefs.edit().putBoolean("seen", true).apply();
                    action.run();
                })
                .setNegativeButton(R.string.ai_notice_later, null)
                .show();
    }

    private void sendLocatedQuestion(String text) {
        showQuestionError(null);
        // 해설 아래 추천 질문을 그대로 보낸 경우: 질문 화면 칩과 같은 검수 답변·음성으로 답한다(차감 없음).
        kr.doggabi.masil.chat.SuggestedAnswers.Item suggested = model.getSuggestions().findByQuestion(text);
        if (suggested != null && model.askSuggested(suggested.id)) {
            questionInput.setText(null);
            return;
        }
        switch (model.submit(text)) {
            case SENT:
                findViewById(R.id.question_empty_hint).setVisibility(View.GONE);
                myQuestion.setText(model.myQuestion);
                myQuestion.setVisibility(View.VISIBLE);
                // 보낸 질문은 말풍선으로 남기고 입력창은 비운다. 재시도는 저장된 요청으로 다시 보낸다.
                questionInput.setText(null);
                voiceQuestion.sent();
                break;
            case EMPTY:
                showQuestionError(getString(R.string.question_empty));
                break;
            case TOO_LONG:
                showQuestionError(getString(R.string.question_too_long,
                        QuestionController.MAX_LENGTH));
                break;
            case INVALID:
                showQuestionError(getString(R.string.question_invalid));
                break;
            case BUSY:
            case CLOSED:
                break;
        }
    }

    private void updateComposer() {
        String raw = questionInput.getText() == null ? "" : questionInput.getText().toString();
        String normalized = QuestionController.normalize(raw);
        int count = normalized.codePointCount(0, normalized.length());
        ((TextView)findViewById(R.id.question_counter)).setText(getString(R.string.question_count, count, QuestionController.MAX_LENGTH));
        QuestionController.SubmitResult validity = QuestionController.validate(raw);
        boolean enabled = validity == QuestionController.SubmitResult.SENT && !model.questions.isSending();
        sendButton.setEnabled(enabled); sendButton.setAlpha(enabled ? 1f : .45f);
        if (validity == QuestionController.SubmitResult.TOO_LONG) showQuestionError(getString(R.string.question_too_long, QuestionController.MAX_LENGTH));
        else if (validity == QuestionController.SubmitResult.INVALID) showQuestionError(getString(R.string.question_invalid));
        else showQuestionError(null);
    }

    private void showQuestionError(String message) {
        questionError.setText(message);
        questionError.setVisibility(message == null ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onSendingChanged(boolean sending) {
        if (voiceQuestion != null) voiceQuestion.sending(sending);
        updateComposer();
        cancelButton.setVisibility(sending ? View.VISIBLE : View.GONE);
        if (!sending) return;
        renderHistory();
        myQuestion.setText(model.myQuestion);
        myQuestion.setVisibility(View.VISIBLE);
        ((TextView)findViewById(R.id.answer_status)).setText(R.string.chat_status_loading);
        answerRow.setVisibility(View.VISIBLE);
        sendingIndicator.setVisibility(View.VISIBLE);
        answerText.setVisibility(View.GONE);
        sourceRow.setVisibility(View.GONE);
        retryButton.setVisibility(View.GONE);
        voiceRow.setVisibility(View.GONE);
        scrollChatToBottom();
    }

    @Override
    public void onSlow() {
        sendingIndicator.setVisibility(View.GONE);
        ((TextView)findViewById(R.id.answer_status)).setText(R.string.chat_status_slow);
        answerText.setText(R.string.answer_slow);
        answerText.setVisibility(View.VISIBLE);
    }

    @Override
    public void onVoiceChanged(boolean available, boolean speaking, NarrationViewModel.VoiceNote note) {
        voiceRow.setVisibility(available ? View.VISIBLE : View.GONE);
        if (voiceQuestion != null) voiceQuestion.speaking(speaking);
        voiceButton.setText(speaking ? R.string.answer_voice_stop : R.string.answer_voice_play);
        @StringRes int noteText;
        switch (note) {
            case NOT_ON_SITE:
                noteText = R.string.voice_not_on_site;
                break;
            case DEVICE_VOICE:
                noteText = R.string.voice_device_fallback;
                break;
            case FAILED:
                noteText = R.string.voice_failed;
                break;
            default:
                noteText = 0;
                break;
        }
        voiceNote.setVisibility(noteText == 0 ? View.GONE : View.VISIBLE);
        if (noteText != 0) voiceNote.setText(noteText);
    }

    @Override
    public void onResult(QuestionResult result, boolean canRetry) {
        if (result.isSuggested()) {
            renderHistory();
            findViewById(R.id.question_empty_hint).setVisibility(View.GONE);
            myQuestion.setText(model.myQuestion);
            myQuestion.setVisibility(View.VISIBLE);
            voiceQuestion.sent();
        }
        sendingIndicator.setVisibility(View.GONE);
        retryButton.setVisibility(canRetry ? View.VISIBLE : View.GONE);
        if (requiresLoginPopup(result)) {
            answerRow.setVisibility(View.GONE);
            LoginRequiredDialog.show(this, R.string.narration_login_required,
                    !"AUTH_EMAIL_NOT_VERIFIED".equals(result.errorCode));
            return;
        }
        answerRow.setVisibility(View.VISIBLE);
        answerText.setVisibility(View.VISIBLE);
        ((TextView)findViewById(R.id.answer_status)).setText(statusLabel(result));
        answerText.setText(answerMessage(result, canRetry));
        sourceList.removeAllViews();
        if (result.status.hasAnswer()) {
            for (int i = 0; i < result.sources.size(); i++) {
                sourceList.addView(sourceView(i + 1, result.sources.get(i)));
            }
        }
        sourceRow.setVisibility(result.status.hasAnswer() ? View.VISIBLE : View.GONE);
        reportButton.setVisibility(result.isSuggested() ? View.GONE : View.VISIBLE);
        boolean alreadyReported = model.isCurrentAnswerReported();
        reportButton.setEnabled(!alreadyReported);
        reportButton.setAlpha(alreadyReported ? 0.45f : 1f);
        boolean isHold = result.status == AnswerStatus.INSUFFICIENT_EVIDENCE;
        holdLabelRow.setVisibility(isHold ? View.VISIBLE : View.GONE);
        answerBubble.setBackground(androidx.core.content.ContextCompat.getDrawable(this,
                isHold ? R.drawable.bg_bubble_guide_hold : R.drawable.bg_bubble_guide));
        scrollChatToBottom();
    }

    @Override
    public void onReported(String answerId) {
        Toast.makeText(this, R.string.report_success, Toast.LENGTH_SHORT).show();
        reportButton.setEnabled(false);
        reportButton.setAlpha(0.45f);
    }

    @Override
    public void onReportFailed(boolean retryable) {
        Toast.makeText(this,
                retryable ? R.string.report_error_retryable : R.string.report_error_not_found,
                Toast.LENGTH_SHORT).show();
    }

    @Override public void onConversationCleared() {
        clearConversationViews();
        Toast.makeText(this, R.string.chat_session_expired, Toast.LENGTH_LONG).show();
    }

    /** 다른 장소 이야기로 바뀌면 인물·사진·인사말·추천 질문을 새로 그리고 이전 장소의 대화 화면을 비운다. */
    @Override public void onStoryChanged() {
        ((NestedScrollView) findViewById(R.id.expanded_content)).scrollTo(0, 0);
        story = model.story;
        bindStory();
        voiceQuestion.setSuggestions(model.getSuggestions().items);
        clearConversationViews();
    }

    @Override public void onIdentityChanged() {
        clearConversationViews();
        Toast.makeText(this, R.string.chat_identity_changed, Toast.LENGTH_LONG).show();
    }

    private void clearConversationViews() {
        if (sourceDetails != null) sourceDetails.dismiss();
        renderHistory();
        myQuestion.setText(null); myQuestion.setVisibility(View.GONE);
        answerRow.setVisibility(View.GONE); questionInput.setText(null);
        voiceQuestion.close();
        if (model.mode == Mode.QUESTION) voiceQuestion.open(false);
    }

    private void renderHistory() {
        LinearLayout history = findViewById(R.id.chat_history);
        history.removeAllViews();
        for (ConversationLog.Turn turn : model.conversation.previous()) {
            View row = LayoutInflater.from(this).inflate(R.layout.item_chat_turn, history, false);
            ((TextView)row.findViewById(R.id.archive_question)).setText(turn.question);
            float size = answerText.getTextSize() / getResources().getDisplayMetrics().scaledDensity;
            ((TextView)row.findViewById(R.id.archive_question)).setTextSize(size);
            ((TextView)row.findViewById(R.id.archive_answer)).setTextSize(size);
            ((TextView)row.findViewById(R.id.archive_persona)).setText(personaName());
            ((ImageView)row.findViewById(R.id.archive_avatar)).setImageResource(story.personaAvatarRes);
            QuestionResult result = turn.result;
            if (result != null && requiresLoginPopup(result)) continue;
            if (result != null) {
                ((TextView)row.findViewById(R.id.archive_status)).setText(statusLabel(result));
                ((TextView)row.findViewById(R.id.archive_answer)).setText(answerMessage(result, false));
                boolean archiveHold = result.status == AnswerStatus.INSUFFICIENT_EVIDENCE;
                row.findViewById(R.id.archive_hold_label_row).setVisibility(archiveHold ? View.VISIBLE : View.GONE);
                row.findViewById(R.id.archive_bubble).setBackground(
                        androidx.core.content.ContextCompat.getDrawable(this,
                                archiveHold ? R.drawable.bg_bubble_guide_hold : R.drawable.bg_bubble_guide));
                if (result.status.hasAnswer()) {
                    LinearLayout sources = row.findViewById(R.id.archive_sources);
                    for (int i = 0; i < result.sources.size(); i++) sources.addView(sourceView(i + 1, result.sources.get(i)));
                }
            }
            history.addView(row);
        }
    }

    private boolean requiresLoginPopup(QuestionResult result) {
        return result.status == AnswerStatus.AUTH_REQUIRED
                && !"AUTH_NOT_CONFIGURED".equals(result.errorCode)
                && AuthSession.isConfigured(this);
    }

    @StringRes private int statusLabel(QuestionResult result) {
        if (result.isSuggested()) return R.string.chat_status_suggested;
        if (providerBusy(result)) return R.string.chat_status_provider_busy;
        if ("AI_PROVIDER_RATE_LIMITED".equals(result.errorCode)) return R.string.chat_status_provider_limit;
        // AI기본법 제31조 표시: 출처가 없는 인물 말투 일반 답변도 AI 답변임을 밝힌다.
        if (result.status == AnswerStatus.ANSWERED && result.sources.isEmpty()) return R.string.chat_status_answer_general;
        return statusLabel(result.status);
    }

    /** Provider congestion or the server-wide limit is not the visitor's own pace. */
    private static boolean providerBusy(QuestionResult result) {
        return "AI_PROVIDER_UNAVAILABLE".equals(result.errorCode) || "AI_PROVIDER_BUSY".equals(result.errorCode);
    }

    @StringRes private int statusLabel(AnswerStatus status) {
        switch (status) {
            case ANSWERED: return R.string.chat_status_answer;
            case PARTIAL: return R.string.chat_status_partial;
            case INSUFFICIENT_EVIDENCE: return R.string.chat_status_insufficient;
            case REFUSED: return R.string.chat_status_refused;
            case NEEDS_CLARIFICATION: return R.string.chat_status_clarify;
            case LOCATION_UNVERIFIED:
            case LOCATION_NOT_CONFIGURED:
            case NOT_ON_SITE: return R.string.chat_status_location;
            case TIMED_OUT: return R.string.chat_status_timeout;
            case RATE_LIMITED: return R.string.chat_status_limit;
            case AUTH_REQUIRED: return R.string.chat_status_auth;
            case CANCELLED: return R.string.chat_status_cancelled;
            default: return R.string.chat_status_failed;
        }
    }

    private String answerMessage(QuestionResult result, boolean canRetry) {
        if (result.status.hasAnswer()) return result.text == null ? getString(R.string.answer_partial_note) : result.text;
        if (providerBusy(result)) return getString(R.string.chat_provider_busy);
        if ("AI_PROVIDER_RATE_LIMITED".equals(result.errorCode)) return getString(R.string.chat_provider_limit);
        switch (result.status) {
            case INSUFFICIENT_EVIDENCE: return result.text != null ? result.text : getString(R.string.answer_insufficient);
            case REFUSED: return result.text != null ? result.text : getString(R.string.answer_refused);
            case NEEDS_CLARIFICATION: return result.text != null ? result.text : getString(R.string.answer_clarify);
            case LOCATION_UNVERIFIED: return getString(R.string.question_location_unverified);
            case LOCATION_NOT_CONFIGURED: return getString(R.string.question_location_not_configured);
            case NOT_ON_SITE: return getString(R.string.answer_not_on_site);
            case TIMED_OUT: return getString(canRetry ? R.string.answer_timed_out : R.string.chat_timeout_finished);
            case RATE_LIMITED: return getString("AI_MONTHLY_LIMIT".equals(result.errorCode)
                    ? R.string.answer_monthly_limited
                    : "AI_RATE_LIMIT".equals(result.errorCode) ? R.string.answer_too_fast : R.string.answer_rate_limited);
            case AUTH_REQUIRED: return getString(R.string.answer_auth_required);
            case CANCELLED: return getString(R.string.question_cancelled);
            case RESULT_UNAVAILABLE: return getString(canRetry ? R.string.chat_unavailable : R.string.chat_failed);
            default: return getString("AI_SOURCE_VALIDATION_FAILED".equals(result.errorCode) ? R.string.chat_source_failed
                    : canRetry ? R.string.answer_failed : R.string.chat_failed);
        }
    }

    private View sourceView(int number, AnswerSource source) {
        View view = LayoutInflater.from(this).inflate(R.layout.item_source, sourceList, false);
        // 출처의 기관·제목은 화면 언어로 보여 준다(번역이 없으면 한국어 원문).
        String label = getString(R.string.source_chip, number, kr.doggabi.masil.site.LocalizedContent.phrase(this, source.publisher),
                kr.doggabi.masil.site.LocalizedContent.phrase(this, source.title));
        ((TextView) view.findViewById(R.id.source_title)).setText(label);
        view.setContentDescription(label);
        view.setOnClickListener(v -> {
            hideKeyboard();
            if (sourceDetails != null) sourceDetails.dismiss();
            sourceDetails = SourceDetailsDialog.show(this, source);
        });
        return view;
    }

    private void scrollChatToBottom() {
        chatScroll.post(() -> chatScroll.smoothScrollTo(0, chatScroll.getChildAt(0).getHeight()));
    }

    private static String formatTime(long ms) {
        long seconds = Math.max(0, ms) / 1000;
        return String.format(Locale.KOREA, "%d:%02d", seconds / 60, seconds % 60);
    }

    /** 한국어 화면이면 인물 이름에 조사(와/과, 이/가)를 붙이고, 다른 언어면 이름만 돌려준다. */
    private String withParticle(String name, String afterConsonant, String afterVowel) {
        return kr.doggabi.masil.auth.AppLanguage.current(this) == kr.doggabi.masil.auth.AppLanguage.KOREAN
                ? name + kr.doggabi.masil.site.Josa.pick(name, afterConsonant, afterVowel) : name;
    }
}
