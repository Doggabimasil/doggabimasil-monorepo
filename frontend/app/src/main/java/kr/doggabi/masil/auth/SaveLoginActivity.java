package kr.doggabi.masil.auth;
import android.app.Activity;
import android.content.*;
import android.os.*;
import androidx.appcompat.app.AppCompatActivity;
import java.util.UUID;
/** Authentication trampoline. Drafts and return context deliberately do not survive process death. */
public class SaveLoginActivity extends AppCompatActivity {
 public static final int RESULT_DISCARD = RESULT_FIRST_USER;
 private static SaveLoginContext pending;
 private static String ticket;
 public static Intent createIntent(Context context,SaveLoginContext request) {
  if(pending!=null) throw new IllegalStateException("Save login already active");
  pending=request;ticket=UUID.randomUUID().toString();
  return new Intent(context,SaveLoginActivity.class).putExtra("ticket",ticket);
 }
 static boolean isPending() { return pending!=null; }
 static void clear() { pending=null;ticket=null; }
 static boolean returnIfPending(Activity activity) {
  if(pending==null) return false;
  activity.startActivity(new Intent(activity,SaveLoginActivity.class).putExtra("ticket",ticket)
    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
  activity.finish();return true;
 }
 @Override protected void onCreate(Bundle state) {
  super.onCreate(state);
  if(pending==null || ticket==null || !ticket.equals(getIntent().getStringExtra("ticket"))) {setResult(RESULT_CANCELED);finish();return;}
  var launcher = registerForActivityResult(
      new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), result -> {
          if (!isFinishing()) {
              setResult(RESULT_CANCELED);
              clear();
              finish();
          }
      });
  if(state==null) launcher.launch(new Intent(this,StartActivity.class));
 }
 @Override protected void onNewIntent(Intent intent) {super.onNewIntent(intent);complete();}
 private void complete() {
  var user=AuthSession.currentUser(this);
  if(pending!=null && user!=null && !user.isAnonymous() && pending.canResume(user.getUid(),SystemClock.elapsedRealtime())) {
   setResult(RESULT_OK,new Intent().putExtra("storyId",pending.storyId).putExtra("sessionId",pending.sessionId).putExtra("uid",user.getUid()));
  } else setResult(RESULT_DISCARD);
  clear();finish();
 }
}
