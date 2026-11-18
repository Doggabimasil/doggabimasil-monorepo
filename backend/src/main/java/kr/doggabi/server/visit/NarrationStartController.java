package kr.doggabi.server.visit;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 해설 시작 횟수(장소·이야기·날짜별 합계). 해설은 기기에서 현장을 확인한 뒤에만 시작되므로,
 * 회원과 묶어 저장하면 "누가 언제 어디에 있었는지"가 되어 개인위치정보가 된다. 그래서 인증 없이 받고 누구인지 남기지 않는다.
 */
@RestController
@RequestMapping("/api/v1/narration-starts")
public class NarrationStartController {
    private final NarrationStartService service;

    public NarrationStartController(NarrationStartService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<Void> record(@Valid @RequestBody NarrationStartRequest request) {
        service.record(request);
        return ResponseEntity.noContent().build();
    }
}
