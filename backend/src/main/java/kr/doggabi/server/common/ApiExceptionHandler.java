package kr.doggabi.server.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 모든 API 오류를 공통 형식으로 돌려준다. 요청 본문·토큰은 로그에 남기지 않는다. */
@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(ApiException.class)
	public ResponseEntity<ErrorResponse> handleApi(ApiException e) {
		return ResponseEntity.status(e.status())
				.body(new ErrorResponse(e.code(), e.getMessage(), e.retryable(), e.retryAt()));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	public ResponseEntity<ErrorResponse> handleInvalidRequest(Exception e) {
		return ResponseEntity.badRequest()
				.body(new ErrorResponse("REQUEST_INVALID", "요청 형식을 확인해 주세요.", false, null));
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
		// 없는 경로(404)·허용되지 않는 메서드(405) 등 Spring이 상태 코드를 정한 오류는 그 상태를 유지한다.
		if (e instanceof org.springframework.web.ErrorResponse standard) {
			return ResponseEntity.status(standard.getStatusCode())
					.body(new ErrorResponse("REQUEST_FAILED", "요청을 처리할 수 없어요.", false, null));
		}
		// 원인 예외·SQL·SDK 메시지에는 입력/인증 값이 섞일 수 있으므로 출력하지 않는다.
		log.error("Unhandled API error type: {}", e.getClass().getName());
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
				.body(new ErrorResponse("SERVER_ERROR", "잠시 후 다시 시도해 주세요.", true, null));
	}
}
