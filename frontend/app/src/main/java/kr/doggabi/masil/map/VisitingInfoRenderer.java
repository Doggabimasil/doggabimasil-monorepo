package kr.doggabi.masil.map;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import java.util.List;
import kr.doggabi.masil.R;
import org.json.JSONException;

/** Readable, wrapping tables and notes; values remain sourced from the visitor data model. */
final class VisitingInfoRenderer {
    private final LinearLayout body;
    private final Context context;
    private VisitingInfoRenderer(LinearLayout body) { this.body = body; context = body.getContext(); }
    static void render(LinearLayout body, SiteVisitingInfo info, boolean fee, int month) throws JSONException {
        VisitingInfoRenderer renderer = new VisitingInfoRenderer(body);
        body.removeAllViews();
        if (fee) renderer.fees(info); else renderer.hours(info, month);
    }
    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value); view.setTextSize(size); view.setTextColor(ContextCompat.getColor(context, color));
        view.setLineSpacing(dp(3), 1);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }
    private void heading(String title) {
        TextView view = text(title, 16, R.color.text_primary, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = body.getChildCount() == 0 ? 0 : dp(24); lp.bottomMargin = dp(10);
        body.addView(view, lp);
    }
    private LinearLayout card() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL); card.setBackgroundResource(R.drawable.bg_visiting_card);
        card.setPadding(dp(14), dp(4), dp(14), dp(4));
        body.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }
    private void divider(LinearLayout parent) {
        View line = new View(context); line.setBackgroundColor(ContextCompat.getColor(context, R.color.border_default));
        parent.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }
    private void rows(LinearLayout card, List<SiteVisitingInfo.FeeRow> rows, boolean highlight) {
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) divider(card);
            SiteVisitingInfo.FeeRow item = rows.get(i);
            LinearLayout row = new LinearLayout(context); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(12), 0, dp(12));
            TextView label = text(item.label, 13, R.color.text_soft, false);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1);
            labelParams.setMarginEnd(dp(12)); row.addView(label, labelParams);
            LinearLayout values = new LinearLayout(context); values.setOrientation(LinearLayout.VERTICAL);
            values.addView(text(item.value, highlight ? 18 : 14,
                    highlight ? R.color.accent_dokkaebi : R.color.text_primary, highlight));
            if (!item.detail.isEmpty()) {
                TextView detail = text(item.detail, 12, R.color.text_muted, false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(5);
                values.addView(detail, lp);
            }
            row.addView(values, new LinearLayout.LayoutParams(0, -2, 2.4f));
            card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }
    private void note(String title, String value) {
        heading(title);
        LinearLayout card = card();
        TextView view = text(value, 14, R.color.text_soft, false);
        view.setPadding(0, dp(10), 0, dp(10));
        card.addView(view);
    }
    private void fees(SiteVisitingInfo info) throws JSONException {
        heading(context.getString(R.string.visiting_heading_fees)); rows(card(), VisitingInfoText.feeRows(context, info), true);
        List<SiteVisitingInfo.FeeRow> free = VisitingInfoText.freeRows(context, info);
        if (!free.isEmpty()) {
            heading(context.getString(R.string.visiting_heading_free)); rows(card(), free, false);
            note(context.getString(R.string.visiting_heading_proof), VisitingInfoText.data(context, info.feeProof()));
        }
    }
    private void hours(SiteVisitingInfo info, int month) {
        heading(context.getString(R.string.visiting_heading_hours));
        TextView hint = text(context.getString(R.string.visiting_hours_hint, VisitingInfoText.month(context, month)), 12, R.color.text_muted, false);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2); hintParams.bottomMargin = dp(12);
        body.addView(hint, hintParams);
        LinearLayout table = card();
        timeRow(table, context.getString(R.string.visiting_column_period), context.getString(R.string.visiting_column_hours),
                context.getString(R.string.visiting_column_last_entry), false, true);
        SiteVisitingInfo.Season current = info.season(month);
        for (SiteVisitingInfo.Season season : info.seasons) {
            divider(table);
            boolean selected = season == current;
            timeRow(table, VisitingInfoText.data(context, season.label) + (selected ? "\n" + context.getString(R.string.visiting_current) : ""),
                    season.open + "–" + season.close,
                    season.lastEntry == null ? context.getString(R.string.visiting_no_last_entry) : season.lastEntry, selected, false);
        }
        heading(context.getString(R.string.visiting_heading_closed));
        rows(card(), java.util.Collections.singletonList(new SiteVisitingInfo.FeeRow(context.getString(R.string.visiting_regular_closure),
                VisitingInfoText.data(context, info.regularClosure), "")), true);
        if (!info.holidayException.isEmpty()) {
            note(context.getString(R.string.visiting_heading_holiday), VisitingInfoText.data(context, info.holidayException));
        }
    }
    private void timeRow(LinearLayout table, String period, String hours, String cutoff, boolean selected, boolean header) {
        LinearLayout row = new LinearLayout(context); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(12), dp(4), dp(12));
        if (selected) row.setBackgroundResource(R.drawable.bg_visiting_current);
        String[] values = {period, hours, cutoff}; float[] weights = {1.2f, 1.2f, 1};
        for (int i = 0; i < values.length; i++) {
            TextView cell = text(values[i], header ? 12 : 13, selected ? R.color.accent_dokkaebi
                    : header ? R.color.text_muted : R.color.text_primary, selected);
            cell.setPadding(dp(3), 0, dp(3), 0);
            row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weights[i]));
        }
        table.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }
}
