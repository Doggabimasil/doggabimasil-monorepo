package kr.doggabi.masil.auth;
import android.os.Bundle;
import android.text.InputType;
import android.content.Intent;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.credentials.*;
import androidx.credentials.exceptions.GetCredentialException;
import com.google.android.libraries.identity.googleid.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.*;
import kr.doggabi.masil.R;
import kr.doggabi.masil.ui.SystemInsets;
/** Owns account UI only. Firebase reauthentication and server deletion are separate steps. */
public class AccountSettingsActivity extends AppCompatActivity {
 public static final String EXTRA_MANAGE = "account.manage";
 private FirebaseUser user;
 private MemberApi.Member member;
 private MyPageView page;
 private TextView delete;
 private boolean managing;
 private boolean guestPromptShown;
 private int memberCheck;
 private boolean busy;

 @Override protected void onCreate(Bundle state) {
  super.onCreate(state);
  SystemInsets.enableDarkEdgeToEdge(this);
  var binding = kr.doggabi.masil.databinding.ActivityAccountSettingsBinding.inflate(getLayoutInflater());
  setContentView(binding.getRoot());
  SystemInsets.applyToContent(this, binding.content, null);
  page = new MyPageView(this, binding);
  managing = state == null ? getIntent().getBooleanExtra(EXTRA_MANAGE, false) : state.getBoolean("managing");
  guestPromptShown = state != null && state.getBoolean("guestPromptShown");
  binding.accountBack.setOnClickListener(view -> goBack());
  getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
   @Override public void handleOnBackPressed() { goBack(); }
  });
 }

 @Override protected void onSaveInstanceState(@NonNull Bundle state) {
  super.onSaveInstanceState(state);
  state.putBoolean("managing", managing);
  state.putBoolean("guestPromptShown", guestPromptShown);
 }

 @Override protected void onResume() {
  super.onResume();
  if (!busy) loadMember();
 }

 private void loadMember() {
  int check = ++memberCheck;
  user = AuthSession.currentUser(this);
  member = null;
  if (user == null || user.isAnonymous()) {
   showGuest(false);
   return;
  }

  page.message(R.string.account_checking_member, null);
  FirebaseUser requestedUser = user;
  MemberApi.me(requestedUser, result -> {
   if (isFinishing() || isDestroyed() || check != memberCheck
       || AuthSession.currentUser(this) != requestedUser) return;
   if (result.isMember()) {
    member = result.member;
    showMember();
   } else if (result.outcome == MemberApi.Outcome.AUTH_REQUIRED
       || result.outcome == MemberApi.Outcome.PROVIDER_UNSUPPORTED
       || result.outcome == MemberApi.Outcome.REGISTRATION_REQUIRED) {
    showGuest(result.outcome != MemberApi.Outcome.REGISTRATION_REQUIRED);
   } else {
    page.message(AuthSession.memberMessage(result.outcome), this::loadMember);
   }
  });
 }

 private void showGuest(boolean reauthenticate) {
  managing = false;
  Runnable prompt = () -> LoginRequiredDialog.show(this, R.string.account_login_required, reauthenticate);
  page.guest(prompt);
  if (!guestPromptShown) {
   guestPromptShown = true;
   prompt.run();
  }
 }

 private void showMember() {
  if (managing) {
   delete = page.manage(member, user.getEmail(), this::confirmLogout, this::confirmDeletion);
  } else {
   delete = null;
   page.member(member, user, () -> {
    managing = true;
    showMember();
   });
  }
 }

 private void goBack() {
  if (busy) return;
  if (managing && member != null && !getIntent().getBooleanExtra(EXTRA_MANAGE, false)) {
   managing = false;
   showMember();
  } else {
   finish();
  }
 }

 /** 로그아웃하면 저장하지 않은 청취 기록·대화가 사라지므로(AUTH03) 한 번 확인한다. */
 private void confirmLogout() {
  if (busy) return;
  new MaterialAlertDialogBuilder(this)
      .setTitle(R.string.logout_confirm_title).setMessage(R.string.logout_confirm_info)
      .setNegativeButton(R.string.cancel, null)
      .setPositiveButton(R.string.logout, (dialog, which) -> {
       if (busy || isFinishing() || isDestroyed()) return;
       AuthSession.signOutToStart(this);
       finish();
      }).show();
 }

 private void confirmDeletion() {
  if (busy) return;
  new MaterialAlertDialogBuilder(this)
      .setTitle(R.string.account_delete).setMessage(R.string.account_delete_info)
      .setNegativeButton(R.string.cancel, null)
      .setPositiveButton(R.string.account_confirm, (dialog, which) -> submit(true)).show();
 }

 private void setBusy(boolean value) {
  busy = value;
  if (delete != null) delete.setText(value ? R.string.account_wait : R.string.account_delete);
 }
 private void reauthenticate() {
  if(busy)return;
  if(AuthSession.isEmailUser(user)) {
   EditText password=new EditText(this);password.setHint(R.string.account_password);password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
   var dialog=new MaterialAlertDialogBuilder(this).setTitle(R.string.account_password).setView(password)
    .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.account_confirm,null).create();
   dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{
    String value=password.getText().toString();if(value.isEmpty())return;
    password.setText("");dialog.dismiss();setBusy(true);
    user.reauthenticate(EmailAuthProvider.getCredential(user.getEmail(),value)).addOnCompleteListener(this,task->{if(task.isSuccessful())submit(false);else failed();});
   }));dialog.show();
  } else {
   int id=getResources().getIdentifier("default_web_client_id","string",getPackageName());if(id==0){failed();return;}
   setBusy(true);
   var request=new GetCredentialRequest.Builder().addCredentialOption(new GetSignInWithGoogleOption.Builder(getString(id)).build()).build();
   CredentialManager.create(this).getCredentialAsync(this,request,null,ContextCompat.getMainExecutor(this),new CredentialManagerCallback<GetCredentialResponse,GetCredentialException>() {
    public void onResult(GetCredentialResponse response) {
     if(isFinishing()||isDestroyed())return;
     try {
      if(!(response.getCredential() instanceof CustomCredential credential) || !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {failed();return;}
      String token=GoogleIdTokenCredential.createFrom(credential.getData()).getIdToken();
      user.reauthenticate(GoogleAuthProvider.getCredential(token,null)).addOnCompleteListener(AccountSettingsActivity.this,t->{if(t.isSuccessful())submit(false);else failed();});
     } catch(RuntimeException e) {failed();}
    }
    public void onError(@NonNull GetCredentialException e) {if(!isDestroyed())failed();}
   });
  }
 }
 private void submit(boolean allowReauthentication) {
  setBusy(true);
  MemberApi.requestDeletion(user,result->{
   if(isFinishing() || isDestroyed())return;
   if(result.outcome==MemberApi.Outcome.OK || result.outcome==MemberApi.Outcome.ACCOUNT_DELETING) {
    AuthSession.signOut(this);
    SaveLoginActivity.clear();
    new MaterialAlertDialogBuilder(this).setTitle(R.string.account_accepted).setMessage(R.string.account_accepted_info)
     .setCancelable(false).setPositiveButton(android.R.string.ok,(d,w)->{AuthSession.openStartClearingTask(this);finish();}).show();
   } else if (allowReauthentication && result.outcome == MemberApi.Outcome.REAUTHENTICATION_REQUIRED) {
    setBusy(false);
    reauthenticate();
   } else {
    failed();
   }
  });
 }
 private void failed() {setBusy(false);Toast.makeText(this,R.string.account_retry,Toast.LENGTH_LONG).show();}
}
