package kr.doggabi.server.visit;

import jakarta.validation.Valid;
import kr.doggabi.server.auth.CurrentMember;
import kr.doggabi.server.member.Member;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Records an authenticated user's actual narration playback start; it is not a location check. */
@RestController
@RequestMapping("/api/v1/narration-starts")
public class NarrationStartController {
    private final NarrationStartService service;

    public NarrationStartController(NarrationStartService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<NarrationStartResponse> record(@CurrentMember Member member,
                                                         @Valid @RequestBody NarrationStartRequest request) {
        NarrationStartService.Result result = service.record(member, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.response());
    }
}
