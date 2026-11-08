package kr.doggabi.server.deletion;
import java.time.Clock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component
public class DeletionWorker {
 private final DeletionRepository jobs;private final IdentityDeletion identity;private final Clock clock;
 public DeletionWorker(DeletionRepository jobs,IdentityDeletion identity,Clock clock) {this.jobs=jobs;this.identity=identity;this.clock=clock;}
 @Scheduled(fixedDelayString="${doggabi.deletion.interval-ms:60000}",initialDelayString="${doggabi.deletion.initial-delay-ms:60000}")
 public void run() {
  jobs.expireCompleted(clock.instant());
  for (String uid : jobs.due(clock.instant())) {
   if (!jobs.beginAttempt(uid, clock.instant())) continue;
   try {
    identity.delete(uid);
    jobs.complete(uid, clock.instant());
   } catch (Exception e) {
    org.slf4j.LoggerFactory.getLogger(DeletionWorker.class)
        .warn("Account deletion will be retried: {}", e.getClass().getSimpleName());
   }
  }
 }
}
