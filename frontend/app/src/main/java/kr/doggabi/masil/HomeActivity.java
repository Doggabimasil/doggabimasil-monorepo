package kr.doggabi.masil;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseUser;

import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.auth.StartActivity;
import kr.doggabi.masil.databinding.ActivityHomeBinding;
import kr.doggabi.masil.ui.SystemInsets;
import kr.doggabi.masil.narration.NarrationActivity;

/** 임시 홈: 로그인·둘러보기 결과를 확인하는 자리. 지도 화면이 생기면 그 화면으로 바꾼다. */
public class HomeActivity extends AppCompatActivity {

	public static final String EXTRA_GUEST = "guest";
	/** 서버 회원 정보의 닉네임 (없으면 Firebase 표시 이름) */
	public static final String EXTRA_NICKNAME = "nickname";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		SystemInsets.enableDarkEdgeToEdge(this);
		ActivityHomeBinding binding = ActivityHomeBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemInsets.applyToContent(this, binding.homeRoot, null);
		binding.openNarration.setOnClickListener(v ->
				startActivity(new Intent(this, NarrationActivity.class)));
		binding.demoNotice.setVisibility(BuildConfig.DEBUG
				? android.view.View.VISIBLE : android.view.View.GONE);

		FirebaseUser user = AuthSession.currentUser(this);
		if (user == null || getIntent().getBooleanExtra(EXTRA_GUEST, false)) {
			binding.homeStatus.setText(R.string.home_guest);
			binding.homeAction.setText(R.string.go_login);
			binding.homeAction.setOnClickListener(v -> {
				startActivity(new Intent(this, StartActivity.class));
				finish();
			});
			return;
		}

		String nickname = getIntent().getStringExtra(EXTRA_NICKNAME);
		if (nickname == null) {
			nickname = user.getDisplayName() != null ? user.getDisplayName() : getString(R.string.default_nickname);
		}
		binding.homeStatus.setText(getString(R.string.home_member, nickname));
		binding.homeAction.setText(R.string.logout);
		binding.homeAction.setOnClickListener(v -> {
			AuthSession.signOutToStart(this);
			finish();
		});
	}
}
