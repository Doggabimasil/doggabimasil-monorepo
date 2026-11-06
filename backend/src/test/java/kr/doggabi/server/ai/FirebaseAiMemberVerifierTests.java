package kr.doggabi.server.ai;

import kr.doggabi.server.auth.TokenVerifier;
import kr.doggabi.server.auth.VerifiedToken;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FirebaseAiMemberVerifierTests {
    @Test void verifiedIdentityDoesNotRequireEmailOrMembershipProvider() {
        var adapter=new FirebaseAiMemberVerifier(token -> new VerifiedToken("verified-guest",null,false,null,null));
        var result=adapter.verify("opaque-token");
        assertThat(result.uid()).isEqualTo("verified-guest");
        assertThat(result.emailVerified()).isFalse();
    }
    @Test void invalidAndUnavailableRemainDifferentFailures() {
        var invalid=new FirebaseAiMemberVerifier(token->{throw new TokenVerifier.InvalidTokenException("rejected",null);});
        assertThat(invalid.verify("bad")).isNull();
        var unavailable=new FirebaseAiMemberVerifier(token->{throw new TokenVerifier.VerificationUnavailableException(null);});
        assertThatThrownBy(()->unavailable.verify("token")).isInstanceOf(AiMemberVerifier.VerificationUnavailable.class);
    }
}
