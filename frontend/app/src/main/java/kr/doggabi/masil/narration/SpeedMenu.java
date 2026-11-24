package kr.doggabi.masil.narration;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.util.Arrays;
import java.util.function.Function;
import java.util.function.IntConsumer;

import kr.doggabi.masil.R;

/**
 * 재생 속도 펼침 목록. 버튼 위에 둥근 카드로 떠서 느린 속도부터 보여 주고, 지금 속도는 도깨비불 색과 체크로 표시한다.
 */
final class SpeedMenu {
    private SpeedMenu() {
    }

    static void show(View anchor, float[] speeds, int selected, Function<Float, String> label, IntConsumer onPick) {
        Context context = anchor.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(6 * density);
        card.setPadding(pad, pad, pad, pad);
        card.setBackgroundResource(R.drawable.bg_speed_menu);
        card.setElevation(12 * density);

        PopupWindow popup = new PopupWindow(card, Math.round(148 * density), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setElevation(12 * density);
        popup.setOutsideTouchable(true);

        float[] order = speeds.clone();
        Arrays.sort(order); // 0.75× → 2.0×
        for (float speed : order) {
            int index = 0;
            while (speeds[index] != speed) index++;
            boolean current = index == selected;
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Math.round(14 * density), 0, Math.round(10 * density), 0);
            row.setBackgroundResource(R.drawable.bg_speed_menu_item);
            row.setSelected(current);
            TextView text = new TextView(context);
            text.setText(label.apply(speed));
            text.setTextSize(15);
            text.setTypeface(null, current ? Typeface.BOLD : Typeface.NORMAL);
            text.setTextColor(context.getColor(current ? R.color.narration_accent_dokkaebi : R.color.narration_text_primary));
            row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ImageView check = new ImageView(context);
            check.setImageResource(R.drawable.ic_check_small);
            check.setColorFilter(context.getColor(R.color.narration_accent_dokkaebi));
            check.setVisibility(current ? View.VISIBLE : View.INVISIBLE);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(check);
            int finalIndex = index;
            row.setOnClickListener(v -> {
                popup.dismiss();
                onPick.accept(finalIndex);
            });
            row.setContentDescription(label.apply(speed));
            row.setSelected(current);
            card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(44 * density)));
        }

        // 버튼 위쪽, 오른쪽 끝을 맞춰 띄운다. 오른쪽 아래 모서리에서 살짝 커지며 나타난다.
        card.measure(View.MeasureSpec.makeMeasureSpec(Math.round(148 * density), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED);
        int x = anchor.getWidth() - Math.round(148 * density);
        int y = -anchor.getHeight() - card.getMeasuredHeight() - Math.round(6 * density);
        popup.showAsDropDown(anchor, x, y);
        card.setPivotX(card.getMeasuredWidth());
        card.setPivotY(card.getMeasuredHeight());
        card.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(kr.doggabi.masil.ui.Motion.ENTER_MS)
                .setInterpolator(new android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).start();
    }
}
