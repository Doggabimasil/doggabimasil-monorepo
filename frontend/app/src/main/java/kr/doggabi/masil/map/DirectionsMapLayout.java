package kr.doggabi.masil.map;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.transition.ChangeBounds;
import android.transition.Transition;
import android.transition.TransitionListenerAdapter;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.transition.TransitionValues;
import android.transition.Visibility;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.naver.maps.map.NaverMap;

import java.util.function.IntSupplier;

import kr.doggabi.masil.R;
import kr.doggabi.masil.databinding.ActivitySiteDirectionsBinding;

final class DirectionsMapLayout {
    private final ActivitySiteDirectionsBinding binding;
    private final boolean landscape;
    private final Rect mapPadding = new Rect(-1, -1, -1, -1);
    private final Runnable viewportUpdate = this::updateViewport;
    private NaverMap map;
    private boolean mapExpanded, guiding, hasRoute, summaryHidden, viewportUpdatePosted, disposed;
    private int guidePeekHeight;

    DirectionsMapLayout(ActivitySiteDirectionsBinding binding) {
        this.binding = binding;
        Configuration configuration = binding.getRoot().getResources().getConfiguration();
        landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE;
        configureOverlayLayout(configuration);

        View.OnLayoutChangeListener resize = (v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (l != oldL || t != oldT || r != oldR || b != oldB) scheduleViewportUpdate();
        };
        binding.getRoot().addOnLayoutChangeListener(resize);
        binding.routeHeader.addOnLayoutChangeListener(resize);
        binding.drivingInstructionCard.addOnLayoutChangeListener(resize);
        binding.routeTopPanel.addOnLayoutChangeListener(resize);
        binding.routeModeTabs.addOnLayoutChangeListener(resize);
        binding.routeBottomPanel.addOnLayoutChangeListener(resize);
        binding.routeResultCard.addOnLayoutChangeListener(resize);
    }

    boolean isExpanded() {
        return mapExpanded;
    }

    boolean isLandscape() {
        return landscape;
    }

    void attachMap(NaverMap map) {
        this.map = map;
        updateViewport();
    }

    void setGuidePeekHeight(int height) {
        guidePeekHeight = height;
        updateViewport();
    }

    void setHasRoute(boolean hasRoute) {
        this.hasRoute = hasRoute;
        updateSummaryVisibility();
    }

    void setSummaryHidden(boolean hidden) {
        if (summaryHidden == hidden) return;
        summaryHidden = hidden;
        updateSummaryVisibility();
    }

    void dispose() {
        disposed = true;
        binding.getRoot().removeCallbacks(viewportUpdate);
        map = null;
    }

    private void scheduleViewportUpdate() {
        if (viewportUpdatePosted || disposed) return;
        viewportUpdatePosted = binding.getRoot().post(viewportUpdate);
    }

    void togglePanels() {
        TransitionManager.endTransitions(binding.getRoot());
        mapExpanded = !mapExpanded;
        TransitionSet transition = new TransitionSet()
                .addTransition(new PanelSlide(-1, this::topSlideDistance, binding.routeTopPanel)
                        .addTarget(binding.routeTopPanel).addTarget(binding.routeTopBackdrop))
                .addTransition(new PanelSlide(1, () -> Math.max(binding.routeBottomPanel.getHeight(),
                        binding.routeBottomBackdrop.getHeight()), null)
                        .addTarget(binding.routeBottomPanel).addTarget(binding.routeBottomBackdrop))
                .addTransition(new ChangeBounds().addTarget(binding.routeResultCard)
                        .addTarget(binding.routeModeTabs).addTarget(binding.routeMapControls));
        transition.setDuration(220);
        boolean expanded = mapExpanded;
        transition.addListener(new TransitionListenerAdapter() {
            @Override public void onTransitionEnd(Transition finished) {
                if (mapExpanded == expanded && !guiding) scheduleViewportUpdate();
            }
        });
        TransitionManager.beginDelayedTransition(binding.getRoot(), transition);
        int visibility = mapExpanded ? View.GONE : View.VISIBLE;
        binding.routeTopPanel.setVisibility(visibility);
        binding.routeBottomPanel.setVisibility(visibility);
        binding.routeTopBackdrop.setVisibility(visibility);
        binding.routeBottomBackdrop.setVisibility(visibility);
        updateSummaryVisibility();
        positionMapControls();
        binding.routeMapHost.setContentDescription(binding.getRoot().getContext().getString(mapExpanded
                ? R.string.directions_restore_panels : R.string.directions_expand_map));
        updateViewport();
    }

    private int topSlideDistance() {
        return Math.max(0, binding.routeTopBackdrop.getLayoutParams().height - headerBackdropEdge());
    }

    private int headerBackdropEdge() {
        return binding.routeHeader.getBottom() + dp(8);
    }

    private final class PanelSlide extends Visibility {
        private final int direction;
        private final IntSupplier distance;
        private final View clippedPanel;

        PanelSlide(int direction, IntSupplier distance, View clippedPanel) {
            this.direction = direction;
            this.distance = distance;
            this.clippedPanel = clippedPanel;
        }

        @Override public Animator onAppear(ViewGroup root, View view, TransitionValues start, TransitionValues end) {
            return slide(view, direction * distance.getAsInt(), 0);
        }

        @Override public Animator onDisappear(ViewGroup root, View view, TransitionValues start, TransitionValues end) {
            return slide(view, 0, direction * distance.getAsInt());
        }

        private Animator slide(View view, float from, float to) {
            view.setTranslationY(from);
            ObjectAnimator animator = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, from, to);
            if (view == clippedPanel) {
                // Clip in the panel's local coordinates as it moves behind the stationary header.
                int edge = Math.min(view.getTop(), headerBackdropEdge());
                Rect clip = new Rect(0, 0, view.getWidth(), view.getHeight());
                clip.top = Math.min(clip.bottom, Math.max(0, Math.round(edge - view.getTop() - from)));
                view.setClipBounds(clip);
                animator.addUpdateListener(frame -> {
                    float offset = (float) frame.getAnimatedValue();
                    clip.top = Math.min(clip.bottom, Math.max(0, Math.round(edge - view.getTop() - offset)));
                    view.setClipBounds(clip);
                });
            }
            animator.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    view.setTranslationY(0);
                    if (view == clippedPanel) view.setClipBounds(null);
                }
            });
            return animator;
        }
    }

    private void configureOverlayLayout(Configuration configuration) {
        if (landscape) {
            int width = dp(Math.min(330, configuration.screenWidthDp * 42 / 100));
            setPanelWidth(binding.routeTopPanel, width, 0f);
            setPanelWidth(binding.routeModeTabs, width, 0f);
            setPanelWidth(binding.routeBottomPanel, width, 1f);
            setPanelWidth(binding.routeResultCard, width, 1f);
            ConstraintLayout.LayoutParams controls = (ConstraintLayout.LayoutParams) binding.routeMapControls.getLayoutParams();
            controls.topToBottom = R.id.routeHeader;
            binding.routeMapControls.setLayoutParams(controls);
        }
        if (landscape || configuration.screenHeightDp < 620) {
            ConstraintLayout.LayoutParams instruction =
                    (ConstraintLayout.LayoutParams) binding.drivingInstructionCard.getLayoutParams();
            instruction.topToBottom = R.id.routeMapControls;
            instruction.endToStart = ConstraintLayout.LayoutParams.UNSET;
            instruction.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID;
            binding.drivingInstructionCard.setLayoutParams(instruction);
            binding.routeMapControls.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < binding.routeMapControls.getChildCount(); i++) {
                View control = binding.routeMapControls.getChildAt(i);
                LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) control.getLayoutParams();
                params.bottomMargin = 0;
                params.setMarginEnd(i == binding.routeMapControls.getChildCount() - 1 ? 0 : dp(6));
                control.setLayoutParams(params);
            }
        }
    }

    private static void setPanelWidth(View panel, int width, float bias) {
        ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) panel.getLayoutParams();
        params.matchConstraintMaxWidth = width;
        params.horizontalBias = bias;
        panel.setLayoutParams(params);
    }

    void updateViewport() {
        if (viewportUpdatePosted) {
            binding.getRoot().removeCallbacks(viewportUpdate);
            viewportUpdatePosted = false;
        }
        if (disposed) return;
        View content = binding.routeContent;
        if (content.getHeight() == 0) return;
        setBackdropSize(binding.routeHeaderBackdrop, ViewGroup.LayoutParams.MATCH_PARENT, headerBackdropEdge());
        if (!guiding && !mapExpanded) updatePanelBackdrops(content);

        // The renderer stays edge-to-edge. Padding only reserves room for route fitting and map attribution.
        int left = content.getPaddingLeft();
        int right = content.getPaddingRight();
        int top = content.getPaddingTop();
        int bottom = content.getPaddingBottom();
        if (guiding) {
            top = headerBackdropEdge();
            if (binding.drivingInstructionCard.getVisibility() == View.VISIBLE) {
                top = Math.max(top, binding.drivingInstructionCard.getBottom() + dp(8));
            }
            bottom = Math.max(content.getPaddingBottom(),
                    Math.min(guidePeekHeight + dp(8), content.getHeight() - top - dp(96)));
        } else if (landscape) {
            if (!mapExpanded) {
                int side = content.getWidth() / 4;
                left += side;
                right += side;
            }
        } else {
            top = binding.routeModeTabs.getBottom() + dp(8);
            if (binding.routeResultCard.getVisibility() == View.VISIBLE && binding.routeResultCard.getTop() > top) {
                bottom = content.getHeight() - binding.routeResultCard.getTop() + dp(8);
            }
            bottom = Math.max(content.getPaddingBottom(), Math.min(bottom, content.getHeight() - top - dp(96)));
        }

        View preview = binding.routePreviewMap;
        if (preview.getPaddingLeft() != left || preview.getPaddingTop() != top
                || preview.getPaddingRight() != right || preview.getPaddingBottom() != bottom) {
            preview.setPadding(left, top, right, bottom);
        }
        if (map != null && (mapPadding.left != left || mapPadding.top != top
                || mapPadding.right != right || mapPadding.bottom != bottom)) {
            mapPadding.set(left, top, right, bottom);
            map.setContentPadding(left, top, right, bottom);
        }
    }

    private void updatePanelBackdrops(View content) {
        View top = binding.routeTopPanel;
        View bottom = binding.routeBottomPanel;
        if (top.getHeight() == 0) return;

        int primaryGap = dp(12);
        int topEdge = top.getBottom() + primaryGap;
        View firstAction = binding.routeChoices.getVisibility() == View.VISIBLE ? binding.routeChoices : binding.routePrimary.getVisibility() == View.VISIBLE
                ? binding.routePrimary : binding.routePreviewOpen;
        LinearLayout.LayoutParams action = (LinearLayout.LayoutParams) firstAction.getLayoutParams();
        int bottomEdge = firstAction.getVisibility() == View.VISIBLE
                ? bottom.getTop() + action.topMargin / 2 : content.getHeight();
        int topWidth = landscape ? top.getWidth() + dp(32) + content.getPaddingStart() : ViewGroup.LayoutParams.MATCH_PARENT;
        int bottomWidth = landscape ? bottom.getWidth() + dp(32) + content.getPaddingEnd() : ViewGroup.LayoutParams.MATCH_PARENT;
        setBackdropSize(binding.routeTopBackdrop, topWidth, topEdge);
        setBackdropSize(binding.routeBottomBackdrop, bottomWidth, content.getHeight() - bottomEdge);
    }

    private static void setBackdropSize(View backdrop, int width, int height) {
        ViewGroup.LayoutParams params = backdrop.getLayoutParams();
        int visibleHeight = Math.max(0, height);
        if (params.width != width || params.height != visibleHeight) {
            params.width = width;
            params.height = visibleHeight;
            backdrop.setLayoutParams(params);
        }
    }

    void setGuiding(boolean guiding) {
        this.guiding = guiding;
        int overview = guiding ? View.GONE : View.VISIBLE;
        binding.routeTopPanel.setVisibility(overview);
        binding.routeModeTabs.setVisibility(overview);
        binding.routeBottomPanel.setVisibility(overview);
        binding.routeTopBackdrop.setVisibility(overview);
        binding.routeBottomBackdrop.setVisibility(overview);
        updateSummaryVisibility();
        positionMapControls();
        binding.routeHeaderTitle.setText(guiding ? R.string.directions_guidance : R.string.directions_title);
        binding.routeBack.setContentDescription(binding.getRoot().getContext().getString(guiding ? R.string.directions_end_guidance : R.string.route_back));
        binding.routeMapHost.setContentDescription(guiding ? binding.getRoot().getContext().getString(R.string.directions_guidance)
                : binding.getRoot().getContext().getString(R.string.directions_expand_map));
    }

    private void positionMapControls() {
        ConstraintLayout.LayoutParams controls = (ConstraintLayout.LayoutParams) binding.routeMapControls.getLayoutParams();
        controls.topToBottom = guiding || landscape ? R.id.routeHeader : R.id.routeModeTabs;
        controls.topMargin = dp(guiding ? 24 : 10);
        binding.routeMapControls.setLayoutParams(controls);
    }

    private void updateSummaryVisibility() {
        boolean keepSummary = !guiding && !summaryHidden && (!mapExpanded || hasRoute);
        binding.routeResultCard.setVisibility(keepSummary ? View.VISIBLE : View.GONE);
    }

    private int dp(int value) {
        return Math.round(value * binding.getRoot().getResources().getDisplayMetrics().density);
    }
}
