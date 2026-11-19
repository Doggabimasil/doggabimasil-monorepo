package kr.doggabi.server.member;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import kr.doggabi.server.auth.VerifiedToken;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/members/me/email-verification")
public class EmailVerificationController {
    private static final int TTL_SECONDS = 600;
    private static final int COOLDOWN_SECONDS = 60;
    private final JdbcTemplate jdbc;
    private final MemberRepository members;
    private final GmailVerificationMailer mail;
    private final String from;
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    public EmailVerificationController(JdbcTemplate jdbc, MemberRepository members, GmailVerificationMailer mail,
            @Value("${EMAIL_VERIFICATION_FROM:}") String from,
            @Value("${EMAIL_VERIFICATION_HMAC_KEY:}") String key) {
        this.jdbc = jdbc;
        this.members = members;
        this.mail = mail;
        this.from = from.trim();
        this.key = key.getBytes(StandardCharsets.UTF_8);
    }

    @GetMapping("/availability")
    public ResponseEntity<Void> availability(VerifiedToken token) {
        requireAvailable(token);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/send")
    public ResponseEntity<Void> send(VerifiedToken token) {
        requireAvailable(token);
        long now = Instant.now().getEpochSecond();
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        byte[] digest = digest(token, now, code);
        int updated = jdbc.update("""
                INSERT INTO email_verification_codes(uid, digest, issued_at, attempts_left)
                SELECT ?, ?, ?, 5 WHERE (
                    SELECT count(*) FROM email_verification_codes WHERE issued_at > ?
                ) < 30
                ON CONFLICT(uid) DO UPDATE SET digest=excluded.digest, issued_at=excluded.issued_at,
                    attempts_left=excluded.attempts_left
                WHERE email_verification_codes.issued_at <= ?
                """, token.uid(), digest, now, now - COOLDOWN_SECONDS, now - COOLDOWN_SECONDS);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(token.email());
        message.setSubject("[도깨비마실] 이메일 인증번호");
        message.setText("인증번호는 " + code + "입니다. 10분 안에 앱에 입력해 주세요.");
        try {
            mail.send(message);
        } catch (MailException e) {
            jdbc.update("UPDATE email_verification_codes SET attempts_left=0 WHERE uid=? AND digest=?",
                    token.uid(), digest);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/confirm")
    public ResponseEntity<Confirmation> confirm(VerifiedToken token, @RequestBody Code request) {
        requireAvailable(token);
        String code = request.code();
        if (code == null || !code.matches("[0-9]{6}")) throw invalidCode();
        long cutoff = Instant.now().getEpochSecond() - TTL_SECONDS;
        var challenges = jdbc.query("""
                SELECT digest, issued_at FROM email_verification_codes
                WHERE uid=? AND issued_at>? AND attempts_left>0
                """, (row, n) -> new Challenge(row.getBytes(1), row.getLong(2)), token.uid(), cutoff);
        if (challenges.isEmpty()) throw invalidCode();
        Challenge current = challenges.get(0);
        boolean correct = MessageDigest.isEqual(current.digest(), digest(token, current.issuedAt(), code));
        int updated = jdbc.update("""
                UPDATE email_verification_codes
                SET attempts_left=CASE WHEN ? THEN 0 ELSE attempts_left - 1 END
                WHERE uid=? AND digest=? AND issued_at>? AND attempts_left>0
                """, correct, token.uid(), current.digest(), cutoff);
        if (updated != 1 || !correct) throw invalidCode();

        try {
            // Use Firebase's action token so receipt proves ownership of the specific address.
            FirebaseAuth firebase = FirebaseAuth.getInstance();
            if (!token.email().equals(firebase.getUser(token.uid()).getEmail())) throw invalidCode();
            String link = firebase.generateEmailVerificationLink(token.email());
            String action = UriComponentsBuilder.fromUriString(link).build().getQueryParams().getFirst("oobCode");
            if (action == null || action.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Confirmation(action));
        } catch (FirebaseAuthException | IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private void requireAvailable(VerifiedToken token) {
        if (!mail.configured() || from.isEmpty() || key.length < 32) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED);
        }
        if (!token.isEmailProvider() || token.emailVerified() || token.email() == null || token.email().isBlank()
                || members.hasDeletionRequest(token.uid())
                || members.findByUid(token.uid()).filter(member -> !member.isDeletionPending()).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private byte[] digest(VerifiedToken token, long issuedAt, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal((token.uid() + "\n" + token.email() + "\n" + issuedAt + "\n" + code)
                    .getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Email verification HMAC unavailable", e);
        }
    }

    private static ResponseStatusException invalidCode() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    record Code(String code) {}
    record Confirmation(String actionCode) {}
    private record Challenge(byte[] digest, long issuedAt) {}
}
