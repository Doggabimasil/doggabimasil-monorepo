package kr.doggabi.masil;

import kr.doggabi.masil.narration.NarrationActivity;

/** Map entry shares the narration host; entering the map never starts audio. */
public class HomeActivity extends NarrationActivity {
    public static final String EXTRA_GUEST = "guest";
    public static final String EXTRA_NICKNAME = "nickname";

    @Override protected boolean opensNarrationOnEntry() { return false; }
}
