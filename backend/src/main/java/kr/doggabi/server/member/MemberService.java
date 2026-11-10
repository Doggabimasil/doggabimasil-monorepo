package kr.doggabi.server.member;

import kr.doggabi.server.auth.AuthErrors;
import kr.doggabi.server.auth.VerifiedToken;
import kr.doggabi.server.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 회원 등록·조회 (AUTH01 · D06). 앱 가입 화면과 같은 조건을 서버에서 다시 검사한다:
 * 필수 동의 3개, 선택 동의 2개, 닉네임 1~12자, 현재 약관 버전.
 */
@Service
public class MemberService {

	static final int NICKNAME_MAX = 12;
	static final String DEFAULT_NICKNAME = "마실친구";

	private final MemberRepository members;
	private final String termsVersion;

	public MemberService(MemberRepository members, @Value("${doggabi.terms.version}") String termsVersion) {
		this.members = members;
		this.termsVersion = termsVersion;
	}

	public record Registration(Member member, boolean created) {
	}

	/**
	 * 이메일 가입자는 메일 인증 전에도 등록한다(가입 직후 동의를 남기기 위해). 개인 기능은 인증 후에만 열린다.
	 * 같은 UID로 다시 요청하면 기존 회원을 그대로 돌려주고 동의·닉네임을 바꾸지 않는다.
	 */
	public Registration register(VerifiedToken token, MemberRegistrationRequest request) {
		if (members.hasDeletionRequest(token.uid())) throw AuthErrors.accountDeleting();
		if (!token.isMembershipProvider()) {
			throw AuthErrors.providerUnsupported();
		}
		Member existing = members.findByUid(token.uid()).orElse(null);
		if (existing != null) {
			return new Registration(checkUsable(existing), false);
		}

		if (!isTrue(request.ageConfirmed()) || !isTrue(request.serviceTermsAgreed()) || !isTrue(request.privacyAgreed())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "MEMBER_CONSENT_REQUIRED", "필수 동의 3개에 모두 동의해 주세요.");
		}
		if (!termsVersion.equals(request.termsVersion())) {
			throw new ApiException(HttpStatus.CONFLICT, "MEMBER_TERMS_OUTDATED", "약관이 바뀌었어요. 앱을 업데이트한 뒤 다시 동의해 주세요.");
		}
		String nickname = nickname(token, request.nickname());
		String agreedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();

		boolean created = members.insertIfAbsent(token.uid(), nickname, token.provider(), termsVersion, agreedAt,
				isTrue(request.locationAgreed()), isTrue(request.notificationAgreed()));
		Member member = members.findByUid(token.uid()).orElseThrow();
		return new Registration(checkUsable(member), created);
	}

	/** 내 회원 정보. 미등록이면 AUTH_REGISTRATION_REQUIRED로 앱이 동의 화면을 띄운다. 메일 미인증이어도 조회는 된다. */
	public Member me(VerifiedToken token) {
		if (members.hasDeletionRequest(token.uid())) throw AuthErrors.accountDeleting();
		if (!token.isMembershipProvider()) {
			throw AuthErrors.providerUnsupported();
		}
		return checkUsable(members.findByUid(token.uid()).orElseThrow(AuthErrors::registrationRequired));
	}

	private static Member checkUsable(Member member) {
		if (member.isDeletionPending()) {
			throw AuthErrors.accountDeleting();
		}
		return member;
	}

	/** 직접 입력한 닉네임은 1~12자. Google 가입에서 비워 두면 Google 계정 이름(12자까지), 그것도 없으면 기본 닉네임. */
	private static String nickname(VerifiedToken token, String requested) {
		String trimmed = requested == null ? "" : requested.strip();
		if (!trimmed.isEmpty()) {
			int length = trimmed.codePointCount(0, trimmed.length());
			if (length > NICKNAME_MAX) {
				throw invalidNickname();
			}
			return trimmed;
		}
		if (!VerifiedToken.PROVIDER_GOOGLE.equals(token.provider())) {
			throw invalidNickname();
		}
		String name = token.name() == null ? "" : token.name().strip();
		if (name.isEmpty()) {
			return DEFAULT_NICKNAME;
		}
		int length = name.codePointCount(0, name.length());
		return length <= NICKNAME_MAX ? name : name.substring(0, name.offsetByCodePoints(0, NICKNAME_MAX));
	}

	private static ApiException invalidNickname() {
		return new ApiException(HttpStatus.BAD_REQUEST, "MEMBER_NICKNAME_INVALID", "닉네임은 1~12자로 입력해 주세요.");
	}

	private static boolean isTrue(Boolean value) {
		return Boolean.TRUE.equals(value);
	}
}
