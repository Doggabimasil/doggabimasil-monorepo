package kr.doggabi.server.deletion;
import java.time.Clock;
import java.time.Instant;
import kr.doggabi.server.auth.*;
import kr.doggabi.server.member.MemberRepository;
import kr.doggabi.server.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
@Service
public class DeletionService {
 private final DeletionRepository jobs;
 private final MemberRepository members;
 private final Clock clock;
 public DeletionService(DeletionRepository jobs,MemberRepository members,Clock clock) { this.jobs=jobs;this.members=members;this.clock=clock; }
 public record Receipt(String status,String requestedAt,String activeDeletionDueAt,String backupExpiryDueAt) {}
 public Receipt request(VerifiedToken token) {
  if(!token.isMembershipProvider()) throw AuthErrors.providerUnsupported();
  Instant now=clock.instant();long age=now.getEpochSecond()-token.authenticatedAt();
  if(token.authenticatedAt()<=0 || age < -30 || age>300) throw new ApiException(HttpStatus.UNAUTHORIZED,"AUTH_REAUTHENTICATION_REQUIRED","본인 확인을 다시 진행해 주세요.");
  DeletionRepository.Job job=jobs.find(token.uid());
  if(job==null) { members.findByUid(token.uid()).orElseThrow(AuthErrors::registrationRequired);job=jobs.request(token.uid(),now); }
  return new Receipt("accepted",job.requestedAt(),job.activeDeadline(),job.backupDeadline());
 }
 public kr.doggabi.server.member.Member cancel(VerifiedToken token) {
  if (!token.isMembershipProvider()) throw AuthErrors.providerUnsupported();
  Instant now = clock.instant();
  long age = now.getEpochSecond() - token.authenticatedAt();
  if (token.authenticatedAt() <= 0 || age < -30 || age > 300) {
   throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REAUTHENTICATION_REQUIRED",
       "다시 로그인한 뒤 삭제 요청을 취소해 주세요.");
  }
  DeletionRepository.Job job = jobs.find(token.uid());
  if (job != null && token.authenticatedAt() < Instant.parse(job.requestedAt()).getEpochSecond()) {
   throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REAUTHENTICATION_REQUIRED",
       "다시 로그인한 뒤 삭제 요청을 취소해 주세요.");
  }
  if (!jobs.cancel(token.uid(), now, token.authenticatedAt())) {
   if (jobs.find(token.uid()) == null) {
    throw new ApiException(HttpStatus.CONFLICT, "NO_PENDING_DELETION", "취소할 삭제 요청이 없어요.");
   }
   throw AuthErrors.accountDeleting();
  }
  var member = members.findByUid(token.uid()).orElseThrow(AuthErrors::registrationRequired);
  if (member.isDeletionPending()) throw AuthErrors.accountDeleting();
  return member;
 }
}
