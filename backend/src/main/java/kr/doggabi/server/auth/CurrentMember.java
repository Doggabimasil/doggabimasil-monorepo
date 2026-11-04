package kr.doggabi.server.auth;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 개인 기능 API의 컨트롤러 매개변수 {@code @CurrentMember Member member}에 붙인다.
 * 유효한 토큰 + 서버 회원 등록 + 삭제 대기 아님 + (이메일 가입자는) 메일 인증 완료일 때만 호출되고,
 * 아니면 AUTH_* 오류로 거절된다. 소유권은 이 member의 uid로만 판단한다.
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentMember {
}
