package kr.doggabi.server.deletion;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController
public class DeletionWebConfiguration {
 private final Map<String,String> config;
 public DeletionWebConfiguration(@Value("${FIREBASE_WEB_API_KEY:}") String apiKey,
  @Value("${FIREBASE_WEB_AUTH_DOMAIN:}") String domain,@Value("${FIREBASE_WEB_PROJECT_ID:}") String projectId,
  @Value("${FIREBASE_WEB_APP_ID:}") String appId) {
  config=Map.of("apiKey",apiKey,"authDomain",domain,"projectId",projectId,"appId",appId);
 }
 @GetMapping("/account-deletion/config")
 public ResponseEntity<Map<String,String>> config() {
  return ResponseEntity.status(config.values().stream().anyMatch(String::isBlank)?HttpStatus.SERVICE_UNAVAILABLE:HttpStatus.OK)
   .cacheControl(CacheControl.noStore()).body(config);
 }
}
