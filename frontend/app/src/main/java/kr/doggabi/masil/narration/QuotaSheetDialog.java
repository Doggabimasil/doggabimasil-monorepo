package kr.doggabi.masil.narration;

import android.graphics.Color;
import android.graphics.PorterDuff;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import kr.doggabi.masil.R;

/** 무료 질문 소진(AI_DAILY_LIMIT · AI_MONTHLY_LIMIT) 안내 시트. Figma: Voice/QuotaSheet (370:4433). */
final class QuotaSheetDialog {
    private QuotaSheetDialog() {}

    /**
     * @param onViewPass          "이용권 보기" 클릭 콜백 (dialog 자동 닫힘 후 호출)
     * @param onContinueListening "해설 계속 듣기" 클릭 콜백 (dialog 자동 닫힘 후 호출)
     */
    static BottomSheetDialog show(AppCompatActivity activity,
                                   Runnable onViewPass,
                                   Runnable onContinueListening) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity);

        float dp = activity.getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int hPad = Math.round(20 * dp);
        root.setPadding(hPad, Math.round(12 * dp), hPad, Math.round(28 * dp));

        // rounded top corners + bg/sheet color
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(activity, R.color.narration_bg_sheet));
        float r = 24 * dp;
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(Math.round(1 * dp), ContextCompat.getColor(activity, R.color.narration_border_default));
        root.setBackground(bg);

        // grabber
        LinearLayout grabberRow = new LinearLayout(activity);
        grabberRow.setGravity(Gravity.CENTER_HORIZONTAL);
        grabberRow.setPadding(0, 0, 0, Math.round(2 * dp));
        View grabber = new View(activity);
        LinearLayout.LayoutParams grabberParams =
                new LinearLayout.LayoutParams(Math.round(40 * dp), Math.round(4 * dp));
        grabber.setLayoutParams(grabberParams);
        android.graphics.drawable.GradientDrawable grabberShape = new android.graphics.drawable.GradientDrawable();
        grabberShape.setColor(ContextCompat.getColor(activity, R.color.narration_border_default));
        grabberShape.setCornerRadius(2 * dp);
        grabber.setBackground(grabberShape);
        grabberRow.addView(grabber);
        root.addView(grabberRow);

        addGap(root, 2, dp);

        // title
        TextView title = new TextView(activity);
        title.setText(R.string.quota_sheet_title);
        title.setTextSize(21);
        title.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_primary));
        try {
            android.graphics.Typeface tf = android.graphics.Typeface.createFromAsset(
                    activity.getAssets(), "fonts/GowunBatang-Bold.ttf");
            title.setTypeface(tf, android.graphics.Typeface.BOLD);
        } catch (RuntimeException ignored) {
            title.setTypeface(null, android.graphics.Typeface.BOLD);
        }
        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = Math.round(14 * dp);
        title.setLayoutParams(titleParams);
        root.addView(title);

        // body
        TextView body = new TextView(activity);
        body.setText(R.string.quota_sheet_body);
        body.setTextSize(14);
        body.setTextColor(ContextCompat.getColor(activity, R.color.text_soft));
        body.setLineSpacing(0, 1.55f);
        LinearLayout.LayoutParams bodyParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyParams.topMargin = Math.round(14 * dp);
        body.setLayoutParams(bodyParams);
        root.addView(body);

        // "still free" card
        LinearLayout stillFree = new LinearLayout(activity);
        stillFree.setOrientation(LinearLayout.HORIZONTAL);
        stillFree.setGravity(Gravity.CENTER_VERTICAL);
        int cardPadH = Math.round(14 * dp);
        int cardPadV = Math.round(12 * dp);
        stillFree.setPadding(cardPadH, cardPadV, cardPadH, cardPadV);
        android.graphics.drawable.GradientDrawable stillFreeBg = new android.graphics.drawable.GradientDrawable();
        stillFreeBg.setColor(ContextCompat.getColor(activity, R.color.narration_bg_surface));
        stillFreeBg.setCornerRadius(14 * dp);
        stillFree.setBackground(stillFreeBg);
        LinearLayout.LayoutParams sfParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        sfParams.topMargin = Math.round(14 * dp);
        stillFree.setLayoutParams(sfParams);

        ImageView sfIcon = new ImageView(activity);
        int iconSize = Math.round(18 * dp);
        sfIcon.setLayoutParams(new LinearLayout.LayoutParams(iconSize, iconSize));
        sfIcon.setImageResource(R.drawable.ic_headphone);
        sfIcon.setColorFilter(ContextCompat.getColor(activity, R.color.narration_accent_dokkaebi),
                PorterDuff.Mode.SRC_IN);
        stillFree.addView(sfIcon);

        TextView sfText = new TextView(activity);
        sfText.setText(R.string.quota_still_free);
        sfText.setTextSize(13);
        sfText.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_primary));
        sfText.setLineSpacing(0, 1.55f);
        LinearLayout.LayoutParams sfTextParams =
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sfTextParams.leftMargin = Math.round(10 * dp);
        sfText.setLayoutParams(sfTextParams);
        stillFree.addView(sfText);
        root.addView(stillFree);

        // "pass" card
        LinearLayout passCard = new LinearLayout(activity);
        passCard.setOrientation(LinearLayout.VERTICAL);
        passCard.setPadding(cardPadH, cardPadH, cardPadH, cardPadH);
        android.graphics.drawable.GradientDrawable passCardBg = new android.graphics.drawable.GradientDrawable();
        passCardBg.setColor(0x14F6A76B); // rgba(246,167,107,0.08)
        passCardBg.setCornerRadius(14 * dp);
        passCardBg.setStroke(Math.round(1 * dp), 0x80F6A76B); // rgba(246,167,107,0.5)
        passCard.setBackground(passCardBg);
        LinearLayout.LayoutParams pcParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        pcParams.topMargin = Math.round(14 * dp);
        passCard.setLayoutParams(pcParams);

        TextView passTitle = new TextView(activity);
        passTitle.setText(R.string.quota_pass_title);
        passTitle.setTextSize(14);
        passTitle.setTextColor(ContextCompat.getColor(activity, R.color.accent_lantern));
        passTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        passCard.addView(passTitle);

        TextView passBody = new TextView(activity);
        passBody.setText(R.string.quota_pass_body);
        passBody.setTextSize(12);
        passBody.setTextColor(ContextCompat.getColor(activity, R.color.text_soft));
        LinearLayout.LayoutParams pbParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        pbParams.topMargin = Math.round(6 * dp);
        passBody.setLayoutParams(pbParams);
        passCard.addView(passBody);
        root.addView(passCard);

        // primary button: 이용권 보기
        MaterialButton viewPassBtn = new MaterialButton(activity);
        viewPassBtn.setText(R.string.quota_view_pass);
        viewPassBtn.setTextSize(16);
        viewPassBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        viewPassBtn.setCornerRadius(Math.round(27 * dp));
        viewPassBtn.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(activity, R.color.narration_text_primary)));
        viewPassBtn.setTextColor(ContextCompat.getColor(activity, R.color.narration_bg_base));
        LinearLayout.LayoutParams vpParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        Math.round(54 * dp));
        vpParams.topMargin = Math.round(14 * dp);
        viewPassBtn.setLayoutParams(vpParams);
        root.addView(viewPassBtn);

        // secondary button: 해설 계속 듣기
        MaterialButton listenBtn = new MaterialButton(activity,
                null, com.google.android.material.R.attr.borderlessButtonStyle);
        listenBtn.setText(R.string.quota_continue_narration);
        listenBtn.setTextSize(16);
        listenBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        listenBtn.setCornerRadius(Math.round(27 * dp));
        listenBtn.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(activity, R.color.narration_bg_surface)));
        listenBtn.setTextColor(ContextCompat.getColor(activity, R.color.narration_text_primary));
        listenBtn.setIcon(ContextCompat.getDrawable(activity, R.drawable.ic_headphone));
        listenBtn.setIconTint(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(activity, R.color.narration_text_primary)));
        listenBtn.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        listenBtn.setIconPadding(Math.round(8 * dp));
        LinearLayout.LayoutParams lbParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        Math.round(54 * dp));
        lbParams.topMargin = Math.round(8 * dp);
        listenBtn.setLayoutParams(lbParams);
        root.addView(listenBtn);

        dialog.setContentView(root);

        viewPassBtn.setOnClickListener(v -> {
            dialog.dismiss();
            if (onViewPass != null) onViewPass.run();
        });
        listenBtn.setOnClickListener(v -> {
            dialog.dismiss();
            if (onContinueListening != null) onContinueListening.run();
        });

        dialog.show();
        return dialog;
    }

    private static void addGap(LinearLayout parent, int dp_value, float dp) {
        View gap = new View(parent.getContext());
        gap.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.round(dp_value * dp)));
        parent.addView(gap);
    }
}
