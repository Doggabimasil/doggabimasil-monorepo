package kr.doggabi.masil.narration;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MiniPlayerPolicyTest {

    @Test
    public void playingOrPausedAlwaysComesBack() {
        assertTrue(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.PLAYING, false));
        assertTrue(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.PAUSED, false));
    }

    /** 기본 해설을 끝까지 듣고(10%) 상세를 열었다 닫아도 뒤로가기 확인창이 걸리도록 미니 플레이어가 돌아온다. */
    @Test
    public void finishedTrackWithUnsavedListeningComesBack() {
        assertTrue(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.COMPLETED, true));
        assertTrue(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.READY, true));
        assertTrue(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.ERROR, true));
    }

    /** 해설을 끝냈거나(버리기·저장) 아무것도 듣지 않았으면 다시 띄우지 않는다. */
    @Test
    public void nothingToAskStaysHidden() {
        assertFalse(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.COMPLETED, false));
        assertFalse(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.READY, false));
        assertFalse(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.IDLE, false));
        assertFalse(MiniPlayerPolicy.shouldRestore(NarrationPlayer.State.LOADING, false));
    }
}
