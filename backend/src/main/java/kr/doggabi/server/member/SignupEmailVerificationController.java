package kr.doggabi.server.member;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import kr.doggabi.server.auth.VerifiedToken;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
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
import java.util.Base64;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/signup/email-verification")
public class SignupEmailVerificationController {
    private static final int CODE_TTL = 600;
    private static final int RESEND_SECONDS = 180;
    private static final int PROOF_TTL = 1800;
    private static final int DAY_SECONDS = 86_400;
    private static final int MAX_PER_MINUTE = 10;
    private static final int MAX_PER_DAY = 150;
    private final JdbcTemplate jdbc;
    private final GmailVerificationMailer mail;
    private final String from;
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    public SignupEmailVerificationController(JdbcTemplate jdbc, GmailVerificationMailer mail,
            @Value("${EMAIL_VERIFICATION_FROM:}") String from,
            @Value("${EMAIL_VERIFICATION_HMAC_KEY:}") String key) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.from = from.trim();
        this.key = key.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/send")
    public ResponseEntity<Sent> send(@RequestBody Address request) {
        if (!mail.configured() || from.isEmpty() || key.length < 32) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        String email = normalize(request.email());
        byte[] addressKey = digest("address", email);
        long now = time();
        String id = randomToken();
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        jdbc.update("DELETE FROM signup_email_challenges WHERE issued_at <= ?", now - DAY_SECONDS);
        int inserted = jdbc.update("""
                INSERT INTO signup_email_challenges(id, address_key, code_digest, issued_at, attempts_left)
                SELECT ?, ?, ?, ?, 5
                WHERE NOT EXISTS (
                    SELECT 1 FROM signup_email_challenges WHERE address_key=? AND issued_at>?
                )
                AND (SELECT COUNT(*) FROM signup_email_challenges WHERE issued_at>?) < ?
                AND (SELECT COUNT(*) FROM signup_email_challenges WHERE issued_at>?) < ?
                """, id, addressKey, digest("code", id, code), now, addressKey, now - RESEND_SECONDS,
                now - 60, MAX_PER_MINUTE, now - DAY_SECONDS, MAX_PER_DAY);
        if (inserted != 1) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(request.email().strip());
        message.setSubject("[도깨비마실] 가입 이메일 인증번호");
        message.setText("인증번호는 " + code + "입니다. 발송 후 10분 안에 앱에 입력해 주세요.");
        try {
            mail.send(message);
        } catch (MailException e) {
            // Keep the quota reservation and invalidate the code when delivery fails.
            jdbc.update("UPDATE signup_email_challenges SET attempts_left=0 WHERE id=?", id);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        jdbc.update("""
                UPDATE signup_email_challenges SET attempts_left=0
                WHERE address_key=? AND issued_at<? AND attempts_left>0
                """, addressKey, now);
        long elapsed = time() - now;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Sent(id, Math.max(0, CODE_TTL - elapsed), Math.max(0, RESEND_SECONDS - elapsed)));
    }

    @PostMapping("/confirm")
    public ResponseEntity<Confirmed> confirm(@RequestBody Code request) {
        if (!validToken(request.challengeId()) || request.code() == null || !request.code().matches("[0-9]{6}")) {
            throw invalid();
        }
        long now = time();
        var rows = jdbc.query("""
                SELECT code_digest FROM signup_email_challenges
                WHERE id=? AND issued_at>? AND attempts_left>0
                """, (rs, i) -> rs.getBytes(1), request.challengeId(), now - CODE_TTL);
        if (rows.isEmpty()) throw invalid();
        boolean correct = MessageDigest.isEqual(rows.get(0), digest("code", request.challengeId(), request.code()));
        String proof = correct ? randomToken() : null;
        int changed = jdbc.update("""
                UPDATE signup_email_challenges
                SET attempts_left=CASE WHEN ? THEN 0 ELSE attempts_left-1 END, proof_digest=?, verified_at=?
                WHERE id=? AND issued_at>? AND attempts_left>0
                """, correct, correct ? digest("proof", proof) : null, correct ? now : null,
                request.challengeId(), now - CODE_TTL);
        if (changed != 1 || !correct) throw invalid();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Confirmed(proof, PROOF_TTL));
    }

    @PostMapping("/claim")
    public ResponseEntity<Claimed> claim(VerifiedToken token, @RequestBody Proof request) {
        if (!token.isEmailProvider() || !validToken(request.challengeId()) || !validToken(request.proof())) throw invalid();
        int changed = jdbc.update("""
                UPDATE signup_email_challenges SET claimed_uid=?
                WHERE id=? AND address_key=? AND proof_digest=? AND verified_at>?
                AND (claimed_uid IS NULL OR claimed_uid=?)
                """, token.uid(), request.challengeId(), digest("address", normalize(token.email())),
                digest("proof", request.proof()), time() - PROOF_TTL, token.uid());
        if (changed != 1) throw invalid();
        try {
            FirebaseAuth firebase = FirebaseAuth.getInstance();
            var user = firebase.getUser(token.uid());
            if (!normalize(token.email()).equals(normalize(user.getEmail()))) throw invalid();
            if (user.isEmailVerified()) return ResponseEntity.noContent().build();
            String link = firebase.generateEmailVerificationLink(user.getEmail());
            String action = UriComponentsBuilder.fromUriString(link).build().getQueryParams().getFirst("oobCode");
            if (action == null || action.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Claimed(action));
        } catch (FirebaseAuthException | IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private static String normalize(String value) {
        if (value == null) throw invalid();
        String email = value.strip();
        if (email.length() > 254 || !email.matches("[^\\s@<>(),;:\\x22]+@[A-Za-z0-9.-]+\\.[A-Za-z0-9-]+")) throw invalid();
        try {
            new InternetAddress(email, true).validate();
        } catch (AddressException e) {
            throw invalid();
        }
        return email.toLowerCase(Locale.ROOT);
    }

    private byte[] digest(String... parts) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Signup email HMAC unavailable", e);
        }
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static long time() {
        return Instant.now().getEpochSecond();
    }

    private static boolean validToken(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{43}");
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    record Address(String email) {}
    record Code(String challengeId, String code) {}
    record Proof(String challengeId, String proof) {}
    record Sent(String challengeId, long expiresIn, long resendIn) {}
    record Confirmed(String proof, int expiresIn) {}
    record Claimed(String actionCode) {}
}
