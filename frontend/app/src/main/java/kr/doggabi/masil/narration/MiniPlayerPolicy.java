package kr.doggabi.masil.narration;

/**
 * 지도에서 장소 상세나 다른 탭을 보고 돌아왔을 때 미니 플레이어를 다시 보여 줄지 정한다.
 *
 * <p>뒤로가기로 해설을 끝낼 때 「도감에 담기 / 버리기 / 취소」를 묻는 확인창은 미니 플레이어가 보일 때만 걸린다.
 * 해설 한 편이 끝까지 재생돼 재생 중도 일시정지도 아닌 상태에서 미니 플레이어를 숨겨 두면, 들은 기록이 남아 있어도
 * 뒤로가기가 확인창 없이 앱을 나가 버린다. 그래서 저장하지 않은 청취 기록·대화가 있으면 재생 상태와 상관없이 다시 보여 준다.
 */
final class MiniPlayerPolicy {
    private MiniPlayerPolicy() {
    }

    /**
     * @param state          지금 해설 플레이어 상태
     * @param unsavedSession 저장하지 않은 청취 기록, 질문 대화, 입력 중인 질문 중 하나라도 있는지
     */
    static boolean shouldRestore(NarrationPlayer.State state, boolean unsavedSession) {
        return state == NarrationPlayer.State.PLAYING || state == NarrationPlayer.State.PAUSED || unsavedSession;
    }
}
