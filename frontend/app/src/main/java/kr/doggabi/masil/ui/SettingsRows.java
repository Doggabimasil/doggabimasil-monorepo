package kr.doggabi.masil.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.Nullable;

/**
 * 설정 탭·설정 하위 화면이 같이 쓰는 카드와 줄.
 *
 * 둥근 카드 안에 [제목·설명 | 오른쪽 값] 줄을 쌓는 모양을 한곳에서 만든다. 화면마다 크기만 다르게 넘긴다.
 */
public final class SettingsRows {
    private final Context context;
    private final float density;
    private int selectable;

    public SettingsRows(Context context) {
        this.context = context;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    public int dp(int value) {
        return Math.round(value * density);
    }

    public TextView label(String text, int sizeSp, @ColorRes int color) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(sizeSp);
        label.setTextColor(context.getColor(color));
        return label;
    }

    /** body 아래에 둥근 카드를 붙인다. */
    public LinearLayout card(LinearLayout body, @ColorRes int color, int verticalPaddingDp, int topMarginDp) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(verticalPaddingDp), dp(16), dp(verticalPaddingDp));
        GradientDrawable background = new GradientDrawable();
        background.setColor(context.getColor(color));
        background.setCornerRadius(dp(18));
        card.setBackground(background);
        add(body, card, topMarginDp);
        return card;
    }

    /**
     * 가로 줄 하나. 왼쪽 세로 칸(제목·설명)을 돌려주고, trailing이 있으면 오른쪽에 붙인다.
     * action이 있으면 누를 수 있는 줄이 된다.
     */
    public LinearLayout row(LinearLayout parent, int minHeightDp, int verticalPaddingDp,
                            @Nullable View trailing, @Nullable Runnable action) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(minHeightDp));
        if (verticalPaddingDp > 0) row.setPadding(0, dp(verticalPaddingDp), 0, dp(verticalPaddingDp));
        if (action != null) {
            row.setBackgroundResource(selectableBackground());
            row.setFocusable(true);
            row.setOnClickListener(view -> action.run());
        }
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        row.addView(column, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (trailing != null) row.addView(trailing, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        add(parent, row, 0);
        return column;
    }

    public void add(LinearLayout parent, View child, int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMarginDp);
        parent.addView(child, params);
    }

    private int selectableBackground() {
        if (selectable == 0) {
            TypedValue value = new TypedValue();
            context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
            selectable = value.resourceId;
        }
        return selectable;
    }
}
