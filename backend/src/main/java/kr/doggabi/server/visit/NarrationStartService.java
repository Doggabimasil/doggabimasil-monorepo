package kr.doggabi.server.visit;

import kr.doggabi.server.common.ApiException;
import kr.doggabi.server.member.Member;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
final class NarrationStartService {
    record Result(NarrationStartResponse response, boolean created) { }

    private final NarrationStartRepository visits;

    NarrationStartService(NarrationStartRepository visits) { this.visits = visits; }

    @Transactional
    Result record(Member member, NarrationStartRequest request) {
        if (!visits.siteExists(request.siteId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NARRATION_SITE_NOT_FOUND", "장소를 찾을 수 없어요.");
        }
        if (!visits.storyBelongsToSite(request.siteId(), request.storyId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NARRATION_STORY_NOT_FOUND", "장소의 이야기를 찾을 수 없어요.");
        }

        boolean created = visits.insert(member.uid(), request);
        NarrationStartRepository.Visit saved = visits.find(member.uid(), request.eventId());
        if (saved == null) throw new IllegalStateException("Narration start insert was not visible");
        if (!saved.siteId().equals(request.siteId()) || !saved.storyId().equals(request.storyId())) {
            throw new ApiException(HttpStatus.CONFLICT, "NARRATION_START_ID_REUSED", "이미 사용한 기록 ID예요.");
        }
        return new Result(new NarrationStartResponse(saved.id(), saved.siteId(), saved.storyId(), saved.startedAt()), created);
    }
}
