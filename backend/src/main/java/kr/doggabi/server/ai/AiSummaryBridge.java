package kr.doggabi.server.ai;

import java.util.List;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/** Collection calls commit BEFORE opening a transaction. Never expose validation as an HTTP capability. */
@Service
public final class AiSummaryBridge {
    public record Preview(String previewId, String contextId, String chatSessionId, String siteId,
                          String storyId, String text, List<AiTypes.Source> sources,
                          List<String> answerIds, String contentVersion, String expiresAt,
                          String strategy) {}
    public static final class InvalidPreview extends RuntimeException {
        InvalidPreview() { super("COLL_PREVIEW_INVALID"); }
    }
    private final AiQuestionService service;
    AiSummaryBridge(AiQuestionService service) { this.service=service; }
    /** Validation + callback DB writes share one transaction and the report/session lock.
     * On callback/commit failure the preview remains usable. The callback must not perform network I/O.
     * Use the replay-aware overload for idempotent saves. Caller checks collection eligibility/replace confirmation
     * INSIDE the callback. A consumed preview cannot create a second save.
     */
    public <T> T commit(String uid,String storyId,String previewId,Function<Preview,T> write) {
        return service.commitPreview(uid,storyId,previewId,java.util.Optional::empty,write);
    }
    /** Replay lookup runs under the SAME lock/transaction before validating a possibly consumed preview.
     * It must return only a previously committed result for this uid + saveRequestId + exact payload hash.
     * Empty means this is a new save. Returning an unrelated result is a caller contract violation.
     */
    public <T> T commit(String uid,String storyId,String previewId,
                        java.util.function.Supplier<java.util.Optional<T>> replay,Function<Preview,T> write) {
        return service.commitPreview(uid,storyId,previewId,replay,write);
    }

}
