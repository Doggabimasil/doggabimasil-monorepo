package kr.doggabi.masil.auth;
/** Contains references only; the collection owner keeps unsaved text in session memory. */
public final class SaveLoginContext {
 public final String storyId, sessionId, ownerUid;
 public final long createdAt;
 public SaveLoginContext(String storyId,String sessionId,String ownerUid,long createdAt) {
  if(storyId==null || storyId.isBlank() || sessionId==null || sessionId.isBlank()) throw new IllegalArgumentException("Missing save context");
  this.storyId=storyId;this.sessionId=sessionId;this.ownerUid=ownerUid;this.createdAt=createdAt;
 }
 public boolean canResume(String uid,long now) {
  return uid!=null && now>=createdAt && now-createdAt<30*60*1000L && (ownerUid==null || ownerUid.equals(uid));
 }
}
