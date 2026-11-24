package kr.doggabi.masil.narration;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import java.util.ArrayList;
import kr.doggabi.masil.R;

/** Yeon 54:2013–2049. Input only: recognition never submits a question or stores audio. */
final class VoiceQuestionUi {
    interface Host {
        void requestPermission();
        void pauseAudio();
        void stopAnswer();
        void close();
        void speed(float speed);
        void askSuggested(String id);
        /** 지금 나오는 답변 목소리의 크기(0~1, 알 수 없으면 -1). */
        float voiceLevel();
    }
    private final AppCompatActivity activity;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final View welcome, controls, inputBar, partial;
    private final TextView hint;
    private final EditText input;
    private final VoiceMicButton mic;
    private final WaveformView wave;
    private SpeechRecognizer recognizer;
    private BottomSheetDialog dialog;
    private boolean hasConversation;
    private boolean textMode, listening, awaiting, sending, speaking, opened;
    private int epoch;
    private int fontSize = 14;
    private float voiceSpeed = 1f;
    private float downY;
    private boolean gestureCancelled;
    private boolean touchClick;
    private final Runnable recognitionDeadline = () -> fail(R.string.voice_input_failed);

    VoiceQuestionUi(AppCompatActivity activity, Host host) {
        this.activity = activity; this.host = host;
        welcome = activity.findViewById(R.id.voice_welcome);
        controls = activity.findViewById(R.id.voice_controls);
        inputBar = activity.findViewById(R.id.input_bar);
        partial = activity.findViewById(R.id.voice_partial);
        hint = activity.findViewById(R.id.voice_hint);
        input = activity.findViewById(R.id.question_input);
        mic = activity.findViewById(R.id.voice_mic);
        wave = activity.findViewById(R.id.question_waveform);
        activity.findViewById(R.id.voice_switch).setOnClickListener(v -> {
            InputMethodManager imm = activity.getSystemService(InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
            input.clearFocus(); textMode = false; render();
        });
        activity.findViewById(R.id.voice_keyboard).setOnClickListener(v -> textMode(true));
        activity.findViewById(R.id.voice_end).setOnClickListener(v -> host.close());
        activity.findViewById(R.id.question_settings).setOnClickListener(v -> settings());
        // Accessibility click starts/stops recognition; touch uses push-to-talk.
        mic.setOnClickListener(v -> {
            if (touchClick) return;
            if (speaking) host.stopAnswer();
            else if (listening) finishInput();
            else if (!awaiting) beginInput();
        });
        mic.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = event.getRawY(); gestureCancelled = false;
                    if (speaking) { host.stopAnswer(); gestureCancelled = true; }
                    else beginInput();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!gestureCancelled && downY - event.getRawY() > dp(64)) {
                        gestureCancelled = true; cancel(); message(R.string.voice_cancelled);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!gestureCancelled) {
                        finishInput();
                        touchClick = true; v.performClick(); touchClick = false;
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    cancel(); return true;
                default: return true;
            }
        });
        input.setOnFocusChangeListener((v, focused) -> { if (focused) host.pauseAudio(); });
    }

    /** Chips come from the story's reviewed answers; a story without them shows none. */
    void setSuggestions(java.util.List<kr.doggabi.masil.chat.SuggestedAnswers.Item> items) {
        int[] chips = {R.id.voice_suggestion_one, R.id.voice_suggestion_two, R.id.voice_suggestion_three, R.id.voice_suggestion_four};
        activity.findViewById(R.id.voice_suggestions_label).setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        for (int i = 0; i < chips.length; i++) {
            TextView chip = activity.findViewById(chips[i]);
            if (i >= items.size()) { chip.setVisibility(View.GONE); chip.setOnClickListener(null); continue; }
            kr.doggabi.masil.chat.SuggestedAnswers.Item item = items.get(i);
            chip.setVisibility(View.VISIBLE);
            chip.setText(item.question);
            chip.setOnClickListener(v -> { if (!sending) host.askSuggested(item.id); });
        }
        stackIfCrowded(activity.findViewById(chips[0]), activity.findViewById(chips[1]));
        stackIfCrowded(activity.findViewById(chips[2]), activity.findViewById(chips[3]));
        fitWelcome();
        // 대화 중에도 다시 고를 수 있는 가로 칩 줄(전체 목록).
        android.widget.LinearLayout bar = activity.findViewById(R.id.voice_suggestion_bar_items);
        bar.removeAllViews();
        int gap = Math.round(6 * activity.getResources().getDisplayMetrics().density);
        for (kr.doggabi.masil.chat.SuggestedAnswers.Item item : items) {
            TextView chip = new TextView(activity, null, 0, R.style.Yeon_Suggestion);
            chip.setText(item.question);
            chip.setSingleLine(true);
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(gap);
            chip.setOnClickListener(v -> { if (!sending) host.askSuggested(item.id); });
            bar.addView(chip, lp);
        }
        hasSuggestions = !items.isEmpty();
        render();
    }

    /** 해설 화면의 추천 질문: 같은 문구를 입력창에 넣기만 하고 보내지 않는다. 사용자가 확인한 뒤 전송한다. */
    void prefill(String text) {
        if (!opened || sending) return;
        textMode(true);
        input.setText(text);
        input.setSelection(input.length());
    }

    void open(boolean hasQuestion) {
        opened = true;
        textMode = false;
        input.clearFocus();
        hasConversation = hasQuestion;
        render();
    }
    void close() {
        opened = false; cancel();
        if (dialog != null) dialog.dismiss();
    }
    void destroy() { close(); }
    void permissionResult(boolean granted) {
        if (!opened) return;
        message(granted ? R.string.voice_permission_ready : R.string.voice_permission_denied);
        if (!granted) textMode(true);
        // Never start recording from a permission callback: require a fresh explicit press.
    }
    void sending(boolean value) {
        sending = value;
        if (value) { cancel(); welcome.setVisibility(View.GONE); }
        render();
    }
    void speaking(boolean value) { speaking = value; render(); }
    void sent() {
        hasConversation = true;
        welcome.setVisibility(View.GONE);
        textMode = false;
        input.clearFocus();
        InputMethodManager imm = activity.getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        render();
    }
    private void textMode(boolean keyboard) {
        cancel(); host.pauseAudio(); textMode = true; render();
        input.requestFocus();
        if (keyboard) input.post(() -> {
            if (!opened || !textMode) return;
            InputMethodManager imm = activity.getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
    }
    private void beginInput() {
        if (!opened || sending || awaiting || listening) return;
        host.pauseAudio();
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) { permissionIntro(); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            message(R.string.voice_unavailable); textMode(true); return;
        }
        host.pauseAudio();
        cancel();
        final int token = epoch;
        listening = true;
        ((TextView)partial).setText(""); partial.setVisibility(View.GONE);
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(activity);
            recognizer.setRecognitionListener(new RecognitionListener() {
                private boolean current() { return token == epoch && opened; }
                @Override public void onReadyForSpeech(Bundle params) { }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rms) { if (current()) wave.setInputLevel(rms); }
                @Override public void onBufferReceived(byte[] buffer) { /* Audio is never retained. */ }
                @Override public void onEndOfSpeech() { if (current()) { listening = false; awaiting = true; armDeadline(); render(); } }
                @Override public void onError(int error) { if (current()) fail(R.string.voice_input_failed); }
                @Override public void onResults(Bundle results) {
                    if (!current()) return;
                    ArrayList<String> lines = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (lines == null || lines.isEmpty() || lines.get(0).trim().isEmpty()) { fail(R.string.voice_input_failed); return; }
                    String text = lines.get(0).trim();
                    cancel(); input.setText(text); input.setSelection(input.length());
                    textMode(true); message(R.string.voice_review);
                }
                @Override public void onPartialResults(Bundle results) {
                    if (!current()) return;
                    ArrayList<String> lines = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (lines != null && !lines.isEmpty()) {
                        ((TextView)partial).setText(lines.get(0)); partial.setVisibility(View.VISIBLE);
                    }
                }
                @Override public void onEvent(int type, Bundle params) { }
            });
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,
                            kr.doggabi.masil.auth.AppLanguage.current(activity).speechTag())
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            recognizer.startListening(intent);
            // A stuck recognition service cannot leave the microphone active indefinitely.
            main.postDelayed(recognitionDeadline, 30_000);
            render();
        } catch (RuntimeException e) { fail(R.string.voice_unavailable); }
    }
    private void finishInput() {
        if (!listening || recognizer == null) return;
        listening = false; awaiting = true; render(); armDeadline();
        try { recognizer.stopListening(); } catch (RuntimeException e) { fail(R.string.voice_input_failed); }
    }
    private void armDeadline() {
        main.removeCallbacks(recognitionDeadline); main.postDelayed(recognitionDeadline, 8_000);
    }
    void cancel() {
        ++epoch; listening = false; awaiting = false;
        main.removeCallbacks(recognitionDeadline);
        SpeechRecognizer old = recognizer; recognizer = null;
        if (old != null) { old.cancel(); old.destroy(); }
        partial.setVisibility(View.GONE); render();
        // 질문 화면이 처음 보이거나 키보드로 높이가 바뀌면 첫 화면이 그 안에 들어가게 다시 맞춘다.
        activity.findViewById(R.id.chat_scroll).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot || r - l != or - ol) fitWelcome();
        });
    }
    private void fail(int reason) { cancel(); if (opened) message(reason); }
    private final java.util.Map<View, Integer> chipGaps = new java.util.HashMap<>();
    private boolean hasSuggestions;

    private void render() {
        boolean welcomeShown = !hasConversation && !listening && !awaiting && !textMode;
        welcome.setVisibility(welcomeShown ? View.VISIBLE : View.GONE);
        activity.findViewById(R.id.voice_suggestion_bar).setVisibility(hasSuggestions && !welcomeShown && !listening ? View.VISIBLE : View.GONE);
        activity.findViewById(R.id.voice_intro_row).setVisibility(hasConversation || listening || awaiting || textMode ? View.VISIBLE : View.GONE);
        controls.setVisibility(textMode ? View.GONE : View.VISIBLE);
        inputBar.setVisibility(textMode ? View.VISIBLE : View.GONE);
        mic.setEnabled(!sending && !awaiting);
        mic.setAlpha(sending || awaiting ? .5f : 1f);
        mic.setImageResource(speaking ? R.drawable.yeon_voice_speaking : listening ? R.drawable.yeon_voice_listening : R.drawable.yeon_voice_mic);
        mic.setContentDescription(activity.getString(speaking ? R.string.answer_voice_stop : R.string.voice_hold_hint));
        wave.setVisibility(listening || speaking ? View.VISIBLE : View.GONE);
        wave.setListening(listening); wave.setActive(listening || speaking);
        wave.setSpeaking(speaking && !listening, host::voiceLevel);
        hint.setText(listening ? R.string.voice_release_hint : awaiting ? R.string.voice_recognizing
                : sending ? R.string.voice_thinking : speaking ? R.string.voice_speaking : R.string.voice_hold_hint);
        activity.findViewById(R.id.voice_button).setVisibility((textMode || !speaking) ? View.VISIBLE : View.GONE);
    }
    private void permissionIntro() {
        if (dialog != null && dialog.isShowing()) return;
        LinearLayout box = sheet();
        android.widget.ImageView portrait = new android.widget.ImageView(activity);
        portrait.setImageResource(R.drawable.avatar_sindeok);
        LinearLayout.LayoutParams avatar = new LinearLayout.LayoutParams(dp(64), dp(64));
        avatar.gravity = android.view.Gravity.CENTER_HORIZONTAL; box.addView(portrait, avatar);
        TextView title = label(box, R.string.voice_permission_title, 21);
        title.setGravity(android.view.Gravity.CENTER);
        title.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(activity, R.font.gowun_batang_bold));
        LinearLayout points = new LinearLayout(activity); points.setOrientation(LinearLayout.VERTICAL);
        points.setPadding(dp(14), dp(8), dp(14), dp(8));
        android.graphics.drawable.GradientDrawable card = new android.graphics.drawable.GradientDrawable();
        card.setColor(ContextCompat.getColor(activity, R.color.narration_bg_surface)); card.setCornerRadius(dp(16)); points.setBackground(card);
        box.addView(points);
        int[] descriptions = {R.string.voice_permission_point_one, R.string.voice_permission_point_two, R.string.voice_permission_point_three, R.string.voice_permission_point_four};
        for (int id : descriptions) {
            LinearLayout line = row(points); line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            android.widget.ImageView icon = new android.widget.ImageView(activity); icon.setImageResource(R.drawable.ic_mic);
            icon.setImageTintList(android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.narration_accent_dokkaebi)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(18),dp(18)); params.setMarginEnd(dp(10)); line.addView(icon, params);
            label(line, id, 12);
        }
        MaterialButton allow = button(box, activity.getString(R.string.voice_allow));
        allow.setOnClickListener(v -> { dialog.dismiss(); host.requestPermission(); });
        MaterialButton fallback = button(box, activity.getString(R.string.voice_keyboard));
        fallback.setBackgroundTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
        fallback.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_muted));
        fallback.setOnClickListener(v -> { dialog.dismiss(); textMode(true); });
        dialog.show();
    }
    private void settings() {
        cancel(); host.pauseAudio();
        LinearLayout box = sheet(); TextView title = label(box, R.string.voice_settings, 17);
        title.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(activity, R.font.gowun_batang_bold));
        settingLabel(box, R.string.voice_setting_mode);
        LinearLayout modes = row(box);
        modes.setPadding(dp(4), dp(4), dp(4), dp(4));
        android.graphics.drawable.GradientDrawable segment = new android.graphics.drawable.GradientDrawable();
        segment.setColor(android.graphics.Color.parseColor("#142039")); segment.setCornerRadius(dp(22)); modes.setBackground(segment);
        MaterialButton push = button(modes, activity.getString(R.string.voice_push_mode));
        MaterialButton automatic = button(modes, activity.getString(R.string.voice_setting_auto));
        LinearLayout.LayoutParams modeSize = new LinearLayout.LayoutParams(0, dp(36), 1f);
        push.setLayoutParams(modeSize);
        LinearLayout.LayoutParams autoSize = new LinearLayout.LayoutParams(0, dp(36), 1f); autoSize.setMarginStart(dp(4)); automatic.setLayoutParams(autoSize);
        automatic.setBackgroundTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
        automatic.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_muted));
        automatic.setEnabled(false); automatic.setAlpha(.45f);
        for (MaterialButton mode : new MaterialButton[]{push, automatic}) { // 번역이 길어도 한 줄에 들어가게 글자를 줄인다
            mode.setMaxLines(1); mode.setPadding(dp(8), 0, dp(8), 0);
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(mode, 10, 13, 1,
                    android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        TextView description = label(box, R.string.voice_setting_description, 12);
        description.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_muted));
        settingLabel(box, R.string.voice_setting_font);
        LinearLayout fonts = row(box);
        final int[] size = {fontSize}; final float[] rate = {voiceSpeed};
        int[] labels = {R.string.voice_setting_small, R.string.voice_setting_normal, R.string.voice_setting_large};
        int[] sizes = {12, 14, 18};
        for (int i = 0; i < sizes.length; i++) {
            final int value = sizes[i];
            MaterialButton b = button(fonts, activity.getString(labels[i]));
            b.setOnClickListener(v -> { size[0] = value; select(fonts, b); });
            chipSize(b); tintChoice(b, value == fontSize);
        }
        settingLabel(box, R.string.voice_setting_speed);
        LinearLayout speeds = row(box);
        for (float value : new float[]{.8f, 1f, 1.2f}) {
            MaterialButton b = button(speeds, value + "×");
            b.setOnClickListener(v -> { rate[0] = value; select(speeds, b); });
            chipSize(b); tintChoice(b, value == voiceSpeed);
        }
        MaterialButton apply = button(box, activity.getString(R.string.voice_apply));
        LinearLayout.LayoutParams applySize = (LinearLayout.LayoutParams)apply.getLayoutParams();
        applySize.topMargin = dp(18); apply.setLayoutParams(applySize); apply.setTextSize(16);
        apply.setOnClickListener(v -> {
            ((TextView)activity.findViewById(R.id.answer_text)).setTextSize(size[0]);
            ((TextView)activity.findViewById(R.id.my_question)).setTextSize(size[0]);
            LinearLayout history = activity.findViewById(R.id.chat_history);
            for (int i = 0; i < history.getChildCount(); i++) {
                View turn = history.getChildAt(i);
                ((TextView)turn.findViewById(R.id.archive_question)).setTextSize(size[0]);
                ((TextView)turn.findViewById(R.id.archive_answer)).setTextSize(size[0]);
            }
            fontSize = size[0]; voiceSpeed = rate[0]; host.speed(rate[0]); dialog.dismiss();
        });
        dialog.show();
    }
    private LinearLayout sheet() {
        if (dialog != null) dialog.dismiss();
        dialog = new BottomSheetDialog(activity);
        LinearLayout box = new LinearLayout(activity); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(24));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(activity, R.color.narration_bg_sheet));
        bg.setCornerRadii(new float[]{dp(24),dp(24),dp(24),dp(24),0,0,0,0}); box.setBackground(bg);
        View handle = new View(activity); handle.setBackgroundResource(R.drawable.bg_handle);
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(40), dp(4));
        grip.gravity = android.view.Gravity.CENTER_HORIZONTAL; grip.bottomMargin = dp(16); box.addView(handle, grip);
        dialog.setContentView(box); return box;
    }
    private LinearLayout row(LinearLayout box) {
        LinearLayout row = new LinearLayout(activity); box.addView(row); return row;
    }
    private TextView label(LinearLayout box, int text, int size) {
        TextView label = new TextView(activity); label.setText(text); label.setTextSize(size);
        label.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_primary));
        label.setPadding(0, dp(8), 0, dp(8)); box.addView(label); return label;
    }
    private MaterialButton button(LinearLayout box, String text) {
        MaterialButton b = new MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonStyle);
        b.setText(text); b.setTextSize(13); b.setLetterSpacing(0);
        b.setInsetTop(0); b.setInsetBottom(0); b.setMinHeight(0); b.setMinimumHeight(0); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.narration_text_primary)));
        b.setTextColor(ContextCompat.getColor(activity, R.color.narration_bg_base));
        b.setCornerRadius(dp(28));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                box.getOrientation() == LinearLayout.HORIZONTAL ? 0 : LinearLayout.LayoutParams.MATCH_PARENT, dp(54),
                box.getOrientation() == LinearLayout.HORIZONTAL ? 1f : 0f);
        if (box.getOrientation() == LinearLayout.HORIZONTAL && box.getChildCount() > 0) params.setMarginStart(dp(8));
        box.addView(b, params); return b;
    }
    private void select(LinearLayout row, View selected) {
        for (int i = 0; i < row.getChildCount(); i++) tintChoice((MaterialButton)row.getChildAt(i), row.getChildAt(i) == selected);
    }
    private void chipSize(MaterialButton b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        p.setMarginEnd(dp(8)); b.setLayoutParams(p); b.setPadding(dp(12), 0, dp(12), 0);
    }
    private void settingLabel(LinearLayout box, int text) {
        TextView label = label(box, text, 14); label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setPadding(0, dp(18), 0, dp(10));
    }
    private void tintChoice(MaterialButton b, boolean selected) {
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity,
                selected ? R.color.narration_accent_dokkaebi : R.color.narration_bg_surface)));
        b.setTextColor(ContextCompat.getColor(activity, selected ? R.color.narration_bg_base : R.color.narration_text_primary));
    }
    private void message(int text) { Toast.makeText(activity, text, Toast.LENGTH_LONG).show(); }
    private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }

    /** 한 줄에 놓인 두 칩이 나란히 들어가지 않으면(번역되어 길어진 질문) 세로로 쌓아 여러 줄로 접히거나 잘리지 않게 한다. */
    private void stackIfCrowded(TextView first, TextView second) {
        android.widget.LinearLayout row = (android.widget.LinearLayout) first.getParent();
        android.widget.LinearLayout.LayoutParams params = (android.widget.LinearLayout.LayoutParams) second.getLayoutParams();
        if (!chipGaps.containsKey(second)) chipGaps.put(second, params.getMarginStart());
        int gap = chipGaps.get(second);
        row.post(() -> {
            int room = row.getWidth() > 0 ? row.getWidth()
                    : activity.getResources().getDisplayMetrics().widthPixels - dp(32);
            boolean stack = second.getVisibility() == View.VISIBLE
                    && chipWidth(first) + gap + chipWidth(second) > room;
            row.setOrientation(stack ? android.widget.LinearLayout.VERTICAL : android.widget.LinearLayout.HORIZONTAL);
            params.setMarginStart(stack ? 0 : gap);
            params.topMargin = stack ? dp(8) : 0;
            second.setLayoutParams(params);
        });
    }

    /**
     * 인사말과 추천 질문이 길어(번역, 큰 글자) 첫 화면이 한 번에 다 보이지 않으면, 인물 그림을 줄이고
     * 그래도 넘치면 인사말 글자를 조금 줄인다. 다 들어가는 화면(한국어 기본)은 디자인 그대로다.
     */
    private void fitWelcome() {
        View portrait = (View) activity.findViewById(R.id.voice_portrait).getParent();
        TextView greeting = activity.findViewById(R.id.question_empty_hint);
        View scroll = activity.findViewById(R.id.chat_scroll);
        welcome.post(() -> welcome.post(() -> { // 칩을 세로로 쌓은 뒤의 높이로 잰다
            if (welcome.getWidth() == 0 || scroll.getHeight() == 0) return;
            int full = dp(136), least = dp(72);
            int over = overflow(portrait, greeting, full, 21, scroll);
            if (over <= 0) return;
            if (full - over < least) { // 그림만 줄여서는 모자라다: 인사말을 줄이고 남는 만큼 그림을 다시 키운다
                over = overflow(portrait, greeting, full, 18, scroll);
            }
            setSquare(portrait, Math.max(least, full - Math.max(0, over)));
        }));
    }

    /** 인물 그림과 인사말 글자를 그 크기로 했을 때 첫 화면이 보이는 영역을 넘는 높이(px). */
    private int overflow(View portrait, TextView greeting, int portraitSize, int greetingSp, View scroll) {
        setSquare(portrait, portraitSize);
        greeting.setTextSize(greetingSp);
        welcome.measure(View.MeasureSpec.makeMeasureSpec(welcome.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return welcome.getMeasuredHeight() - scroll.getHeight();
    }

    private static void setSquare(View view, int size) {
        android.view.ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params.width == size && params.height == size) return;
        params.width = size; params.height = size;
        view.setLayoutParams(params);
    }

    private static float chipWidth(TextView chip) {
        return chip.getPaint().measureText(chip.getText().toString()) + chip.getPaddingLeft() + chip.getPaddingRight();
    }
}
