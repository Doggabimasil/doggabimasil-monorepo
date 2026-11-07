package kr.doggabi.masil.auth;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.annotation.NonNull;
/** A success returns context, never authorization to save automatically. */
public final class SaveLoginContract extends ActivityResultContract<SaveLoginContext,SaveLoginContract.Result> {
 public enum Outcome { RESUME, CANCELED, DISCARD }
 public static final class Result {
  public final Outcome outcome;
  public final String storyId,sessionId,uid;
  Result(Outcome outcome,String storyId,String sessionId,String uid) {this.outcome=outcome;this.storyId=storyId;this.sessionId=sessionId;this.uid=uid;}
 }
 @NonNull @Override public Intent createIntent(@NonNull Context context,SaveLoginContext input) { return SaveLoginActivity.createIntent(context,input); }
 @Override public Result parseResult(int code,Intent data) {
  if(code==SaveLoginActivity.RESULT_DISCARD) return new Result(Outcome.DISCARD,null,null,null);
  if(code!=Activity.RESULT_OK || data==null) return new Result(Outcome.CANCELED,null,null,null);
  String story=data.getStringExtra("storyId"),session=data.getStringExtra("sessionId"),uid=data.getStringExtra("uid");
  return story==null || session==null || uid==null ? new Result(Outcome.DISCARD,null,null,null) : new Result(Outcome.RESUME,story,session,uid);
 }
}
