package kr.doggabi.masil.auth;

import java.util.Locale;
import java.util.Set;

/** Client-side feedback for new passwords. Firebase enforces the configured length policy. */
public final class PasswordRules {
    public static final int MIN_LENGTH = 8; // Firebase 비밀번호 정책(최소 8자)과 같게 둔다
    public static final int MAX_LENGTH = 64;

    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "12345678", "123456789", "1234567890", "87654321", "password", "password1",
            "qwerty12", "qwerty123", "1q2w3e4r", "1q2w3e4r5t", "qwer1234", "asdf1234",
            "abcd1234", "abc12345", "iloveyou", "sunshine", "doggabimasil",
            "123456789012345", "1234567890123456", "12345678901234567890",
            "passwordpassword", "password123456789", "password1234567890",
            "qwertyuiopasdfghjkl", "qwertyuiopasdfghjklzxcvbnm",
            "abcdefghijklmnop", "abcdefghijklmnopqrstuvwxyz",
            "correcthorsebatterystaple", "doggabimasil1234"
    );

    private PasswordRules() {
    }

    public static boolean hasValidLength(CharSequence password) {
        int length = Character.codePointCount(password, 0, password.length());
        return length >= MIN_LENGTH && length <= MAX_LENGTH;
    }

    public static boolean isCommon(String password) {
        String candidate = password.trim().toLowerCase(Locale.ROOT);
        return COMMON_PASSWORDS.contains(candidate) || (!candidate.isEmpty()
                && candidate.codePoints().allMatch(value -> value == candidate.codePointAt(0)));
    }

    public static boolean isValid(String password) {
        return hasValidLength(password) && !isCommon(password);
    }
}
