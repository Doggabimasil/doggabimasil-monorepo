package kr.doggabi.masil.narration;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

import java.util.function.IntConsumer;

import kr.doggabi.masil.R;

/**
 * 확장 플레이어의 "오디오 설정" 바텀시트: 재생 속도, 전체 음량, 배경음·효과음 켜기.
 * 바꾸는 즉시 재생 중인 소리에 반영하고, 음량·켜기는 기기에 저장한다.
 * 해설·배경음·효과음 각각의 음량은 화면에서 빼고 저장된 값을 그대로 쓴다(2026-11-24 민섭 결정).
 */
public final class AudioSettingsSheet {

    private AudioSettingsSheet() {
    }

    /** speeds 중 selected번째가 지금 속도. 다른 속도를 고르면 onSpeed로 그 번호를 알린다. */
    public static void show(Context context, AudioSettings settings, float[] speeds, int selected,
                            java.util.function.Function<Float, String> speedLabel, IntConsumer onSpeed) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        View view = LayoutInflater.from(context).inflate(R.layout.sheet_audio_settings, null, false);
        AudioSettings.Levels now = settings.get();

        LinearLayout chips = view.findViewById(R.id.audio_speed_chips);
        float density = context.getResources().getDisplayMetrics().density;
        float[] order = speeds.clone();
        java.util.Arrays.sort(order); // 0.75× → 2×, 화면에는 느린 것부터
        for (float speed : order) {
            int index = indexOf(speeds, speed);
            TextView chip = new TextView(context);
            chip.setText(speedLabel.apply(speed));
            chip.setTextSize(14);
            chip.setTypeface(null, android.graphics.Typeface.BOLD);
            chip.setTextColor(context.getColorStateList(R.color.speed_chip_text));
            chip.setBackgroundResource(R.drawable.bg_speed_chip);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setMaxLines(1);
            chip.setSelected(index == selected);
            chip.setOnClickListener(v -> {
                for (int i = 0; i < chips.getChildCount(); i++) chips.getChildAt(i).setSelected(chips.getChildAt(i) == v);
                onSpeed.accept(index);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Math.round(44 * density), 1);
            if (chips.getChildCount() > 0) params.setMarginStart(Math.round(6 * density));
            chips.addView(chip, params);
        }

        MaterialSwitch bgmOn = view.findViewById(R.id.audio_bgm_switch);
        MaterialSwitch sfxOn = view.findViewById(R.id.audio_sfx_switch);
        Slider master = view.findViewById(R.id.audio_master_slider);
        TextView masterValue = view.findViewById(R.id.audio_master_value);
        bgmOn.setChecked(now.bgmEnabled);
        sfxOn.setChecked(now.sfxEnabled);
        master.setValue(step(now.master));

        Runnable apply = () -> {
            masterValue.setText(context.getString(R.string.audio_settings_percent, Math.round(master.getValue())));
            AudioSettings.Levels current = settings.get();
            settings.set(new AudioSettings.Levels(bgmOn.isChecked(), sfxOn.isChecked(), master.getValue() / 100f,
                    current.narration, current.bgm, current.sfx, current.narrationEnabled));
        };
        bgmOn.setOnCheckedChangeListener((b, checked) -> apply.run());
        sfxOn.setOnCheckedChangeListener((b, checked) -> apply.run());
        master.addOnChangeListener((s, value, fromUser) -> {
            if (fromUser) apply.run();
        });
        apply.run();
        dialog.setContentView(view);
        dialog.show();
    }

    private static int indexOf(float[] values, float value) {
        for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
        return -1;
    }

    private static float step(float value) {
        return Math.round(value * 20) * 5f;
    }
}
