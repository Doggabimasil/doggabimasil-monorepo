package kr.doggabi.masil.map;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/** Wraps variable-height information pills using the tallest item on each row. */
public final class InfoPillLayout extends ViewGroup {
    private final int gap;
    public InfoPillLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        gap = Math.round(8 * getResources().getDisplayMetrics().density);
    }
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int limit = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE
                : Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        int x = 0, y = 0, rowHeight = 0, maxWidth = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            measureChildWithMargins(child, widthSpec, 0, heightSpec, 0);
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            int width = child.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
            int height = child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            if (x > 0 && (long) x + gap + width > limit) {
                maxWidth = Math.max(maxWidth, x); x = 0; y += rowHeight + gap; rowHeight = 0;
            }
            if (x > 0) x += gap;
            x += width; rowHeight = Math.max(rowHeight, height);
        }
        maxWidth = Math.max(maxWidth, x);
        setMeasuredDimension(resolveSize(maxWidth + getPaddingLeft() + getPaddingRight(), widthSpec),
                resolveSize(y + rowHeight + getPaddingTop() + getPaddingBottom(), heightSpec));
    }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int limit = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = getPaddingTop(), rowHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            int width = child.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
            int height = child.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            if (x > 0 && x + gap + width > limit) { x = 0; y += rowHeight + gap; rowHeight = 0; }
            if (x > 0) x += gap;
            int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL
                    ? r - l - getPaddingRight() - x - lp.rightMargin - child.getMeasuredWidth()
                    : getPaddingLeft() + x + lp.leftMargin;
            child.layout(left, y + lp.topMargin, left + child.getMeasuredWidth(), y + lp.topMargin + child.getMeasuredHeight());
            x += width; rowHeight = Math.max(rowHeight, height);
        }
    }
    @Override protected LayoutParams generateDefaultLayoutParams() { return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); }
    @Override public LayoutParams generateLayoutParams(AttributeSet attrs) { return new MarginLayoutParams(getContext(), attrs); }
    @Override protected LayoutParams generateLayoutParams(LayoutParams p) { return new MarginLayoutParams(p); }
    @Override protected boolean checkLayoutParams(LayoutParams p) { return p instanceof MarginLayoutParams; }
}
