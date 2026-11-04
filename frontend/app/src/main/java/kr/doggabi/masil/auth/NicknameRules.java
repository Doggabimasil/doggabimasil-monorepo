package kr.doggabi.masil.auth;

/** 닉네임 규칙: 앞뒤 공백을 뺀 1~12자 (서버 회원 등록과 같은 기준). */
public final class NicknameRules {

	public static final int MAX = 12;

	private NicknameRules() {
	}

	public static boolean isValid(String nickname) {
		String trimmed = nickname == null ? "" : nickname.strip();
		int length = trimmed.codePointCount(0, trimmed.length());
		return length >= 1 && length <= MAX;
	}

	/** 12자를 넘으면 앞 12자만 남긴다 (Google 계정 이름 등 외부 값용). */
	public static String truncate(String nickname) {
		String trimmed = nickname.strip();
		return trimmed.codePointCount(0, trimmed.length()) <= MAX
				? trimmed
				: trimmed.substring(0, trimmed.offsetByCodePoints(0, MAX));
	}
}
