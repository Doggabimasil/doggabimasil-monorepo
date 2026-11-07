package kr.doggabi.masil.narration;

import android.content.Context;
import android.util.AttributeSet;
import androidx.appcompat.widget.AppCompatImageButton;

/** A push-to-talk button that also exposes a normal accessibility click action. */
public final class VoiceMicButton extends AppCompatImageButton {
    public VoiceMicButton(Context context, AttributeSet attrs) { super(context, attrs); }
    @Override public boolean performClick() { return super.performClick(); }
}
