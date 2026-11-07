package kr.doggabi.server.collection;

import jakarta.validation.Valid;
import kr.doggabi.server.auth.CurrentMember;
import kr.doggabi.server.collection.CollectionDtos.DetailResponse;
import kr.doggabi.server.collection.CollectionDtos.ListResponse;
import kr.doggabi.server.collection.CollectionDtos.SaveRequest;
import kr.doggabi.server.collection.CollectionDtos.SaveResponse;
import kr.doggabi.server.member.Member;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 도깨비 도감. 모든 요청은 회원 개인 기능이라 {@code @CurrentMember} 공통 인증 판정을 거친다
 * (토큰 · 등록 회원 · 삭제 대기 아님 · 이메일 인증 완료).
 */
@RestController
@RequestMapping("/api/v1/collection")
public class CollectionController {

	private final CollectionService service;

	public CollectionController(CollectionService service) {
		this.service = service;
	}

	/** 도깨비불 3칸과 모은 이야기. 0건이어도 200 + 빈 칸 3개 (실패를 0건으로 보여 주지 않게 오류와 구분). */
	@GetMapping
	public ListResponse list(@CurrentMember Member member) {
		return service.list(member);
	}

	/** 내가 모은 이야기 하나. 모으지 않았거나 남의 것이면 404 COLL_NOT_FOUND. */
	@GetMapping("/{storyId}")
	public DetailResponse detail(@CurrentMember Member member, @PathVariable String storyId) {
		return service.detail(member, storyId);
	}

	/** 이야기 저장. 새로 모으면 201 CREATED(획득 팝업), 이미 있으면 200 ALREADY_COLLECTED(팝업 없음). */
	@PostMapping("/saves")
	public ResponseEntity<SaveResponse> save(@CurrentMember Member member, @Valid @RequestBody SaveRequest request) {
		CollectionService.Saved saved = service.save(member, request);
		return ResponseEntity.status(saved.created() ? HttpStatus.CREATED : HttpStatus.OK).body(saved.response());
	}
}
