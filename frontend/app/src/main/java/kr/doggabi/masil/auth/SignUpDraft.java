package kr.doggabi.masil.auth;

/**
 * 가입 1단계(정보 입력)에서 2단계(약관 동의)로 넘기는 입력값.
 * 비밀번호가 Intent·저장 상태에 남지 않도록 메모리에만 두고, 가입이 끝나면 지운다.
 * 앱 프로세스가 종료되면 사라지며 이때는 1단계부터 다시 입력한다.
 */
public final class SignUpDraft {

	private static SignUpDraft current;

	public final String nickname;
	public final String email;
	String password;
	String createdUid;
	final String challenge;
	final String proof;
	final long proofDeadline;

	private SignUpDraft(String nickname, String email, String password, String challenge, String proof, long proofDeadline) {
		this.nickname = nickname;
		this.email = email;
		this.password = password;
		this.challenge = challenge;
		this.proof = proof;
		this.proofDeadline = proofDeadline;
	}

	public static void set(String nickname, String email, String password, String challenge, String proof, long proofDeadline) {
		current = new SignUpDraft(nickname, email, password, challenge, proof, proofDeadline);
	}

	public static SignUpDraft get() {
		return current;
	}

	void forgetPassword() {
		password = null;
	}

	public static void clear() {
		if (current != null) current.forgetPassword();
		current = null;
	}
}
