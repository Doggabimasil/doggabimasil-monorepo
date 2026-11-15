package kr.doggabi.server.ai;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static kr.doggabi.server.ai.AiTypes.*;

@RestController
@RequestMapping("/api/v1/ai")
class AiQuestionController {
    private final AiMemberVerifier verifier;
    private final AiQuestionService service;
    private final JsonMapper mapper;
    private final AiSettings settings;
    AiQuestionController(AiMemberVerifier verifier,AiQuestionService service,JsonMapper mapper,AiSettings settings) {
        this.verifier=verifier;this.service=service;this.mapper=mapper;this.settings=settings;
    }
    @PostMapping(value="/questions",consumes="application/json")
    ResponseEntity<View> create(HttpServletRequest request) {
        String uid=uid(request);
        JsonNode n=body(request);
        AiJson.fields(n,Set.of("clientRequestId","contextId","chatSessionId","siteId","storyId","question","presence","recentTurns","retryOfRequestId"));
        Question question=new Question(AiJson.uuid(n,"clientRequestId"),AiJson.uuid(n,"contextId"),AiJson.uuid(n,"chatSessionId"),
                AiJson.text(n,"siteId",64),AiJson.text(n,"storyId",128),AiJson.normalize(AiJson.text(n,"question",6000)),
                AiJson.answerIds(n.get("recentTurns"),settings.maxRecentTurns()),
                n.hasNonNull("retryOfRequestId")?AiJson.uuid(n,"retryOfRequestId"):null);
        return ResponseEntity.accepted().body(service.create(uid,question,proof(n.get("presence"))));
    }
    @GetMapping("/questions/{requestId}")
    View get(HttpServletRequest request,@PathVariable String requestId) {
        return service.get(uid(request),AiJson.uuid(requestId));
    }
    @GetMapping("/questions/balance")
    Map<String,Integer> balance(@kr.doggabi.server.auth.CurrentMember kr.doggabi.server.member.Member member) {
        return Map.of("remainingFreeQuestions", service.remainingFreeQuestions(member.uid()));
    }
    @PostMapping(value="/questions/{requestId}/receipts",consumes="application/json")
    View receipt(HttpServletRequest request,@PathVariable String requestId) {
        String uid=uid(request);JsonNode n=body(request);AiJson.fields(n,Set.of("deliveryId"));
        return service.receipt(uid,AiJson.uuid(requestId),AiJson.uuid(n,"deliveryId"));
    }
    @PostMapping("/questions/{requestId}/cancel")
    View cancel(HttpServletRequest request,@PathVariable String requestId) {
        String uid=uid(request);
        try {if(request.getInputStream().readNBytes(1).length!=0)throw new AiException(400,"AI_INVALID_QUESTION");}
        catch(java.io.IOException invalid) {throw new AiException(400,"AI_INVALID_QUESTION");}
        return service.cancel(uid,AiJson.uuid(requestId));
    }
    @PostMapping("/sessions/{chatSessionId}/close")
    Map<String,String> close(HttpServletRequest request,@PathVariable String chatSessionId) {
        String uid=uid(request);
        try {if(request.getInputStream().readNBytes(1).length!=0)throw new AiException(400,"AI_INVALID_QUESTION");}
        catch(java.io.IOException invalid) {throw new AiException(400,"AI_INVALID_QUESTION");}
        service.endSession(uid,AiJson.uuid(chatSessionId));
        return Map.of("state","CLOSED");
    }
    @PostMapping(value="/summary-previews",consumes="application/json")
    AiSummaryBridge.Preview summary(HttpServletRequest request,
            @kr.doggabi.server.auth.CurrentMember kr.doggabi.server.member.Member member) {
        JsonNode n=body(request);
        AiJson.fields(n,Set.of("clientRequestId","contextId","chatSessionId","siteId","storyId"));
        return service.summarize(member.uid(),AiJson.uuid(n,"clientRequestId"),AiJson.uuid(n,"contextId"),
                AiJson.uuid(n,"chatSessionId"),AiJson.text(n,"siteId",64),AiJson.text(n,"storyId",128));
    }
    @GetMapping("/summary-previews/{previewId}")
    AiSummaryBridge.Preview preview(@kr.doggabi.server.auth.CurrentMember kr.doggabi.server.member.Member member,
            @PathVariable String previewId) {
        return service.preview(member.uid(),AiJson.uuid(previewId));
    }
    @PostMapping(value="/reports",consumes="application/json")
    AiQuestionService.Report report(HttpServletRequest request) {
        String uid=uid(request);JsonNode n=body(request);
        AiJson.fields(n,Set.of("clientReportId","answerId","reason","detail"));
        String detail=n.hasNonNull("detail")?AiJson.text(n,"detail",500).strip():null;
        return service.report(uid,AiJson.uuid(n,"clientReportId"),AiJson.uuid(n,"answerId"),AiJson.text(n,"reason",40),detail);
    }
    private String uid(HttpServletRequest request) {
        String header=request.getHeader("Authorization");
        if(header==null || header.length()>8192 || !header.regionMatches(true,0,"Bearer ",0,7)
                || header.substring(7).isBlank() || header.substring(7).contains(" "))
            throw new AiException(401,"AUTH_REQUIRED");
        AiMemberVerifier.VerifiedMember member;
        try {member=verifier.verify(header.substring(7));}
        catch(AiException known) {throw known;}
        catch(AiMemberVerifier.VerificationUnavailable unavailable) {throw new AiException(503,"AUTH_VERIFIER_UNAVAILABLE");}
        catch(RuntimeException invalid) {throw new AiException(401,"AUTH_REQUIRED");}
        if(member==null || member.uid()==null || member.uid().isBlank() || member.uid().length()>128)
            throw new AiException(401,"AUTH_REQUIRED");
        return member.uid();
    }
    private JsonNode body(HttpServletRequest request) {
        try {
            byte[] bytes=request.getInputStream().readNBytes(16385);
            if(bytes.length>16384)throw new AiException(413,"AI_BODY_TOO_LARGE");
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            return mapper.readerFor(JsonNode.class).with(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(text);
        } catch(AiException e) {throw e;}
        catch(Exception invalid) {throw new AiException(400,"AI_INVALID_QUESTION");}
    }
    private Presence proof(JsonNode n) {
        if(n==null || n.isNull())return null;
        try {
            AiJson.fields(n,Set.of("latitude","longitude","accuracyMeters","measuredAt"));
            for(String field:Set.of("latitude","longitude","accuracyMeters"))if(!n.path(field).isNumber())throw new IllegalArgumentException();
            return new Presence(n.path("latitude").asDouble(),n.path("longitude").asDouble(),
                    n.path("accuracyMeters").asDouble(),Instant.parse(AiJson.text(n,"measuredAt",50)));
        } catch(RuntimeException invalid) {throw new AiException(403,"AI_PRESENCE_UNVERIFIED");}
    }
}
