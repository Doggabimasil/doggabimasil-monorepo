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
import kr.doggabi.masil.ui.LoadingButton;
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
	/** 앱 시작 시 서버 회원 확인 중에는 스플래시를 유지한다. */
	private volatile boolean checkingMember;
	private boolean registering;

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
		SplashScreen splash = SplashScreen.installSplashScreen(this);
		super.onCreate(savedInstanceState);
		// 앱이 이미 실행 중일 때 앱 아이콘으로 다시 들어오면, 시작 화면을 새로 띄우지 않고
		// 백그라운드로 가기 전 화면(해설·지도 등)으로 돌아간다.
		Intent launch = getIntent();
		if (!isTaskRoot() && launch != null && Intent.ACTION_MAIN.equals(launch.getAction())
				&& launch.hasCategory(Intent.CATEGORY_LAUNCHER)) {
			finish();
			return;
		}
		FirebaseUser user = AuthSession.currentUser(this);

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
		binding.browseLink.setOnClickListener(v -> openMap(true));
		// 화면 언어: 지금 언어의 이름을 그 언어로 보여 주고, 누르면 고르는 창을 연다(언어를 바꾸면 이 화면이 다시 그려진다).
		String language = getString(AppLanguage.current(this).label);
		binding.languageButton.setText(language);
		binding.languageButton.setContentDescription(getString(R.string.language_button_description, language));
		binding.languageButton.setOnClickListener(v -> LanguageChooser.show(this));
		// 좁은 화면이나 큰 글자에서 긴 제목(Dokkaebi Masil)과 겹치면 언어 이름을 빼고 지구본 아이콘만 남긴다.
		binding.languageButton.addOnLayoutChangeListener((v, left, top, right, bottom, ol, ot, or, ob) -> {
			android.view.View wordmark = findViewById(R.id.wordmark);
			int gap = Math.round(8 * getResources().getDisplayMetrics().density);
			if (wordmark != null && binding.languageButton.length() > 0 && left < wordmark.getRight() + gap) {
				v.post(() -> {
					binding.languageButton.setText(null);
					binding.languageButton.setCompoundDrawablePadding(0);
				});
			}
		});

		consentGroup = new ConsentGroup(binding.consentList,
				() -> binding.consentStart.setEnabled(consentGroup != null && consentGroup.requiredAccepted()));
		binding.consentStart.setEnabled(false);
		binding.consentStart.setOnClickListener(v -> finishConsent());
		consentGroup.restoreState(savedInstanceState, STATE_CONSENTS);

		// 회원 세션만 조회한다. 익명 UID는 비회원이므로 가입 동의로 보내지 않는다.
		if (user != null && !user.isAnonymous()) {
			checkingMember = true;
			splash.setKeepOnScreenCondition(() -> checkingMember);
			MemberApi.me(user, result -> {
				checkingMember = false;
				if (!isDestroyed()) {
					onLaunchMember(user, result);
				}
			});
		}
	}

	private void openMap(boolean guest) {
		if (!SaveLoginActivity.isPending()) {
			startActivity(new Intent(this, HomeActivity.class).putExtra(HomeActivity.EXTRA_GUEST, guest));
		}
		finish();
	}

	/** 앱 시작 시 기존 세션을 확인하고, 서버 확인이 불가능하면 공개 탐색으로 이동한다. */
	private void onLaunchMember(FirebaseUser user, MemberApi.Result result) {
		switch (result.outcome) {
			case OK:
			case CREATED:
				AuthSession.routeSignedIn(this, user, result.member == null ? null : result.member.nickname);
				finish();
				break;
			case REGISTRATION_REQUIRED:
				// 로그인은 했지만 동의를 마치지 못하고 앱을 닫은 경우: 동의 시트부터 다시 보여 준다.
				showConsent(true);
				break;
			case NETWORK:
			case SERVER_ERROR:
			case NOT_CONFIGURED:
				// 공개 지도는 열되, 개인 기능의 권한은 서버에서 확인한다.
				openMap(false);
				break;
			case ACCOUNT_DELETING:
				AuthSession.showDeletingAccountPrompt(this, user);
				break;
			default:
				AuthSession.signOut(this);
				toast.show(AuthSession.memberMessage(result.outcome));
				break;
		}
	}

	/** Google 로그인 직후. 회원이면 다음 화면, 미등록이면 동의 시트, 그 밖에는 로그인을 되돌리고 안내한다. */
	private void onSignedInMember(FirebaseUser user, MemberApi.Result result) {
		showWaiting(false);
		if (result.isMember()) {
			AuthSession.routeSignedIn(this, user, result.member == null ? null : result.member.nickname);
			finish();
		} else if (result.outcome == MemberApi.Outcome.ACCOUNT_DELETING) {
			AuthSession.showDeletingAccountPrompt(this, user);
		} else if (result.outcome == MemberApi.Outcome.REGISTRATION_REQUIRED) {
			showConsent(true);
		} else {
			AuthSession.signOut(this);
			toast.show(AuthSession.memberMessage(result.outcome));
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
						// 화면이 사라진 경우: 다음 실행 때 서버 회원 여부에 따라 이어서 진행한다.
						return;
					}
					FirebaseUser user = task.isSuccessful() ? task.getResult().getUser() : null;
					if (user == null) {
						showWaiting(false);
						toast.show(task.getException() instanceof FirebaseNetworkException
								? R.string.network_error : R.string.google_failed);
						return;
					}
					// 대기 카드를 유지한 채 서버 회원 여부를 확인한다.
					MemberApi.me(user, result -> {
						if (requestId == googleRequest && !isDestroyed()) {
							onSignedInMember(user, result);
						}
					});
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
		if (show) {
			// 가입 도중 서버 등록이 끊긴 이메일 가입자도 같은 시트로 동의를 마친다.
			FirebaseUser user = AuthSession.currentUser(this);
			boolean email = user != null && AuthSession.isEmailUser(user);
			binding.consentSubtitle.setText(email ? R.string.consent_email_subtitle : R.string.consent_google_subtitle);
			binding.consentNote.setVisibility(email ? View.GONE : View.VISIBLE);
		}
		binding.consentOverlay.setVisibility(show ? View.VISIBLE : View.GONE);
		updateBackCallback();
	}

	/** 동의하고 시작하기 → 서버 회원 등록. 실패해도 동의 시트에 머물러 다시 시도할 수 있다. */
	private void finishConsent() {
		FirebaseUser user = AuthSession.currentUser(this);
		if (user == null || !consentGroup.requiredAccepted() || registering) {
			if (user == null) {
				showConsent(false);
			}
			return;
		}
		// Google 가입은 닉네임을 비워 보내 서버가 Google 계정 이름(12자까지)을 쓰게 한다.
		String nickname = AuthSession.isEmailUser(user) ? AuthSession.signUpNickname(this, user) : null;
		setRegistering(true);
		MemberApi.register(user, nickname, consentGroup.result(), result -> {
			if (isDestroyed()) {
				return;
			}
			setRegistering(false);
			if (result.isMember()) {
				AuthSession.routeSignedIn(this, user, result.member == null ? null : result.member.nickname);
				finish();
			} else if (result.outcome == MemberApi.Outcome.ACCOUNT_DELETING) {
				showConsent(false);
				AuthSession.showDeletingAccountPrompt(this, user);
			} else if (result.outcome == MemberApi.Outcome.AUTH_REQUIRED
					|| result.outcome == MemberApi.Outcome.PROVIDER_UNSUPPORTED) {
				AuthSession.signOut(this);
				showConsent(false);
				toast.show(AuthSession.memberMessage(result.outcome));
			} else {
				toast.show(AuthSession.memberMessage(result.outcome));
			}
		});
	}

	private void setRegistering(boolean registering) {
		this.registering = registering;
		LoadingButton.setLoading(binding.consentStart, registering, getString(R.string.consent_google_start));
	}

	private void updateBackCallback() {
		overlayBack.setEnabled(binding.waitOverlay.getVisibility() == View.VISIBLE
				|| binding.consentOverlay.getVisibility() == View.VISIBLE);
	}
}
