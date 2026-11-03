package kr.doggabi.server.common;

import org.springframework.http.HttpStatus;

/** 공통 오류 응답({code, message, retryable, retryAt})으로 바뀌는 업무 예외. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;
	private final boolean retryable;

	public ApiException(HttpStatus status, String code, String message) {
		this(status, code, message, false);
	}

	public ApiException(HttpStatus status, String code, String message, boolean retryable) {
		super(message);
		this.status = status;
		this.code = code;
		this.retryable = retryable;
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

	public boolean retryable() {
		return retryable;
	}
}
