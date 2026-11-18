package kr.doggabi.server.visit;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record NarrationStartRequest(
        @NotBlank @Size(max = 36) @Pattern(regexp = "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        String eventId,
        @NotBlank @Size(max = 40) String siteId,
        @NotBlank @Size(max = 120) String storyId) { }
