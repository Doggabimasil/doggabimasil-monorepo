package kr.doggabi.server.auth;

import jakarta.servlet.http.HttpServletRequest;
import kr.doggabi.server.member.Member;
import kr.doggabi.server.member.MemberRepository;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 공통 인증 판정. 컨트롤러 매개변수 형식으로 필요한 수준을 고른다.
 * <ul>
 *   <li>{@code VerifiedToken} — 유효한 Firebase ID 토큰만 필요 (회원 등록·내 정보 조회)</li>
 *   <li>{@code @CurrentMember Member} — 개인 기능: 등록 회원·삭제 대기 아님·메일 인증 완료</li>
 * </ul>
 * 비로그인도 쓰는 기능(AI 질문·신고)은 이 판정을 쓰지 않거나, 토큰이 있을 때만 {@link #optionalToken}으로 확인한다.
 */
@Component
public class AuthArgumentResolver implements HandlerMethodArgumentResolver {

	private static final String BEARER = "Bearer ";

	private final TokenVerifier tokenVerifier;
	private final MemberRepository members;

	public AuthArgumentResolver(TokenVerifier tokenVerifier, MemberRepository members) {
		this.tokenVerifier = tokenVerifier;
		this.members = members;
	}

	@Override
	public boolean supportsParameter(MethodParameter parameter) {
		return parameter.getParameterType() == VerifiedToken.class
				|| (parameter.getParameterType() == Member.class && parameter.hasParameterAnnotation(CurrentMember.class));
	}

	@Override
	public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
			NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
		HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
		VerifiedToken token = optionalToken(request);
		if (token == null) {
			throw AuthErrors.required();
		}
		if (parameter.getParameterType() == VerifiedToken.class) {
			return token;
		}
		return requireMember(token);
	}

	/** Authorization 헤더가 없으면 null, 있는데 믿을 수 없으면 AUTH_REQUIRED. */
	public VerifiedToken optionalToken(HttpServletRequest request) {
		String header = request == null ? null : request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header == null || header.isBlank()) {
			return null;
		}
		if (!header.startsWith(BEARER) || header.length() == BEARER.length()) {
			throw AuthErrors.required();
		}
		try {
			return tokenVerifier.verify(header.substring(BEARER.length()).trim());
		} catch (TokenVerifier.InvalidTokenException e) {
			throw AuthErrors.required();
		}
	}

	private Member requireMember(VerifiedToken token) {
		Member member = members.findByUid(token.uid()).orElseThrow(AuthErrors::registrationRequired);
		if (member.isDeletionPending()) {
			throw AuthErrors.accountDeleting();
		}
		if (token.isEmailProvider() && !token.emailVerified()) {
			throw AuthErrors.emailNotVerified();
		}
		return member;
	}
}
