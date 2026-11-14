package kr.doggabi.masil.narration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import kr.doggabi.masil.site.StoryContent;

/** 심우장 콘텐츠가 실제 파일과 연결되어 있고 정릉과 섞이지 않는지 확인한다. */
public class SimwoojangContentTest {

    private static final Path ASSETS = Paths.get("src/main/assets");

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(ASSETS.resolve(path)), StandardCharsets.UTF_8);
    }

    private static boolean exists(String path) {
        return path != null && Files.isRegularFile(ASSETS.resolve(path));
    }

    @Test
    public void simwoojangStoryUsesItsOwnBundledAudio() {
        StoryContent sj = StoryContent.forSite("SIMWOOJANG");
        assertNotNull(sj);
        assertEquals("SIMWOOJANG-01", sj.storyId);
        assertEquals("한용운", sj.persona);
        assertTrue(exists(sj.audioAsset));
        assertTrue(exists(BasicAmbience.assetFor(sj.audioAsset)));
        assertFalse(sj.audioAsset.equals(StoryContent.jeongneung().audioAsset));
    }

    @Test
    public void sixSimwoojangTopicsHavePlayableFilesAndDistinctMusic() throws Exception {
        NarrationCatalog catalog = NarrationCatalog.parse(read("narration/topics/catalog.json"), SimwoojangContentTest::exists);
        List<NarrationTopic> topics = catalog.forSite("SIMWOOJANG");
        assertEquals(6, topics.size());
        Set<String> bgms = new HashSet<>();
        Set<String> sfx = new HashSet<>(Arrays.asList(AmbientMixer.SFX));
        for (NarrationTopic t : topics) {
            assertTrue(t.narrationId, t.hasAudio());
            assertTrue(t.narrationId, exists(t.scriptAsset));
            assertTrue(t.narrationId, exists(t.bgmAsset));
            assertTrue(t.narrationId, t.speech.length > 0);
            assertFalse(t.sourceReferences.isEmpty());
            for (NarrationTopic.SfxCue cue : t.sfxCues) assertTrue(cue.sfx, sfx.contains(cue.sfx));
            bgms.add(t.bgmAsset);
        }
        JSONObject basic = new JSONObject(read("narration/simwoojang_01.ambience.json"));
        bgms.add(basic.getString("bgmAsset"));
        assertEquals("기본 해설과 6편이 모두 다른 배경음", 7, bgms.size());
        assertEquals(6, catalog.forSite("JEONGNEUNG").size());
        for (NarrationTopic t : catalog.forSite("JEONGNEUNG")) assertFalse(t.bgmAsset.contains("sj_"));
    }
}
