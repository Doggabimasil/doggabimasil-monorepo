package kr.doggabi.masil.map;

import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.widget.TextView;

import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;

import kr.doggabi.masil.R;

/** Fits alternative buses into the route card while keeping each transfer leg visible. */
public final class TransitChoiceRides extends ChipGroup {
    private record Ride(TextView arrow, List<TextView> badges, TextView more) { }

    private final List<Ride> rides = new ArrayList<>();

    public TransitChoiceRides(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    void addRide(List<TransitVehicleBadges.Badge> badges, boolean subway) {
        TextView arrow = null;
        if (!rides.isEmpty()) {
            arrow = new TextView(getContext());
            arrow.setText("›");
            arrow.setTextSize(16);
            arrow.setTextColor(getContext().getColor(R.color.text_muted));
            TransitVehicleBadges.sizeForRow(arrow);
            addView(arrow);
        }
        List<TextView> views = new ArrayList<>();
        for (var badge : badges) views.add(TransitVehicleBadges.add(this, badge, subway));
        TextView more = null;
        if (!subway && views.size() > 1) {
            more = new TextView(getContext());
            more.setTextSize(13);
            more.setTextColor(getContext().getColor(R.color.text_muted));
            more.setSingleLine(true);
            TransitVehicleBadges.sizeForRow(more);
            more.setVisibility(GONE);
            addView(more);
        }
        rides.add(new Ride(arrow, views, more));
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int spacing = getChipSpacingHorizontal();
        int available = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE : MeasureSpec.getSize(widthMeasureSpec) - getPaddingStart() - getPaddingEnd();
        int width = -spacing;
        int[] visible = new int[rides.size()];
        String[] summaries = new String[rides.size()];
        for (int i = 0; i < rides.size(); i++) {
            Ride ride = rides.get(i);
            visible[i] = ride.badges().size();
            if (ride.arrow() != null) width += naturalWidth(ride.arrow()) + spacing;
            for (TextView badge : ride.badges()) width += naturalWidth(badge) + spacing;
        }

        // When the required legs alone exceed one line, ChipGroup can still wrap them.
        for (int i = rides.size() - 1; i >= 0 && width > available; i--) {
            Ride ride = rides.get(i);
            if (ride.more() == null) continue;
            int summaryWidth = 0;
            while (visible[i] > 1 && width > available) {
                TextView removed = ride.badges().get(--visible[i]);
                int hidden = ride.badges().size() - visible[i];
                String summary = getContext().getString(R.string.route_choice_more_buses, hidden);
                int nextWidth = (int) Math.ceil(ride.more().getPaint().measureText(summary)) + spacing;
                width += nextWidth - summaryWidth - removed.getMeasuredWidth() - spacing;
                summaryWidth = nextWidth;
                summaries[i] = summary;
            }
        }

        for (int i = 0; i < rides.size(); i++) {
            Ride ride = rides.get(i);
            for (int j = 0; j < ride.badges().size(); j++) {
                setShown(ride.badges().get(j), j < visible[i]);
            }
            if (ride.more() != null) {
                String summary = summaries[i];
                if (summary != null && !TextUtils.equals(ride.more().getText(), summary)) ride.more().setText(summary);
                setShown(ride.more(), summary != null);
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private static int naturalWidth(TextView view) {
        view.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
        return view.getMeasuredWidth();
    }

    private static void setShown(TextView view, boolean shown) {
        int visibility = shown ? VISIBLE : GONE;
        if (view.getVisibility() != visibility) view.setVisibility(visibility);
    }
}
