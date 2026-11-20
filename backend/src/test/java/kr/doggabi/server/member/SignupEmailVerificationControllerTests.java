package kr.doggabi.server.member;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.web.server.ResponseStatusException;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SignupEmailVerificationControllerTests {
    @Test
    void confirmsOnlyOnceAndAllowsResendBeforeTheCodeExpires() {
        var data = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        try {
            var jdbc = new JdbcTemplate(data);
            new ResourceDatabasePopulator(new ClassPathResource("db/migration/V16__signup_email_challenges.sql"))
                    .execute(data);
            var mailer = mock(GmailVerificationMailer.class);
            when(mailer.configured()).thenReturn(true);
            var controller = new SignupEmailVerificationController(jdbc, mailer,
                    "noreply@example.com", "test-key-for-isolated-unit-test-only");
            var address = new SignupEmailVerificationController.Address("Preview@example.ac.kr");

            var sent = controller.send(address).getBody();
            assertNotNull(sent);
            assertTrue(sent.expiresIn() >= 595 && sent.expiresIn() <= 600);
            assertTrue(sent.resendIn() >= 175 && sent.resendIn() <= 180);
            var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(mailer).send(message.capture());
            assertArrayEquals(new String[]{address.email()}, message.getValue().getTo());
            var digits = Pattern.compile("[0-9]{6}").matcher(message.getValue().getText());
            assertTrue(digits.find());
            String code = digits.group();

            assertEquals(429, assertThrows(ResponseStatusException.class, () -> controller.send(
                    new SignupEmailVerificationController.Address("preview@example.ac.kr"))).getStatusCode().value());
            String wrong = "000000".equals(code) ? "000001" : "000000";
            assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.confirm(
                    new SignupEmailVerificationController.Code(sent.challengeId(), wrong))).getStatusCode().value());
            var confirmed = controller.confirm(new SignupEmailVerificationController.Code(sent.challengeId(), code)).getBody();
            assertNotNull(confirmed);
            assertEquals(43, confirmed.proof().length());
            assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.confirm(
                    new SignupEmailVerificationController.Code(sent.challengeId(), code))).getStatusCode().value());

            jdbc.update("UPDATE signup_email_challenges SET issued_at=issued_at-181, attempts_left=5");
            var replacement = controller.send(address).getBody();
            assertNotNull(replacement);
            assertNotEquals(sent.challengeId(), replacement.challengeId());
            assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.confirm(
                    new SignupEmailVerificationController.Code(sent.challengeId(), code))).getStatusCode().value());
        } finally {
            data.destroy();
        }
    }
}
