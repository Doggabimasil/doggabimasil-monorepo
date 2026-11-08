package kr.doggabi.masil.narration;

/**
 * 음원을 불러오는 중(LOADING)에 들어온 재생 요청을 READY까지 미뤄 두는 예약.
 * 불러오는 중에는 플레이어의 pause()가 아무 일도 하지 않으므로, 화면 이탈·멈춤·질문 화면 전환 때
 * 이 예약을 직접 취소해야 READY가 된 순간 해설이 저절로(백그라운드에서) 시작되지 않는다.
 */
final class PendingPlay {

    private boolean pending;

    /** 주제 카드·시작 버튼으로 재생을 요청했지만 아직 불러오는 중. */
    void request() { pending = true; }

    /** 멈춤·화면 이탈·질문 화면 전환·재생 오류. */
    void cancel() { pending = false; }

    boolean isPending() { return pending; }

    /** READY가 되었을 때 한 번만 true. 그 사이 취소됐으면 false. */
    boolean consumeOnReady() {
        boolean play = pending;
        pending = false;
        return play;
    }
}
