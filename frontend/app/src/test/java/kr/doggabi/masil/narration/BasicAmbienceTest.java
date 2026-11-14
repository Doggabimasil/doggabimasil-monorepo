package kr.doggabi.masil.narration;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BasicAmbienceTest {

    @Test
    public void ambienceFileSitsNextToTheNarrationAudio() {
        assertEquals("narration/jeongneung_01.ambience.json", BasicAmbience.assetFor("narration/jeongneung_01.wav"));
        assertNull(BasicAmbience.assetFor(null));
        assertNull(BasicAmbience.assetFor("narration/jeongneung_01.mp3"));
    }

    @Test
    public void parsesBgmAndSpeechForTheMixer() throws Exception {
        NarrationTopic t = BasicAmbience.parse(
                "{\"bgmAsset\":\"narration/bgm/bgm_hanok.wav\",\"durationMs\":163940,\"speech\":[[1340,1660],[1940,3880]]}",
                "JEONGNEUNG", "narration/jeongneung_01.wav");
        assertEquals("narration/bgm/bgm_hanok.wav", t.bgmAsset);
        assertEquals(163940, t.durationMs);
        assertArrayEquals(new long[]{1940, 3880}, t.speech[1]);
        assertTrue(t.sfxCues.isEmpty());
        assertTrue(MixerMath.speechActive(2000, t.speech));
    }

    @Test
    public void parsesSceneSoundCues() throws Exception {
        NarrationTopic t = BasicAmbience.parse(
                "{\"bgmAsset\":\"narration/bgm/sj_bgm_basic.wav\",\"sfxCues\":[{\"atMs\":100,\"sfx\":\"birds\"},{\"atMs\":99140,\"sfx\":\"door\"}],\"speech\":[]}",
                "SIMWOOJANG", "narration/simwoojang_01.wav");
        assertEquals(2, t.sfxCues.size());
        assertEquals("door", t.sfxCues.get(1).sfx);
        assertEquals(99140, t.sfxCues.get(1).atMs);
    }

    @Test
    public void noBgmMeansNoAmbience() throws Exception {
        assertNull(BasicAmbience.parse("{\"speech\":[]}", "JEONGNEUNG", "narration/jeongneung_01.wav"));
    }
}
