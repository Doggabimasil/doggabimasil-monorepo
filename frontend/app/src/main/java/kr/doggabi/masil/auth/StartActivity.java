package kr.doggabi.masil.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;

import kr.doggabi.masil.HomeActivity;
import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivityStartBinding;
import kr.doggabi.masil.ui.SystemInsets;
import kr.doggabi.masil.ui.TopToast;

/**
 * 01 스플래시 → 02 시작하기. Google 로그인(03 대기 · 04 취소 토스트 · 05 첫 가입 동의),
 * 이메일 로그인 진입, 로그인 없이 둘러보기를 제공한다. 세션이 유효하면 스플래시에서 바로 다음 화면으로 간다.
 */
public class StartActivity extends AppCompatActivity {

	private static final String TAG = "StartActivity";
	private static final String STATE_CONSENTS = "consents";

	private ActivityStartBinding binding;
	private TopToast toast;
	private ConsentGroup consentGroup;
	private CredentialManager credentialManager;
	private CancellationSignal googleCancel;
	/** 취소 뒤 늦게 도착한 결과를 무시하기 위한 요청 번호. */
	private int googleRequest;

	private final OnBackPressedCallback overlayBack = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			if (binding.waitOverlay.getVisibility() == View.VISIBLE) {
				cancelGoogle();
			} else if (binding.consentOverlay.getVisibility() == View.VISIBLE) {
				// 필수 동의 없이는 회원이 되지 않으므로 로그인도 되돌린다.
				AuthSession.signOut(StartActivity.this);
				showConsent(false);
			}
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		SplashScreen.installSplashScreen(this);
		super.onCreate(savedInstanceState);

		// 이메일 가입자는 가입(11)에서 이미 동의했으므로 Google 동의 시트를 띄우지 않는다.
		FirebaseUser user = AuthSession.currentUser(this);
		if (user != null && (AuthSession.isEmailUser(user) || MemberStore.hasConsent(this, user.getUid()))) {
			AuthSession.routeSignedIn(this, user);
			finish();
			return;
		}

		SystemInsets.enableDarkEdgeToEdge(this);
		binding = ActivityStartBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		applyInsets();
		toast = new TopToast(binding.toast);
		credentialManager = CredentialManager.create(this);
		getOnBackPressedDispatcher().addCallback(this, overlayBack);

		binding.googleButton.setOnClickListener(v -> startGoogle());
		binding.waitCancel.setOnClickListener(v -> cancelGoogle());
		binding.emailLink.setOnClickListener(v ->
				startActivity(new Intent(this, EmailLoginActivity.class)));
		binding.browseLink.setOnClickListener(v -> {
			startActivity(new Intent(this, HomeActivity.class).putExtra(HomeActivity.EXTRA_GUEST, true));
			finish();
		});

		consentGroup = new ConsentGroup(binding.consentList,
				() -> binding.consentStart.setEnabled(consentGroup != null && consentGroup.requiredAccepted()));
		binding.consentStart.setEnabled(false);
		binding.consentStart.setOnClickListener(v -> finishConsent());
		consentGroup.restoreState(savedInstanceState, STATE_CONSENTS);

		// 로그인은 했지만 동의를 마치지 못하고 앱을 닫은 경우: 동의 시트부터 다시 보여 준다.
		if (user != null) {
			showConsent(true);
		}
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		if (consentGroup != null) {
			consentGroup.saveState(outState, STATE_CONSENTS);
		}
	}

	private void applyInsets() {
		int toastGap = Math.round(8 * getResources().getDisplayMetrics().density);
		ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
			Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
			binding.topInset.setGuidelineBegin(bars.top);
			binding.content.setPadding(bars.left, 0, bars.right, bars.bottom);
			// 동의 시트가 화면보다 길면 상태 표시줄 아래까지만 올라오고 그 안에서 스크롤한다.
			binding.consentOverlay.setPadding(bars.left, bars.top, bars.right, 0);
			binding.consentSheet.setPadding(binding.consentSheet.getPaddingLeft(),
					binding.consentSheet.getPaddingTop(), binding.consentSheet.getPaddingRight(),
					Math.round(30 * getResources().getDisplayMetrics().density) + bars.bottom);
			FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) binding.toast.getRoot().getLayoutParams();
			lp.topMargin = bars.top + toastGap;
			binding.toast.getRoot().setLayoutParams(lp);
			return WindowInsetsCompat.CONSUMED;
		});
	}

	// ---- Google 로그인 ----

	private void startGoogle() {
		if (!AuthSession.isConfigured(this)) {
			toast.show(R.string.firebase_missing);
			return;
		}
		// google-services 플러그인이 만드는 웹 클라이언트 ID. 파일이 없을 때도 컴파일되도록 이름으로 찾는다.
		int clientIdRes = getResources().getIdentifier("default_web_client_id", "string", getPackageName());
		if (clientIdRes == 0) {
			toast.show(R.string.firebase_missing);
			return;
		}
		GetSignInWithGoogleOption option = new GetSignInWithGoogleOption.Builder(getString(clientIdRes)).build();
		GetCredentialRequest request = new GetCredentialRequest.Builder().addCredentialOption(option).build();

		int requestId = ++googleRequest;
		googleCancel = new CancellationSignal();
		showWaiting(true);
		credentialManager.getCredentialAsync(this, request, googleCancel, ContextCompat.getMainExecutor(this),
				new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
					@Override
					public void onResult(GetCredentialResponse response) {
						if (requestId == googleRequest) {
							handleGoogleCredential(response.getCredential(), requestId);
						}
					}

					@Override
					public void onError(@NonNull GetCredentialException e) {
						if (requestId != googleRequest) {
							return;
						}
						showWaiting(false);
						if (e instanceof GetCredentialCancellationException) {
							toast.show(R.string.google_cancelled);
						} else {
							Log.w(TAG, "Google 자격 증명 요청 실패: " + e.getClass().getSimpleName());
							toast.show(R.string.google_failed);
						}
					}
				});
	}

	private void handleGoogleCredential(Credential credential, int requestId) {
		if (!(credential instanceof CustomCredential)
				|| !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
			showWaiting(false);
			toast.show(R.string.google_failed);
			return;
		}
		String idToken = GoogleIdTokenCredential.createFrom(credential.getData()).getIdToken();
		// 취소 뒤 화면을 떠나도 늦게 끝난 로그인을 되돌릴 수 있도록 결과 처리를 화면이 아닌 앱 컨텍스트에 묶는다.
		Context app = getApplicationContext();
		FirebaseAuth.getInstance()
				.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
				.addOnCompleteListener(task -> {
					if (requestId != googleRequest) {
						// 대기 중 취소했다면 로그인 결과를 버린다.
						if (task.isSuccessful()) {
							AuthSession.signOut(app);
						}
						return;
					}
					if (isDestroyed()) {
						// 화면이 사라진 경우: 다음 실행 때 동의 여부에 따라 이어서 진행한다.
						return;
					}
					showWaiting(false);
					if (!task.isSuccessful()) {
						toast.show(task.getException() instanceof FirebaseNetworkException
								? R.string.network_error : R.string.google_failed);
						return;
					}
					FirebaseUser user = task.getResult().getUser();
					if (user != null && MemberStore.hasConsent(this, user.getUid())) {
						AuthSession.routeSignedIn(this, user);
						finish();
					} else {
						showConsent(true);
					}
				});
	}

	/** 04 취소 후 복귀: 실패가 아니므로 같은 화면에 머물고 비난 없는 토스트만 보여 준다. */
	private void cancelGoogle() {
		googleRequest++;
		if (googleCancel != null) {
			googleCancel.cancel();
		}
		showWaiting(false);
		toast.show(R.string.google_cancelled);
	}

	private void showWaiting(boolean show) {
		binding.waitOverlay.setVisibility(show ? View.VISIBLE : View.GONE);
		updateBackCallback();
	}

	// ---- 05 첫 가입 동의 ----

	private void showConsent(boolean show) {
		binding.consentOverlay.setVisibility(show ? View.VISIBLE : View.GONE);
		updateBackCallback();
	}

	private void finishConsent() {
		FirebaseUser user = AuthSession.currentUser(this);
		if (user == null || !consentGroup.requiredAccepted()) {
			showConsent(false);
			return;
		}
		String nickname = user.getDisplayName();
		if (nickname == null || nickname.trim().isEmpty()) {
			nickname = getString(R.string.default_nickname);
		}
		MemberStore.save(this, user.getUid(), nickname.trim(), AuthSession.PROVIDER_GOOGLE, consentGroup.result());
		AuthSession.routeSignedIn(this, user);
		finish();
	}

	private void updateBackCallback() {
		overlayBack.setEnabled(binding.waitOverlay.getVisibility() == View.VISIBLE
				|| binding.consentOverlay.getVisibility() == View.VISIBLE);
	}
}
