package kr.doggabi.masil.narration;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import kr.doggabi.masil.R;
import kr.doggabi.masil.chat.AnswerSource;
import kr.doggabi.masil.chat.SourceLink;

/** Evidence details remain visible if opening the external document fails. */
final class SourceDetailsDialog {
    private SourceDetailsDialog() { }
    static BottomSheetDialog show(AppCompatActivity activity, AnswerSource source) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(ContextCompat.getColor(activity, R.color.narration_bg_sheet));
        float radius = 24 * activity.getResources().getDisplayMetrics().density;
        background.setCornerRadii(new float[]{radius,radius,radius,radius,0,0,0,0}); box.setBackground(background);
        text(activity, box, activity.getString(R.string.source_details_title), 17);
        // 제목·기관은 화면 언어로 보여 주고, 근거 문장은 검수한 한국어 원문 그대로 둔다.
        text(activity, box, kr.doggabi.masil.site.LocalizedContent.phrase(activity, source.title), 16);
        text(activity, box, activity.getString(R.string.source_details_publisher) + " · "
                + kr.doggabi.masil.site.LocalizedContent.phrase(activity, source.publisher), 13);
        text(activity, box, activity.getString(R.string.source_details_excerpt), 12);
        text(activity, box, source.excerpt == null || source.excerpt.trim().isEmpty()
                ? activity.getString(R.string.source_details_missing) : source.excerpt, 14);
        text(activity, box, source.url, 12);
        TextView error = text(activity, box, activity.getString(R.string.source_open_failed), 12);
        error.setTextColor(ContextCompat.getColor(activity, R.color.error));
        boolean valid = SourceLink.canOpen(source.url);
        error.setVisibility(valid ? View.GONE : View.VISIBLE);
        if (!valid) error.setText(R.string.source_invalid_link);
        MaterialButton open = new MaterialButton(activity);
        open.setText(R.string.source_open_original);
        open.setTextSize(16);
        open.setCornerRadius(Math.round(27 * activity.getResources().getDisplayMetrics().density));
        open.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.narration_text_primary)));
        open.setTextColor(ContextCompat.getColor(activity, R.color.narration_bg_base));
        open.setEnabled(valid);
        box.addView(open);
        open.setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(source.url)));
                error.setVisibility(View.GONE);
            } catch (ActivityNotFoundException | SecurityException e) {
                error.setVisibility(View.VISIBLE);
                open.setText(R.string.source_retry_open);
            }
        });
        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(box);
        dialog.setContentView(scroll);
        dialog.show();
        return dialog;
    }
    private static TextView text(AppCompatActivity activity, LinearLayout box, String value, int size) {
        TextView view = new TextView(activity);
        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_primary));
        view.setTextIsSelectable(true);
        int gap = Math.round(8 * activity.getResources().getDisplayMetrics().density);
        view.setPadding(0, gap, 0, gap);
        box.addView(view);
        return view;
    }
}
