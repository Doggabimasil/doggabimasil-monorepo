package kr.doggabi.server.deletion;
import kr.doggabi.server.auth.VerifiedToken;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
@RestController
public class DeletionController {
 private final DeletionService service;
 public DeletionController(DeletionService service) { this.service=service; }
 @PostMapping("/api/v1/members/me/deletion-requests") @ResponseStatus(HttpStatus.ACCEPTED)
 public DeletionService.Receipt request(VerifiedToken token) { return service.request(token); }
 @PostMapping("/api/v1/members/me/deletion-requests/cancel")
 public kr.doggabi.server.member.MemberResponse cancel(VerifiedToken token) {
  return kr.doggabi.server.member.MemberResponse.of(service.cancel(token), token);
 }
}
