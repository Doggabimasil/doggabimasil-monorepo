package kr.doggabi.server.voice;

/** 인물 목소리로 읽을 문장. siteId로 인물(정릉 → 신덕왕후)을 고른다. */
public record SpeechRequest(String siteId, String text, String language) {
}
