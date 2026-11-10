package kr.doggabi.server.common;

import org.springframework.http.HttpStatus;

/** 공통 오류 응답({code, message, retryable, retryAt})으로 바뀌는 업무 예외. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;
	private final boolean retryable;
	private final String retryAt;

	public ApiException(HttpStatus status, String code, String message) {
		this(status, code, message, false);
	}

	public ApiException(HttpStatus status, String code, String message, boolean retryable) {
		this(status, code, message, retryable, null);
	}

	/** @param retryAt 다시 시도할 수 있는 시각(ISO-8601 UTC). 정해진 시각이 없으면 null. */
	public ApiException(HttpStatus status, String code, String message, boolean retryable, String retryAt) {
		super(message);
		this.status = status;
		this.code = code;
		this.retryable = retryable;
		this.retryAt = retryAt;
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

	public String retryAt() {
		return retryAt;
	}
}
