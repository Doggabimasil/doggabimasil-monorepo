package kr.doggabi.server.ai;

import java.util.Map;

/** Fixed visitor messages in each storyteller's register (ai/src/doggabi_rag/_site_profile.py). */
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

    static AiSiteWording of(String site) {
        AiSiteWording wording = SITES.get(site);
        if (wording == null) throw new IllegalArgumentException("No storyteller wording for site");
        return wording;
    }
}
