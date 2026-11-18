package kr.doggabi.server.visit;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import kr.doggabi.server.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
class NarrationStartService {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final NarrationStartRepository counts;
    private final Clock clock;

    NarrationStartService(NarrationStartRepository counts, Clock clock) { this.counts = counts; this.clock = clock; }

    void record(NarrationStartRequest request) {
        if (!counts.storyBelongsToSite(request.siteId(), request.storyId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NARRATION_STORY_NOT_FOUND", "장소의 이야기를 찾을 수 없어요.");
        }
        counts.increment(request.siteId(), request.storyId(), LocalDate.now(clock.withZone(KST)).toString());
    }
}
