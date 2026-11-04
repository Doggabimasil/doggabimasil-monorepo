package kr.doggabi.server.ai;

import tools.jackson.databind.json.JsonMapper;

/** Synthetic local UI fixtures; never enabled by the ordinary local or deployment profiles. */
final class FixtureRagGateway implements RagGateway {
    private final JsonMapper mapper;
    FixtureRagGateway(JsonMapper mapper) {this.mapper=mapper;}
    public boolean ready() {return true;}
    public Execution execute(Input in) {
        String status=switch(in.question()) {
            case "fixture:abstain" -> "INSUFFICIENT_EVIDENCE";
            case "fixture:refused" -> "REFUSED";
            case "fixture:clarify" -> "NEEDS_CLARIFICATION";
            case "fixture:partial" -> "PARTIAL";
            default -> "ANSWERED";
        };
        if(in.question().equals("fixture:timeout")) throw new AiException(504,"AI_TIMEOUT");
        var answer=mapper.createObjectNode().put("status",status).put("contentVersion","synthetic-fixture-v1");
        answer.putArray("retrievedChunkIds").add("fixture-chunk-1");
        var sentences=answer.putArray("sentences");
        if(status.equals("ANSWERED") || status.equals("PARTIAL")) {
            var fact=sentences.addObject().put("kind","fact").put("text","연동 확인용 합성 답변이옵니다.");
            fact.putArray("evidence").addObject().put("chunkId","fixture-chunk-1")
                    .put("anchorId",in.question().equals("fixture:bad-source")?"unknown-anchor":"fixture-anchor-1");
        }
        if(!status.equals("ANSWERED")) sentences.addObject().put("kind","limitation").put("text","합성 안내 문구이옵니다.");
        return new Execution(answer,0,0,0L);
    }
}
