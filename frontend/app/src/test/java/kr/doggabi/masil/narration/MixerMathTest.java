package kr.doggabi.masil.narration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class MixerMathTest {

    private static final long[][] SPEECH = {{1500, 4000}, {6000, 9000}};

    @Test
    public void ducksDuringSpeechWithLookaheadAndHold() {
        assertFalse(MixerMath.speechActive(0, SPEECH));          // 앞 여백: 배경음 크게
        assertTrue(MixerMath.speechActive(1400, SPEECH));        // 말 시작 직전 미리 줄임
        assertTrue(MixerMath.speechActive(3000, SPEECH));
        assertTrue(MixerMath.speechActive(4300, SPEECH));        // 짧은 숨에는 그대로 유지
        assertFalse(MixerMath.speechActive(5000, SPEECH));       // 문단 사이 쉼: 다시 올라옴
        assertFalse(MixerMath.speechActive(20000, SPEECH));
        assertFalse(MixerMath.speechActive(100, null));
    }

    @Test
    public void bgmTargetRespectsSettings() {
        AudioSettings.Levels on = new AudioSettings.Levels(true, true, 1f, 1f, 1f, 1f);
        float full = MixerMath.bgmTarget(on, false);
        float ducked = MixerMath.bgmTarget(on, true);
        assertTrue(ducked < full * 0.3f);
        AudioSettings.Levels off = new AudioSettings.Levels(false, true, 1f, 1f, 1f, 1f);
        assertEquals(0f, MixerMath.bgmTarget(off, false), 0f);
        AudioSettings.Levels quiet = new AudioSettings.Levels(true, false, 0.5f, 0.8f, 1f, 1f);
        assertEquals(full * 0.5f, MixerMath.bgmTarget(quiet, false), 1e-6);
        assertEquals(0f, MixerMath.sfxVolume(quiet), 0f);
        assertEquals(0.4f, MixerMath.narrationVolume(quiet), 1e-6);
    }

    @Test
    public void cuesFireOnceWhenCrossedButNotOnSeek() {
        NarrationTopic.SfxCue start = new NarrationTopic.SfxCue(100, "palace_tone");
        NarrationTopic.SfxCue mid = new NarrationTopic.SfxCue(5000, "wind");
        List<NarrationTopic.SfxCue> cues = Arrays.asList(start, mid);
        assertEquals(Arrays.asList(start), MixerMath.cuesCrossed(-1, 150, cues));   // 처음 시작
        assertTrue(MixerMath.cuesCrossed(150, 400, cues).isEmpty());
        assertEquals(Arrays.asList(mid), MixerMath.cuesCrossed(4960, 5000, cues));
        assertTrue(MixerMath.cuesCrossed(1000, 15000, cues).isEmpty());             // +15초 이동은 건너뜀
        assertTrue(MixerMath.cuesCrossed(6000, 4000, cues).isEmpty());              // 뒤로 이동
        assertTrue(MixerMath.cuesCrossed(-1, 60000, cues).isEmpty());               // 중간에서 이어 듣기
    }

    @Test
    public void approachConvergesSmoothly() {
        float v = 0f;
        for (int i = 0; i < 10; i++) v = MixerMath.approach(v, 1f, 40, 600);
        assertTrue(v > 0.3f && v < 0.6f);   // 0.4초 뒤 아직 페이드 인 중
        for (int i = 0; i < 200; i++) v = MixerMath.approach(v, 1f, 40, 600);
        assertEquals(1f, v, 0f);
        assertEquals(0.5f, MixerMath.approach(0.2f, 0.5f, 40, 0), 0f);
    }
}
