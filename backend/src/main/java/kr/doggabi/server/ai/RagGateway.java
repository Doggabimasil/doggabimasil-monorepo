package kr.doggabi.server.ai;

import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** Owns transport only. RAG reasoning and evaluation remain outside the API implementation. */
public interface RagGateway {
    record Input(String requestId, String siteId, String storyId, String question,
                 List<AiTypes.Turn> recentTurns, Instant deadline, String language) {
        Input(String requestId, String siteId, String storyId, String question,
              List<AiTypes.Turn> recentTurns, Instant deadline) {
            this(requestId, siteId, storyId, question, recentTurns, deadline, "ko");
        }
    }
    record Execution(JsonNode answer, Integer generationCalls, Integer embeddingCalls, Long totalTokens, String errorCode) {
        public Execution(JsonNode answer,Integer generationCalls,Integer embeddingCalls,Long totalTokens) {
            this(answer,generationCalls,embeddingCalls,totalTokens,null);
        }
    }
    boolean ready();
    default boolean supportsContext() { return true; }
    Execution execute(Input input) throws Exception;
}
