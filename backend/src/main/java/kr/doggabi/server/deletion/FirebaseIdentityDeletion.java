package kr.doggabi.server.deletion;
import com.google.firebase.auth.*;
import org.springframework.stereotype.Component;
@Component
public class FirebaseIdentityDeletion implements IdentityDeletion {
 public void delete(String uid) throws FirebaseAuthException {
  try { FirebaseAuth.getInstance().deleteUser(uid); }
  catch (FirebaseAuthException e) { if (e.getAuthErrorCode() != AuthErrorCode.USER_NOT_FOUND) throw e; }
 }
}
