package kr.doggabi.server.voice;

/** 문장을 인물 목소리 음성(WAV)으로 바꾼다. 테스트에서는 가짜 구현으로 바꿔 쓴다. */
public interface SpeechSynthesizer {

	/** 공급자 키가 서버 환경에 설정되어 있는지. */
	boolean configured();

	/**
	 * @param text      이미 검사·정리된 읽을 문장
	 * @param voiceName    공급자의 목소리 이름
	 * @param instructions 낭독 문장과 분리해 보낼 말투 지시. 지원하지 않는 공급자는 무시한다. 없으면 null
	 * @return WAV 바이트
	 * @throws SynthesisException 시간 초과·공급자 혼잡·실패
	 */
	byte[] synthesize(String text, String voiceName, String instructions);

	class SynthesisException extends RuntimeException {

		public enum Kind { TIMEOUT, BUSY, FAILED }

		private final Kind kind;

		public SynthesisException(Kind kind, String message) {
			super(message);
			this.kind = kind;
		}

		public Kind kind() {
			return kind;
		}
	}
}
