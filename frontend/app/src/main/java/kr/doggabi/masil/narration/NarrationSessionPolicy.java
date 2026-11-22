package kr.doggabi.masil.narration;

/**
 * 해설 세션을 끝내거나 다른 장소로 넘길 때, 저장하지 않은 청취 기록·대화를 놓치지 않게 하는 판정.
 *
 * <p>「도감에 담기 / 버리기 / 취소」 확인은 미니 플레이어가 보일 때 뒤로가기, 그리고 다른 장소 해설을 시작할 때 걸린다.
 * 둘 다 플레이어 상태(재생·일시정지)만 보면, 한 편이 끝까지 재생됐거나(COMPLETED) 다음 음원을 못 불러온(ERROR) 상태에서
 * 들은 기록이 남아 있어도 확인 없이 지나가 버린다. 그래서 저장하지 않은 세션이 있는지를 함께 본다.
 */
final class NarrationSessionPolicy {
    private NarrationSessionPolicy() {
    }

    /**
     * 장소 상세나 다른 탭을 보고 지도로 돌아왔을 때 미니 플레이어를 다시 보여 줄지.
     *
     * @param state          지금 해설 플레이어 상태
     * @param unsavedSession 저장하지 않은 청취 기록, 질문 대화, 입력 중인 질문 중 하나라도 있는지
     */
    static boolean shouldRestoreMiniPlayer(NarrationPlayer.State state, boolean unsavedSession) {
        return state == NarrationPlayer.State.PLAYING || state == NarrationPlayer.State.PAUSED || unsavedSession;
    }

    /**
     * 다른 장소의 해설을 시작하기 전에 지금 세션을 저장·버릴지 물어야 하는지. 같은 장소면 묻지 않는다.
     *
     * @param sameSite       시작하려는 장소가 지금 세션의 장소인지
     * @param sessionData    플레이어가 재생·일시정지·재생 완료 상태이거나 보낸 질문이 있는지
     * @param unsavedSession 저장하지 않은 청취 기록, 질문 대화, 입력 중인 질문 중 하나라도 있는지
     */
    static boolean mustConfirmBeforeOtherPlace(boolean sameSite, boolean sessionData, boolean unsavedSession) {
        return !sameSite && (sessionData || unsavedSession);
    }
}
