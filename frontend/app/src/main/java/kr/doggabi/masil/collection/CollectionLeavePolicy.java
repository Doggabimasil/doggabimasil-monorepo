package kr.doggabi.masil.collection;

/** Server membership is distinct from this session's listening eligibility. */
final class CollectionLeavePolicy {
    enum Decision { LEAVE, OFFER_SAVE, NEED_LISTENING, VERIFY_COLLECTION }
    static Decision decide(boolean hasDraft, boolean collected, boolean membershipKnown, boolean listenedEnough) {
        if (!hasDraft) return Decision.LEAVE;
        if (!membershipKnown) return Decision.VERIFY_COLLECTION;
        return collected || listenedEnough ? Decision.OFFER_SAVE : Decision.NEED_LISTENING;
    }
}
