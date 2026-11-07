package kr.doggabi.masil.chat;

/** One API/session instance cannot silently switch owners. */
public final class QuestionIdentity {
    private String owner;
    public synchronized boolean bind(String uid) {
        if (uid == null || uid.isBlank()) return false;
        if (owner == null) owner = uid;
        return owner.equals(uid);
    }
    public synchronized boolean hasOwner() { return owner != null; }
}
