package kr.doggabi.app.narration;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;

import kr.doggabi.app.chat.MainThreadScheduler;
import kr.doggabi.app.chat.MockQuestionApi;
import kr.doggabi.app.chat.QuestionController;
import kr.doggabi.app.chat.QuestionResult;
import kr.doggabi.app.chat.Scheduler;
import kr.doggabi.app.site.StoryContent;

/**
 * 화면 회전·다크 모드·시스템 테마 변경으로 Activity가 다시 만들어져도
 * 해설 재생과 질문 진행 상태가 끊기지 않도록 플레이어와 질문 컨트롤러를 보관한다.
 */
public class NarrationViewModel extends AndroidViewModel
        implements NarrationPlayer.Listener, QuestionController.Listener {

    public enum Mode { EXPANDED, MINI, QUESTION }

    /** 화면이 받는 재생·질문 이벤트. */
    public interface Host extends NarrationPlayer.Listener, QuestionController.Listener {
    }

    public final StoryContent story = StoryContent.jeongneung();
    public final NarrationPlayer player;
    public final QuestionController questions;

    // 화면을 다시 만들 때 되살릴 상태
    public Mode mode = Mode.EXPANDED;
    public int speedIndex;
    public boolean notificationPermissionAsked;
    public String myQuestion;
    private long positionMs;
    private long durationMs;
    private boolean sending;
    private QuestionResult lastResult;
    private boolean lastCanRetry;

    private Host host;

    public NarrationViewModel(@NonNull Application application) {
        super(application);
        Scheduler scheduler = new MainThreadScheduler();
        questions = new QuestionController(new MockQuestionApi(scheduler), scheduler, this,
                story.siteId, story.storyId);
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
        } else if (lastResult != null) {
            host.onResult(lastResult, lastCanRetry);
        }
    }

    public void detach(Host host) {
        if (this.host == host) this.host = null;
    }

    @Override
    protected void onCleared() {
        questions.cancel();
        player.release();
    }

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

    @Override
    public void onSendingChanged(boolean sending) {
        this.sending = sending;
        if (sending) lastResult = null;
        if (host != null) host.onSendingChanged(sending);
    }

    @Override
    public void onResult(QuestionResult result, boolean canRetry) {
        lastResult = result;
        lastCanRetry = canRetry;
        if (host != null) host.onResult(result, canRetry);
    }
}
