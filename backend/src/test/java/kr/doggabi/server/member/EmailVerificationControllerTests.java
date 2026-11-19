package kr.doggabi.server.member;

import kr.doggabi.server.auth.VerifiedToken;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmailVerificationControllerTests {
    @Test
    void sendsOnlyToTokenEmailAndGuardsRetryAndGuessLimits() {
        SingleConnectionDataSource database = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        try {
            JdbcTemplate jdbc = new JdbcTemplate(database);
            jdbc.execute("CREATE TABLE users (uid TEXT PRIMARY KEY)");
            jdbc.update("INSERT INTO users VALUES ('test-user')");
            new ResourceDatabasePopulator(new ClassPathResource("db/migration/V15__email_verification_codes.sql"))
                    .execute(database);

            var token = new VerifiedToken("test-user", "preview@example.com", false, VerifiedToken.PROVIDER_EMAIL, "");
            var member = mock(Member.class);
            var members = mock(MemberRepository.class);
            when(members.findByUid(token.uid())).thenReturn(Optional.of(member));
            var sender = mock(GmailVerificationMailer.class);
            when(sender.configured()).thenReturn(true);
            var controller = new EmailVerificationController(jdbc, members, sender,
                    "noreply@example.com", "test-key-for-isolated-unit-test-only");

            assertEquals(204, controller.send(token).getStatusCode().value());
            var mail = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(sender).send(mail.capture());
            assertArrayEquals(new String[]{token.email()}, mail.getValue().getTo());
            var digits = Pattern.compile("[0-9]{6}").matcher(mail.getValue().getText());
            assertTrue(digits.find());
            String actual = digits.group();
            String wrong = "000000".equals(actual) ? "000001" : "000000";
            assertEquals(32, jdbc.queryForObject("SELECT length(digest) FROM email_verification_codes", Integer.class));

            assertEquals(429, assertThrows(ResponseStatusException.class,
                    () -> controller.send(token)).getStatusCode().value());
            for (int attempt = 0; attempt < 5; attempt++) {
                assertEquals(400, assertThrows(ResponseStatusException.class,
                        () -> controller.confirm(token, new EmailVerificationController.Code(wrong)))
                        .getStatusCode().value());
            }
            assertEquals(400, assertThrows(ResponseStatusException.class,
                    () -> controller.confirm(token, new EmailVerificationController.Code(actual)))
                    .getStatusCode().value());
            assertEquals(0, jdbc.queryForObject("SELECT attempts_left FROM email_verification_codes", Integer.class));
        } finally {
            database.destroy();
        }
    }
}
