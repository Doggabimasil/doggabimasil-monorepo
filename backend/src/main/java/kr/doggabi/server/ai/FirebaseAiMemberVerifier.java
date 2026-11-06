package kr.doggabi.server.ai;

import kr.doggabi.server.auth.TokenVerifier;

/** Uses the shared revocation-aware Firebase verifier; it grants no membership privileges. */
final class FirebaseAiMemberVerifier implements AiMemberVerifier {
    private final TokenVerifier verifier;
    FirebaseAiMemberVerifier(TokenVerifier verifier) { this.verifier = verifier; }
    @Override public VerifiedMember verify(String idToken) {
        try {
            var token = verifier.verify(idToken);
            if (token == null) return null;
            return new VerifiedMember(token.uid(), token.emailVerified());
        } catch (TokenVerifier.InvalidTokenException invalid) {
            return null;
        } catch (TokenVerifier.VerificationUnavailableException unavailable) {
            throw new VerificationUnavailable();
        }
    }
}
