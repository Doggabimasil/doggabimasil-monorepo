package kr.doggabi.masil.collection;

import androidx.annotation.Nullable;
import java.time.Instant;
import java.util.UUID;
import kr.doggabi.masil.collection.CollectionModels.SummaryPreview;

/** One current conversation's in-memory preview, not a persisted or transferable draft. */
final class SummaryPreviewCache {
    static final class Entry {
        final SummaryContext context;
        final String requestId = UUID.randomUUID().toString();
        @Nullable SummaryPreview preview;
        boolean invalid;
        Entry(SummaryContext context) { this.context = context; }
        boolean expired(Instant now) {
            if (preview == null) return false;
            try { return !now.isBefore(Instant.parse(preview.expiresAt)); }
            catch (RuntimeException malformed) { return true; }
        }
    }
    @Nullable private Entry current;
    synchronized Entry acquire(SummaryContext context) {
        if (current == null || !current.context.sameConversation(context)) current = new Entry(context);
        return current;
    }
    synchronized Entry regenerate(SummaryContext context) {
        current = new Entry(context);
        return current;
    }
    synchronized boolean isCurrent(Entry entry) { return current == entry; }
    synchronized boolean complete(Entry entry, SummaryPreview preview) {
        if (current != entry || entry.invalid || !entry.context.storyId.equals(preview.storyId)) return false;
        entry.preview = preview;
        return true;
    }
    synchronized void invalidate(Entry entry) {
        if (current == entry) { entry.invalid = true; entry.preview = null; }
    }
    synchronized void consumed(@Nullable String previewId) {
        if (current != null && current.preview != null && current.preview.previewId.equals(previewId)) invalidate(current);
    }
    synchronized void clear() { current = null; }
}
