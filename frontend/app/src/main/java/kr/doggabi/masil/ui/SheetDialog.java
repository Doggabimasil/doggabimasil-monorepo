package kr.doggabi.masil.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDialog;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;

import kr.doggabi.masil.R;

/**
 * 아래에서 올라오는 시트 창. Material의 BottomSheetDialog 대신 쓴다.
 *
 * BottomSheetDialog는 Android 15에서 지원 중단된 Window.setStatusBarColor·setNavigationBarColor를 불러
 * Google Play가 경고한다(최신 Material 1.14.0에도 남아 있다). 이 창은 그 API를 쓰지 않고 같은 동작을 낸다:
 * 내용만큼 올라오고, 아래로 끌거나 바깥을 누르거나 뒤로가기로 닫힌다. 시스템 바 영역은 여백으로 비운다.
 */
public class SheetDialog extends AppCompatDialog {
    private BottomSheetBehavior<FrameLayout> behavior;

    public SheetDialog(@NonNull Context context) {
        super(context, R.style.ThemeOverlay_Masil_Sheet);
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    @Override
    public void setContentView(@NonNull View content) {
        Context context = getContext();
        float density = context.getResources().getDisplayMetrics().density;
        CoordinatorLayout root = new CoordinatorLayout(context);
        View outside = new View(context);
        outside.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        outside.setOnClickListener(v -> cancel());
        root.addView(outside, new CoordinatorLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout sheet = new FrameLayout(context);
        // 내용에 배경이 없을 때 보이는 기본 배경(위쪽만 둥근 표면색). Material 3 시트와 같은 모양이다.
        TypedValue surface = new TypedValue();
        boolean found = context.getTheme().resolveAttribute(
                com.google.android.material.R.attr.colorSurfaceContainerLow, surface, true);
        GradientDrawable background = new GradientDrawable();
        background.setColor(found ? surface.data : context.getColor(R.color.bg_surface));
        float radius = 28 * density;
        background.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        sheet.setBackground(background);
        sheet.setClickable(true); // 시트 위를 눌러도 바깥 누름으로 새지 않게
        sheet.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        behavior = new BottomSheetBehavior<>();
        behavior.setHideable(true);
        behavior.setSkipCollapsed(true);
        behavior.setFitToContents(true);
        behavior.setMaxWidth(Math.round(640 * density));
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override public void onStateChanged(@NonNull View view, int state) {
                if (state == BottomSheetBehavior.STATE_HIDDEN) cancel();
            }

            @Override public void onSlide(@NonNull View view, float offset) {
            }
        });
        CoordinatorLayout.LayoutParams params = new CoordinatorLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.setBehavior(behavior);
        root.addView(sheet, params);

        // 시스템 바 여백은 바깥 틀이 갖는다(시트를 담은 틀 자체에 주면 끌기 동작의 위치 계산이 여백만큼 밀린다).
        FrameLayout frame = new FrameLayout(context);
        frame.setOnClickListener(v -> cancel());
        frame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        super.setContentView(frame);
        // 창이 화면 끝까지 그려지는 기기(Android 15~)에서는 시스템 바·키보드만큼 비운다.
        // AppCompat의 창 틀이 여백 정보를 먼저 가져가므로 창 최상위(decor)에서 받는다.
        Window window = getWindow();
        if (window == null) return;
        ViewCompat.setOnApplyWindowInsetsListener(window.getDecorView(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            frame.setPadding(bars.left, bars.top, bars.right, 0);
            sheet.setPadding(0, 0, 0, Math.max(bars.bottom, ime.bottom));
            return insets;
        });
    }

    /** 끌어서 여닫는 동작. setContentView 뒤에 쓴다. */
    public BottomSheetBehavior<FrameLayout> getBehavior() {
        return behavior;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        setCanceledOnTouchOutside(true);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (behavior != null && behavior.getState() == BottomSheetBehavior.STATE_HIDDEN)
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }
}
