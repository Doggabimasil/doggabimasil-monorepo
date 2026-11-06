package kr.doggabi.masil.chat;

/** Called only on the HTTP executor, never the main thread. Tokens are never persisted. */
public interface QuestionTokenProvider {
    String token(boolean allowAnonymous) throws Failure;
    final class Failure extends Exception {
        public final String code;
        public Failure(String code) { super(code); this.code = code; }
    }
}
