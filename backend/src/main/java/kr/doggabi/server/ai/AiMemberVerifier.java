package kr.doggabi.server.ai;

/** Adapter for the team's Firebase verifier. Never accept a UID supplied by the client. */
public interface AiMemberVerifier {
    /** Shared auth adapters distinguish unavailable verification from invalid credentials (return null). */
    final class VerificationUnavailable extends RuntimeException {
        public VerificationUnavailable() {super("Authentication verification unavailable");}
    }
    record VerifiedMember(String uid, boolean emailVerified) {}
    VerifiedMember verify(String firebaseIdToken);
}
