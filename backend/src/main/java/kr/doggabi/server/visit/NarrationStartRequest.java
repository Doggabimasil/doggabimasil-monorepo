package kr.doggabi.server.visit;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 어떤 이야기의 해설이 시작됐는지만 담는다. 회원·기기·위치·시각은 받지 않는다(옛 앱의 eventId는 무시). */
public record NarrationStartRequest(
        @NotBlank @Size(max = 40) String siteId,
        @NotBlank @Size(max = 120) String storyId) { }
