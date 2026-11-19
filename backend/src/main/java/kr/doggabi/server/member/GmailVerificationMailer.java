package kr.doggabi.server.member;

import com.google.auth.oauth2.UserCredentials;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Properties;

@Component
public class GmailVerificationMailer {
    private static final URI SEND = URI.create("https://gmail.googleapis.com/gmail/v1/users/me/messages/send");
    private final UserCredentials credentials;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build();

    public GmailVerificationMailer(@Value("${GMAIL_OAUTH_CLIENT_ID:}") String clientId,
            @Value("${GMAIL_OAUTH_CLIENT_SECRET:}") String clientSecret,
            @Value("${GMAIL_OAUTH_REFRESH_TOKEN:}") String refreshToken) {
        credentials = clientId.isBlank() || clientSecret.isBlank() || refreshToken.isBlank() ? null
                : UserCredentials.newBuilder().setClientId(clientId.strip())
                        .setClientSecret(clientSecret.strip()).setRefreshToken(refreshToken.strip()).build();
    }

    public boolean configured() {
        return credentials != null;
    }

    public void send(SimpleMailMessage message) {
        try {
            String payload = encode(message);
            credentials.refreshIfExpired();
            HttpRequest request = HttpRequest.newBuilder(SEND).timeout(Duration.ofSeconds(6))
                    .header("Authorization", "Bearer " + credentials.getAccessToken().getTokenValue())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"raw\":\"" + payload + "\"}")).build();
            HttpResponse<Void> result = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (result.statusCode() != 200) {
                throw new MailSendException("Gmail verification send failed");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MailSendException("Gmail verification send interrupted");
        } catch (IOException | MessagingException e) {
            throw new MailSendException("Gmail verification send failed");
        }
    }

    static String encode(SimpleMailMessage source) throws MessagingException, IOException {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        message.setFrom(new InternetAddress(source.getFrom(), true));
        message.setRecipient(Message.RecipientType.TO, new InternetAddress(source.getTo()[0], true));
        message.setSubject(source.getSubject(), StandardCharsets.UTF_8.name());
        message.setText(source.getText(), StandardCharsets.UTF_8.name());
        message.saveChanges();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        message.writeTo(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
    }
}
