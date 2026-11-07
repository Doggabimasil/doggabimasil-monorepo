package kr.doggabi.server.auth;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import com.google.firebase.auth.AuthErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Firebase Admin SDK로 ID 토큰을 검증한다. 서비스 계정 키는 서버 시작 시 읽으므로 경로가 틀리면 바로 실패한다.
 * Firebase 토큰 폐기·계정 정지와 서비스의 삭제 대기 상태를 각각 확인한다.
 */
@Component
@Profile("!ai-demo")
public class FirebaseTokenVerifier implements TokenVerifier {

	private final FirebaseAuth auth;

	@Autowired
	public FirebaseTokenVerifier(@Value("${doggabi.firebase.credentials}") String credentialsPath) {
		FirebaseApp app;
		try (InputStream in = Files.newInputStream(Path.of(credentialsPath))) {
			FirebaseOptions options = FirebaseOptions.builder()
					.setCredentials(GoogleCredentials.fromStream(in))
					.build();
			app = FirebaseApp.getApps().isEmpty() ? FirebaseApp.initializeApp(options) : FirebaseApp.getInstance();
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot read Firebase credentials: " + credentialsPath, e);
		}
		this.auth = FirebaseAuth.getInstance(app);
	}

	/** SDK 경계 단위 테스트용. 실제 키·계정·네트워크를 사용하지 않는다. */
	FirebaseTokenVerifier(FirebaseAuth auth) {
		this.auth = auth;
	}

	@Override
	public VerifiedToken verify(String idToken) {
		try {
			FirebaseToken token = auth.verifyIdToken(idToken, true);
			return new VerifiedToken(token.getUid(), token.getEmail(), token.isEmailVerified(),
					provider(token.getClaims()), token.getName(), token.getClaims().get("auth_time") instanceof Number time ? time.longValue() : 0);
		} catch (FirebaseAuthException e) {
			AuthErrorCode code = e.getAuthErrorCode();
			if (code == AuthErrorCode.INVALID_ID_TOKEN || code == AuthErrorCode.EXPIRED_ID_TOKEN
					|| code == AuthErrorCode.REVOKED_ID_TOKEN || code == AuthErrorCode.USER_DISABLED
					|| code == AuthErrorCode.USER_NOT_FOUND || code == AuthErrorCode.TENANT_ID_MISMATCH) {
				throw new InvalidTokenException("Firebase ID token rejected", e);
			}
			throw new VerificationUnavailableException(e);
		} catch (IllegalArgumentException e) {
			throw new InvalidTokenException("Firebase ID token rejected", e);
		}
	}

	/** firebase.sign_in_provider 클레임: google.com → google, password → email. */
	private static String provider(Map<String, Object> claims) {
		if (claims.get("firebase") instanceof Map<?, ?> firebase) {
			Object signIn = firebase.get("sign_in_provider");
			if ("google.com".equals(signIn)) {
				return VerifiedToken.PROVIDER_GOOGLE;
			}
			if ("password".equals(signIn)) {
				return VerifiedToken.PROVIDER_EMAIL;
			}
		}
		return null;
	}
}
