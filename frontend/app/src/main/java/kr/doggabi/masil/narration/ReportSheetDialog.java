package kr.doggabi.masil.narration;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import kr.doggabi.masil.R;

/** 신고 사유 선택 시트. SourceDetailsDialog 패턴과 동일하게 BottomSheetDialog를 직접 구성한다. */
final class ReportSheetDialog {

    interface Listener {
        void onReasonSelected(String reason);
    }

    private static final String[] REASON_KEYS = {
        "wrong_fact", "no_source", "inappropriate", "etc"
    };
    private static final int[] REASON_STRING_IDS = {
        R.string.report_reason_wrong_fact,
        R.string.report_reason_no_source,
        R.string.report_reason_inappropriate,
        R.string.report_reason_etc
    };

    private ReportSheetDialog() { }

    static BottomSheetDialog show(AppCompatActivity activity, String answerPreview, String sourceLabel, Listener listener) {
        float dp = activity.getResources().getDisplayMetrics().density;
        BottomSheetDialog dialog = new BottomSheetDialog(activity);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int hPad = Math.round(20 * dp);
        int vPad = Math.round(12 * dp);
        root.setPadding(hPad, vPad, hPad, Math.round(28 * dp));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ContextCompat.getColor(activity, R.color.narration_bg_sheet));
        bg.setStroke(1, ContextCompat.getColor(activity, R.color.narration_border_default));
        float radius = 24 * dp;
        bg.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        root.setBackground(bg);

        // Grabber
        LinearLayout grabberRow = new LinearLayout(activity);
        grabberRow.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams grabberParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        grabberParams.bottomMargin = Math.round(14 * dp);
        root.addView(grabberRow, grabberParams);

        View grabber = new View(activity);
        GradientDrawable grabberBg = new GradientDrawable();
        grabberBg.setColor(ContextCompat.getColor(activity, R.color.narration_border_default));
        grabberBg.setCornerRadius(2 * dp);
        grabber.setBackground(grabberBg);
        grabberRow.addView(grabber, new LinearLayout.LayoutParams(Math.round(40 * dp), Math.round(4 * dp)));

        // Title
        TextView title = new TextView(activity);
        title.setText(R.string.report_sheet_title);
        title.setTextSize(21);
        Typeface gowunBold = ResourcesCompat.getFont(activity, R.font.gowun_batang_bold);
        if (gowunBold != null) title.setTypeface(gowunBold);
        title.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_primary));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.bottomMargin = Math.round(14 * dp);
        root.addView(title, titleParams);

        // Answer preview box
        if (answerPreview != null) {
            LinearLayout previewBox = new LinearLayout(activity);
            previewBox.setOrientation(LinearLayout.VERTICAL);
            int boxPadH = Math.round(12 * dp);
            int boxPadV = Math.round(10 * dp);
            previewBox.setPadding(boxPadH, boxPadV, boxPadH, boxPadV);
            GradientDrawable previewBg = new GradientDrawable();
            previewBg.setColor(ContextCompat.getColor(activity, R.color.narration_bg_surface));
            previewBg.setCornerRadius(12 * dp);
            previewBox.setBackground(previewBg);

            TextView previewText = new TextView(activity);
            String excerpt = answerPreview.length() > 60
                    ? "“" + answerPreview.substring(0, 60) + "…”"
                    : "“" + answerPreview + "”";
            previewText.setText(excerpt);
            previewText.setTextSize(12);
            previewText.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_muted));
            LinearLayout.LayoutParams previewTextParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            previewTextParams.bottomMargin = Math.round(4 * dp);
            previewBox.addView(previewText, previewTextParams);

            if (sourceLabel != null) {
                TextView sourceView = new TextView(activity);
                sourceView.setText(sourceLabel);
                sourceView.setTextSize(11);
                sourceView.setTextColor(ContextCompat.getColor(activity, R.color.narration_accent_dokkaebi));
                previewBox.addView(sourceView);
            }

            LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            previewParams.bottomMargin = Math.round(14 * dp);
            root.addView(previewBox, previewParams);
        }

        // Reason radio group
        RadioGroup reasonGroup = new RadioGroup(activity);
        reasonGroup.setOrientation(RadioGroup.VERTICAL);
        for (int i = 0; i < REASON_KEYS.length; i++) {
            RadioButton rb = new RadioButton(activity);
            rb.setText(REASON_STRING_IDS[i]);
            rb.setTextSize(14);
            rb.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_primary));
            rb.setTag(REASON_KEYS[i]);
            rb.setButtonDrawable(ContextCompat.getDrawable(activity, R.drawable.radio_button_selector));
            rb.setCompoundDrawablePadding(Math.round(10 * dp));
            int rbPadV = Math.round(10 * dp);
            rb.setPadding(0, rbPadV, 0, rbPadV);
            reasonGroup.addView(rb, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        LinearLayout.LayoutParams groupParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        groupParams.bottomMargin = Math.round(14 * dp);
        root.addView(reasonGroup, groupParams);

        // Disclaimer
        TextView disclaimer = new TextView(activity);
        disclaimer.setText(R.string.report_disclaimer);
        disclaimer.setTextSize(11);
        disclaimer.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_muted));
        LinearLayout.LayoutParams disclaimerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        disclaimerParams.bottomMargin = Math.round(14 * dp);
        root.addView(disclaimer, disclaimerParams);

        // Submit button
        MaterialButton submitBtn = new MaterialButton(activity);
        submitBtn.setText(R.string.report_submit);
        submitBtn.setTextSize(16);
        submitBtn.setCornerRadius(Math.round(27 * dp));
        submitBtn.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(activity, R.color.narration_text_primary)));
        submitBtn.setTextColor(ContextCompat.getColor(activity, R.color.narration_bg_base));
        submitBtn.setEnabled(false);
        submitBtn.setAlpha(0.45f);
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(54 * dp));
        root.addView(submitBtn, btnParams);

        reasonGroup.setOnCheckedChangeListener((group, checkedId) -> {
            submitBtn.setEnabled(checkedId != -1);
            submitBtn.setAlpha(checkedId != -1 ? 1f : 0.45f);
        });

        submitBtn.setOnClickListener(v -> {
            int checkedId = reasonGroup.getCheckedRadioButtonId();
            if (checkedId == -1) return;
            RadioButton selected = reasonGroup.findViewById(checkedId);
            String reason = (String) selected.getTag();
            dialog.dismiss();
            listener.onReasonSelected(reason);
        });

        dialog.setContentView(root);
        dialog.show();
        return dialog;
    }
}
