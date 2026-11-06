package kr.doggabi.server.common;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import static org.assertj.core.api.Assertions.assertThat;

class ApiExceptionHandlerTests {
    @Test
    void unexpectedErrorsNeverLogExceptionPayloadOrCause() {
        Logger logger = (Logger) LoggerFactory.getLogger(ApiExceptionHandler.class);
        ListAppender<ILoggingEvent> capture = new ListAppender<>();
        capture.start();
        logger.addAppender(capture);
        try {
            var response = new ApiExceptionHandler().handleUnexpected(
                    new IllegalStateException("SYNTHETIC_PRIVATE_INPUT"));
            assertThat(response.getStatusCode().value()).isEqualTo(500);
            assertThat(capture.list).hasSize(1);
            assertThat(capture.list.get(0).getFormattedMessage()).doesNotContain("SYNTHETIC_PRIVATE_INPUT");
            assertThat(capture.list.get(0).getThrowableProxy()).isNull();
        } finally {
            logger.detachAppender(capture);
            capture.stop();
        }
    }
}
