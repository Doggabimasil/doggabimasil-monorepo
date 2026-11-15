package kr.doggabi.masil.auth;

import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ItemConsentBinding;
import kr.doggabi.masil.databinding.LayoutConsentListBinding;

/** 약관 동의 묶음(05 시트 · 11 화면 공통). 전체 동의와 개별 항목을 서로 맞추고, 필수 3개 충족 여부를 알린다. */
public final class ConsentGroup {

	private final LayoutConsentListBinding binding;
	private final ItemConsentBinding[] required;
	private final ItemConsentBinding[] all;
	private final Runnable onChange;

	public ConsentGroup(LayoutConsentListBinding binding, Runnable onChange) {
		this.binding = binding;
		this.onChange = onChange;
		required = new ItemConsentBinding[] {binding.itemAge, binding.itemService, binding.itemPrivacy};
		all = new ItemConsentBinding[] {
				binding.itemAge, binding.itemService, binding.itemPrivacy,
				binding.itemLocation, binding.itemNotification};

		setUp(binding.itemAge, true, R.string.consent_age, 0);
		setUp(binding.itemService, true, R.string.consent_service, R.string.consent_service_draft);
		setUp(binding.itemPrivacy, true, R.string.consent_privacy, R.string.consent_privacy_draft);
		setUp(binding.itemLocation, false, R.string.consent_location, R.string.consent_location_draft);
		setUp(binding.itemNotification, false, R.string.consent_notification, 0);

		binding.rowAll.setOnClickListener(v -> {
			boolean target = !binding.checkAll.isChecked();
			for (ItemConsentBinding item : all) {
				item.check.setChecked(target);
			}
			sync();
		});
		describeAsCheckbox(binding.rowAll, binding.checkAll);
		sync();
	}

	public boolean requiredAccepted() {
		for (ItemConsentBinding item : required) {
			if (!item.check.isChecked()) {
				return false;
			}
		}
		return true;
	}

	/**
	 * 다섯 항목이 같은 레이아웃(같은 체크박스 ID)을 재사용해 Android 자동 상태 저장이 서로 덮어쓰므로,
	 * 체크박스 자동 저장은 끄고(saveEnabled=false) 여기서 직접 저장·복원한다.
	 */
	public void saveState(Bundle outState, String key) {
		boolean[] checked = new boolean[all.length];
		for (int i = 0; i < all.length; i++) {
			checked[i] = all[i].check.isChecked();
		}
		outState.putBooleanArray(key, checked);
	}

	public void restoreState(Bundle savedState, String key) {
		boolean[] checked = savedState == null ? null : savedState.getBooleanArray(key);
		if (checked == null || checked.length != all.length) {
			return;
		}
		for (int i = 0; i < all.length; i++) {
			all[i].check.setChecked(checked[i]);
		}
		sync();
	}

	public Consents result() {
		return new Consents(binding.itemLocation.check.isChecked(), binding.itemNotification.check.isChecked());
	}

	private void setUp(ItemConsentBinding item, boolean isRequired, int labelRes, int detailsRes) {
		item.tag.setText(isRequired ? R.string.consent_required : R.string.consent_optional);
		item.tag.setTextColor(ContextCompat.getColor(item.tag.getContext(),
				isRequired ? R.color.accent_dokkaebi : R.color.text_muted));
		item.label.setText(labelRes);
		item.getRoot().setOnClickListener(v -> {
			item.check.toggle();
			sync();
		});
		describeAsCheckbox(item.getRoot(), item.check);
		if (detailsRes != 0) {
			item.view.setVisibility(View.VISIBLE);
			item.view.setContentDescription(item.label.getText() + " " + item.view.getText());
			// 약관을 보고 돌아와도 체크 상태는 그대로 둔다.
			item.view.setOnClickListener(v -> new MaterialAlertDialogBuilder(v.getContext())
					.setTitle(labelRes)
					.setMessage(detailsRes)
					.setPositiveButton(R.string.ok, null)
					.show());
		}
	}

	private void sync() {
		boolean everything = true;
		for (ItemConsentBinding item : all) {
			everything &= item.check.isChecked();
		}
		binding.checkAll.setChecked(everything);
		onChange.run();
	}

	/** 행 전체를 체크박스처럼 읽어 주도록 한다. */
	private static void describeAsCheckbox(View row, CheckBox check) {
		ViewCompat.setAccessibilityDelegate(row, new AccessibilityDelegateCompat() {
			@Override
			public void onInitializeAccessibilityNodeInfo(@NonNull View host, @NonNull AccessibilityNodeInfoCompat info) {
				super.onInitializeAccessibilityNodeInfo(host, info);
				info.setClassName(CheckBox.class.getName());
				info.setCheckable(true);
				info.setChecked(check.isChecked());
			}
		});
	}
}
