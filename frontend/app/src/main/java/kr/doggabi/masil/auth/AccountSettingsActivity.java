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
 private FirebaseUser user;
 private Button delete;
 private boolean busy;
 @Override protected void onCreate(Bundle state) {
  super.onCreate(state);SystemInsets.enableDarkEdgeToEdge(this);
  var binding = kr.doggabi.masil.databinding.ActivityAccountSettingsBinding.inflate(getLayoutInflater());
  setContentView(binding.getRoot());
  SystemInsets.applyToContent(this, binding.content, null);
  binding.topBar.back.setOnClickListener(v -> { if (!busy) finish(); });
  binding.savedPlacesButton.setOnClickListener(v -> startActivity(new Intent(this,
      kr.doggabi.masil.bookmark.SavedSitesActivity.class)));
  user = AuthSession.currentUser(this);
  boolean guest = user == null || user.isAnonymous();
  binding.accountInfo.setText(guest ? getString(R.string.account_guest)
      : (user.getDisplayName() == null ? "" : user.getDisplayName() + "\n")
          + (user.getEmail() == null ? "" : user.getEmail()));
  binding.logoutButton.setText(guest ? R.string.go_login : R.string.logout);
  binding.logoutButton.setOnClickListener(v -> {
      if (!busy) { AuthSession.signOutToStart(this); finish(); }
  });
  delete = binding.deleteButton;
  delete.setVisibility(guest ? android.view.View.GONE : android.view.View.VISIBLE);
  delete.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
      .setTitle(R.string.account_delete).setMessage(R.string.account_delete_info)
      .setNegativeButton(android.R.string.cancel, null)
      .setPositiveButton(R.string.account_confirm, (d, which) -> submit(true)).show());
 }

 private void setBusy(boolean value) {busy=value;if(delete!=null){delete.setEnabled(!value);delete.setText(value?R.string.account_wait:R.string.account_delete);}}
 private void reauthenticate() {
  if(busy)return;
  if(AuthSession.isEmailUser(user)) {
   EditText password=new EditText(this);password.setHint(R.string.account_password);password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
   var dialog=new MaterialAlertDialogBuilder(this).setTitle(R.string.account_password).setView(password)
    .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.account_confirm,null).create();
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
