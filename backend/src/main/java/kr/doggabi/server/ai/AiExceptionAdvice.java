package kr.doggabi.server.ai;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.HttpMediaTypeNotSupportedException;

@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes=AiQuestionController.class)
class AiExceptionAdvice {
    record Failure(String requestId,AiTypes.Error error) {}
    @ExceptionHandler(kr.doggabi.server.common.ApiException.class)
    ResponseEntity<Failure> member(kr.doggabi.server.common.ApiException e) {
        return ResponseEntity.status(e.status()).body(new Failure(null,
                new AiTypes.Error(e.code(),e.getMessage(),e.retryable(),e.retryAt())));
    }
    @ExceptionHandler(AiException.class)
    ResponseEntity<Failure> ai(AiException e) {
        return ResponseEntity.status(e.http).body(new Failure(null,e.error()));
    }
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Failure> media() {return ResponseEntity.status(415).body(new Failure(null,new AiException(415,"AI_INVALID_QUESTION").error()));}
    @ExceptionHandler(Exception.class)
    ResponseEntity<Failure> unexpected(Exception ignored) {
        return ResponseEntity.internalServerError().body(new Failure(null,new AiException(500,"AI_PROVIDER_FAILED").error()));
    }
}
