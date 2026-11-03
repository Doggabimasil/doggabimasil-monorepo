package kr.doggabi.masil.auth;

/** 가입 비밀번호 규칙: 8자 이상, 영문과 숫자 모두 포함, 기호 포함. */
public final class PasswordRules {

	private PasswordRules() {
	}

	public static boolean hasMinLength(String password) {
		return password.length() >= 8;
	}

	public static boolean hasLetterAndDigit(String password) {
		boolean letter = false;
		boolean digit = false;
		for (int i = 0; i < password.length(); i++) {
			char c = password.charAt(i);
			if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
				letter = true;
			} else if (c >= '0' && c <= '9') {
				digit = true;
			}
		}
		return letter && digit;
	}

	public static boolean hasSymbol(String password) {
		for (int i = 0; i < password.length(); i++) {
			char c = password.charAt(i);
			if (!Character.isLetterOrDigit(c) && !Character.isWhitespace(c)) {
				return true;
			}
		}
		return false;
	}

	public static boolean isValid(String password) {
		return hasMinLength(password) && hasLetterAndDigit(password) && hasSymbol(password);
	}
}
