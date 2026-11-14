package kr.doggabi.masil.narration;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.StringRes;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

import kr.doggabi.masil.R;

/** 확장 플레이어의 "오디오 설정" 바텀시트. 바꾸는 즉시 재생 중인 소리에 반영하고 기기에 저장한다. */
public final class AudioSettingsSheet {

    private AudioSettingsSheet() {
    }

    public static void show(Context context, AudioSettings settings) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        View view = LayoutInflater.from(context).inflate(R.layout.sheet_audio_settings, null, false);
        AudioSettings.Levels now = settings.get();

        MaterialSwitch bgmOn = view.findViewById(R.id.audio_bgm_switch);
        MaterialSwitch sfxOn = view.findViewById(R.id.audio_sfx_switch);
        Slider master = view.findViewById(R.id.audio_master_slider);
        Slider narration = view.findViewById(R.id.audio_narration_slider);
        Slider bgm = view.findViewById(R.id.audio_bgm_slider);
        Slider sfx = view.findViewById(R.id.audio_sfx_slider);
        TextView masterLabel = view.findViewById(R.id.audio_master_label);
        TextView narrationLabel = view.findViewById(R.id.audio_narration_label);
        TextView bgmLabel = view.findViewById(R.id.audio_bgm_label);
        TextView sfxLabel = view.findViewById(R.id.audio_sfx_label);

        bgmOn.setChecked(now.bgmEnabled);
        sfxOn.setChecked(now.sfxEnabled);
        master.setValue(step(now.master));
        narration.setValue(step(now.narration));
        bgm.setValue(step(now.bgm));
        sfx.setValue(step(now.sfx));

        Runnable apply = () -> {
            label(context, masterLabel, R.string.audio_settings_master, master);
            label(context, narrationLabel, R.string.audio_settings_narration, narration);
            label(context, bgmLabel, R.string.audio_settings_bgm_volume, bgm);
            label(context, sfxLabel, R.string.audio_settings_sfx_volume, sfx);
            bgm.setEnabled(bgmOn.isChecked());
            sfx.setEnabled(sfxOn.isChecked());
            settings.set(new AudioSettings.Levels(bgmOn.isChecked(), sfxOn.isChecked(),
                    master.getValue() / 100f, narration.getValue() / 100f,
                    bgm.getValue() / 100f, sfx.getValue() / 100f, settings.get().narrationEnabled));
        };
        bgmOn.setOnCheckedChangeListener((b, checked) -> apply.run());
        sfxOn.setOnCheckedChangeListener((b, checked) -> apply.run());
        for (Slider slider : new Slider[]{master, narration, bgm, sfx}) {
            slider.addOnChangeListener((s, value, fromUser) -> {
                if (fromUser) apply.run();
            });
        }
        apply.run();
        dialog.setContentView(view);
        dialog.show();
    }

    private static float step(float value) {
        return Math.round(value * 20) * 5f;
    }

    private static void label(Context context, TextView view, @StringRes int name, Slider slider) {
        view.setText(context.getString(R.string.audio_settings_level, context.getString(name),
                Math.round(slider.getValue())));
    }
}
