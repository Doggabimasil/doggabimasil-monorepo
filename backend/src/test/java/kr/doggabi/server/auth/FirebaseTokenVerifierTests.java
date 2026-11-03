package kr.doggabi.server.auth;

import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** SDK mocks only: no service credentials, user changes or Firebase network. */
class FirebaseTokenVerifierTests {
    @Test
    void verifiesRevocationAndDerivesIdentityFromVerifiedToken() throws Exception {
        FirebaseAuth auth = mock(FirebaseAuth.class);
        FirebaseToken decoded = mock(FirebaseToken.class);
        when(auth.verifyIdToken("synthetic-id-token", true)).thenReturn(decoded);
        when(decoded.getUid()).thenReturn("verified-uid");
        when(decoded.getEmail()).thenReturn("member@example.com");
        when(decoded.isEmailVerified()).thenReturn(true);
        when(decoded.getClaims()).thenReturn(Map.of("firebase", Map.of("sign_in_provider", "google.com")));
        VerifiedToken token = new FirebaseTokenVerifier(auth).verify("synthetic-id-token");
        assertThat(token.uid()).isEqualTo("verified-uid");
        assertThat(token.provider()).isEqualTo(VerifiedToken.PROVIDER_GOOGLE);
        verify(auth).verifyIdToken("synthetic-id-token", true);
        verifyNoMoreInteractions(auth);
    }

    @Test
    void invalidExpiredRevokedAndDisabledTokensAreRejected() throws Exception {
        for (AuthErrorCode code : new AuthErrorCode[]{AuthErrorCode.INVALID_ID_TOKEN,
                AuthErrorCode.EXPIRED_ID_TOKEN, AuthErrorCode.REVOKED_ID_TOKEN,
                AuthErrorCode.USER_DISABLED, AuthErrorCode.USER_NOT_FOUND}) {
            FirebaseAuth auth = mock(FirebaseAuth.class);
            FirebaseAuthException error = mock(FirebaseAuthException.class);
            when(error.getAuthErrorCode()).thenReturn(code);
            when(auth.verifyIdToken("synthetic-id-token", true)).thenThrow(error);
            assertThatThrownBy(() -> new FirebaseTokenVerifier(auth).verify("synthetic-id-token"))
                    .isInstanceOf(TokenVerifier.InvalidTokenException.class);
        }
    }

    @Test
    void certificateAndConfigurationFailuresAreNotMisreportedAsBadUserTokens() throws Exception {
        for (AuthErrorCode code : new AuthErrorCode[]{AuthErrorCode.CERTIFICATE_FETCH_FAILED,
                AuthErrorCode.CONFIGURATION_NOT_FOUND, null}) {
            FirebaseAuth auth = mock(FirebaseAuth.class);
            FirebaseAuthException error = mock(FirebaseAuthException.class);
            when(error.getAuthErrorCode()).thenReturn(code);
            when(auth.verifyIdToken("synthetic-id-token", true)).thenThrow(error);
            assertThatThrownBy(() -> new FirebaseTokenVerifier(auth).verify("synthetic-id-token"))
                    .isInstanceOf(TokenVerifier.VerificationUnavailableException.class);
        }
    }
}
