package kr.doggabi.masil.narration;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NarrationSessionPolicyTest {

    @Test
    public void playingOrPausedAlwaysComesBack() {
        assertTrue(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.PLAYING, false));
        assertTrue(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.PAUSED, false));
    }

    /** 기본 해설을 끝까지 듣고(10%) 상세를 열었다 닫아도 뒤로가기 확인창이 걸리도록 미니 플레이어가 돌아온다. */
    @Test
    public void finishedOrFailedTrackWithUnsavedListeningComesBack() {
        assertTrue(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.COMPLETED, true));
        assertTrue(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.READY, true));
        assertTrue(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.ERROR, true));
    }

    /** 해설을 끝냈거나(버리기·저장) 아무것도 듣지 않았으면 다시 띄우지 않는다. */
    @Test
    public void nothingToAskStaysHidden() {
        assertFalse(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.COMPLETED, false));
        assertFalse(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.READY, false));
        assertFalse(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.IDLE, false));
        assertFalse(NarrationSessionPolicy.shouldRestoreMiniPlayer(NarrationPlayer.State.LOADING, false));
    }

    /**
     * 한 편을 일부 듣고 다음 음원 로딩이 실패해 플레이어가 ERROR여도(hasSessionData false) 청취 기록이 남아 있으면,
     * 다른 장소 해설을 시작하기 전에 저장·버리기를 묻는다 (연주 리뷰 #188 P2).
     */
    @Test
    public void otherPlaceAsksWhenListeningRemainsEvenIfPlayerFailed() {
        assertTrue(NarrationSessionPolicy.mustConfirmBeforeOtherPlace(false, false, true));
        assertTrue(NarrationSessionPolicy.mustConfirmBeforeOtherPlace(false, true, false));
    }

    @Test
    public void samePlaceOrEmptySessionStartsWithoutAsking() {
        assertFalse(NarrationSessionPolicy.mustConfirmBeforeOtherPlace(true, true, true));
        assertFalse(NarrationSessionPolicy.mustConfirmBeforeOtherPlace(false, false, false));
    }
}
