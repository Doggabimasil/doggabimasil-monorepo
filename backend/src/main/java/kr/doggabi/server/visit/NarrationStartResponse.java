package kr.doggabi.server.visit;

public record NarrationStartResponse(long visitId, String siteId, String storyId, String startedAt) { }
