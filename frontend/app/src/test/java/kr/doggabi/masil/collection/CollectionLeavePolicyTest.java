package kr.doggabi.masil.collection;

import org.junit.Test;
import static org.junit.Assert.*;
import static kr.doggabi.masil.collection.CollectionLeavePolicy.Decision.*;

public class CollectionLeavePolicyTest {
    @Test public void alreadyCollectedCurrentConversationCanSaveWithoutNewListening() {
        assertEquals(OFFER_SAVE, CollectionLeavePolicy.decide(true, true, true, false));
    }
    @Test public void newCollectionStillRequiresListeningEvenAfterAiConversation() {
        assertEquals(NEED_LISTENING, CollectionLeavePolicy.decide(true, false, true, false));
        assertEquals(OFFER_SAVE, CollectionLeavePolicy.decide(true, false, true, true));
    }
    @Test public void networkFailureIsNotTreatedAsAnUncollectedStory() {
        assertEquals(VERIFY_COLLECTION, CollectionLeavePolicy.decide(true, false, false, false));
    }
    @Test public void emptySessionCanLeaveWithoutReadingOrWritingCollection() {
        assertEquals(LEAVE, CollectionLeavePolicy.decide(false, false, false, false));
    }
}
