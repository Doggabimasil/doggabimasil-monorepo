package kr.doggabi.server.ai;

import java.util.Map;

/** Fixed visitor messages in each storyteller's register (ai/src/doggabi_rag/_site_profile.py, _lang_voice.py). */
record AiSiteWording(String refused, String clarification, String unavailable) {
    private static final Map<String, AiSiteWording> SITES = Map.of(
            "JEONGNEUNG", new AiSiteWording("그 청은 안전상 답하여 드릴 수 없사옵니다.",
                    "어느 인물이나 어떤 일을 이르는 것인지 조금 더 자세히 말해 주시오.",
                    "제공된 검수 자료로는 이 부분을 확인할 수 없사옵니다."),
            "UIREUNG", new AiSiteWording("그 청은 안전상 답할 수 없소.",
                    "어느 인물이나 어떤 일을 이르는 것인지 조금 더 자세히 말해 주시오.",
                    "제공된 검수 자료로는 이 부분을 확인할 수 없소."),
            "SIMWOOJANG", new AiSiteWording("그 요청에는 안전상 답할 수 없습니다.",
                    "어느 인물이나 어떤 일을 말하는지 조금 더 자세히 알려 주십시오.",
                    "제공된 검수 자료로는 이 부분을 확인할 수 없습니다."));
    private static final Map<String, AiSiteWording> ENGLISH = Map.of(
            "JEONGNEUNG", new AiSiteWording("For the sake of safety, I cannot answer that request.",
                    "Could you tell me a little more about which person or which matter you mean?",
                    "I am afraid I cannot confirm that part."),
            "UIREUNG", new AiSiteWording("For the sake of safety, I cannot answer that request.",
                    "Tell me a little more about which person or which matter you mean.",
                    "I cannot confirm that part."),
            "SIMWOOJANG", new AiSiteWording("For reasons of safety, I cannot answer that request.",
                    "Please tell me a little more about which person or which matter you mean.",
                    "I cannot confirm that part."));
    private static final Map<String, AiSiteWording> CHINESE = Map.of(
            "JEONGNEUNG", new AiSiteWording("为安全起见，这个请求我不能回答。",
                    "您说的是哪一位、哪一件事，还请再说得详细些。",
                    "这一部分，我眼下无从确认。"),
            "UIREUNG", new AiSiteWording("为安全起见，这个请求我不能回答。",
                    "你说的是哪一位、哪一件事，再说得详细些吧。",
                    "这一部分，我眼下无从确认。"),
            "SIMWOOJANG", new AiSiteWording("为安全起见，这个请求我不能回答。",
                    "你说的是哪一位、哪一件事，请再说得详细一些。",
                    "这一部分，我眼下无法确认。"));

    static AiSiteWording of(String site) {
        return of(site, "ko");
    }

    static AiSiteWording of(String site, String language) {
        AiSiteWording wording = switch (language) {
            case "ko" -> SITES.get(site);
            case "en" -> ENGLISH.get(site);
            case "zh-CN" -> CHINESE.get(site);
            default -> null;
        };
        if (wording == null) throw new IllegalArgumentException("No storyteller wording for site");
        return wording;
    }
}
