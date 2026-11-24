package kr.doggabi.masil.auth;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.firebase.auth.FirebaseUser;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivityAccountSettingsBinding;

/**
 * 하단의 설정 탭(0.1.x의 마이페이지). 2026-11-24 결정으로 로그인 없이 열리고,
 * 계정이 필요한 줄(저장한 장소·계정 관리)을 누를 때만 로그인을 안내한다(PRD AUTH01·AUTH03).
 */
public final class MyPageFragment extends Fragment {
    private MyPageView page;
    private int memberCheck;

    public MyPageFragment() {
        super(R.layout.activity_account_settings);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        ActivityAccountSettingsBinding binding = ActivityAccountSettingsBinding.bind(view);
        binding.accountBack.setVisibility(View.GONE);
        page = new MyPageView(requireActivity(), binding);
    }

    @Override public void onResume() {
        super.onResume();
        loadMember();
    }

    @Override public void onPause() {
        memberCheck++;
        super.onPause();
    }

    @Override public void onDestroyView() {
        page = null;
        super.onDestroyView();
    }

    private void loadMember() {
        int check = ++memberCheck;
        FirebaseUser user = AuthSession.currentUser(requireContext());
        if (user == null || user.isAnonymous()) {
            showGuest(false);
            return;
        }
        page.settingsChecking();
        MemberApi.me(user, result -> {
            if (check != memberCheck || page == null || !isResumed() ||
                    AuthSession.currentUser(requireContext()) != user) return;
            if (result.isMember()) {
                page.member(result.member, user, this::openAccount);
            } else if (result.outcome == MemberApi.Outcome.AUTH_REQUIRED
                    || result.outcome == MemberApi.Outcome.PROVIDER_UNSUPPORTED
                    || result.outcome == MemberApi.Outcome.REGISTRATION_REQUIRED) {
                showGuest(result.outcome != MemberApi.Outcome.REGISTRATION_REQUIRED);
            } else {
                page.settingsUnavailable(AuthSession.memberMessage(result.outcome), this::loadMember,
                        () -> startActivity(new Intent(requireContext(), kr.doggabi.masil.bookmark.SavedSitesActivity.class)),
                        this::openAccount);
            }
        });
    }

    private void openAccount() {
        startActivity(new Intent(requireContext(), AccountSettingsActivity.class)
                .putExtra(AccountSettingsActivity.EXTRA_MANAGE, true));
    }

    /** reauthenticate: 로그인은 되어 있지만 그 로그인으로는 회원 기능을 쓸 수 없어 다시 로그인해야 하는 경우. */
    private void showGuest(boolean reauthenticate) {
        page.settingsForGuest(() -> {
            if (reauthenticate) AuthSession.signOut(requireActivity());
            startActivity(new Intent(requireContext(), StartActivity.class));
        }, message -> LoginRequiredDialog.show(requireActivity(), message, reauthenticate));
    }
}
