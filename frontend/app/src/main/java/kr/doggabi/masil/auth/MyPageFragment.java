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

public final class MyPageFragment extends Fragment {
    private MyPageView page;
    private boolean guestPromptShown;
    private int memberCheck;

    public MyPageFragment() {
        super(R.layout.activity_account_settings);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        ActivityAccountSettingsBinding binding = ActivityAccountSettingsBinding.bind(view);
        binding.accountBack.setVisibility(View.GONE);
        page = new MyPageView(requireActivity(), binding);
        guestPromptShown = state != null && state.getBoolean("guestPromptShown");
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("guestPromptShown", guestPromptShown);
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
        page.message(R.string.account_checking_member, null);
        MemberApi.me(user, result -> {
            if (check != memberCheck || page == null || !isResumed() ||
                    AuthSession.currentUser(requireContext()) != user) return;
            if (result.isMember()) {
                guestPromptShown = false;
                page.member(result.member, user, () -> startActivity(
                        new Intent(requireContext(), AccountSettingsActivity.class)
                                .putExtra(AccountSettingsActivity.EXTRA_MANAGE, true)));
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
        Runnable prompt = () -> LoginRequiredDialog.show(requireActivity(),
                R.string.account_login_required, reauthenticate);
        page.guest(prompt);
        if (!guestPromptShown) {
            guestPromptShown = true;
            prompt.run();
        }
    }
}
