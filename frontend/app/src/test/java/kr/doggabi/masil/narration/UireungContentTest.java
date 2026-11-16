package kr.doggabi.masil.narration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import kr.doggabi.masil.site.SiteStory;
import kr.doggabi.masil.site.StoryContent;

/** 의릉 콘텐츠가 실제 파일과 연결되어 있고 정릉·심우장과 섞이지 않는지 확인한다. */
public class UireungContentTest {

    private static final Path ASSETS = Paths.get("src/main/assets");

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(ASSETS.resolve(path)), StandardCharsets.UTF_8);
    }

    private static boolean exists(String path) {
        return path != null && Files.isRegularFile(ASSETS.resolve(path));
    }

    @Test
    public void uireungStoryUsesItsOwnBundledAudio() {
        StoryContent ur = StoryContent.forSite("UIREUNG");
        assertNotNull(ur);
        assertEquals(SiteStory.UIREUNG_STORY_ID, ur.storyId);
        assertEquals("경종", ur.persona);
        assertEquals("위아래로 놓인 두 봉분", ur.title);
        assertTrue(exists(ur.audioAsset));
        assertTrue(exists(BasicAmbience.assetFor(ur.audioAsset)));
        assertFalse(ur.audioAsset.equals(StoryContent.jeongneung().audioAsset));
        assertFalse(ur.audioAsset.equals(StoryContent.simwoojang().audioAsset));
    }

    @Test
    public void sixUireungTopicsHavePlayableFilesAndSources() throws Exception {
        NarrationCatalog catalog = NarrationCatalog.parse(read("narration/topics/catalog.json"), UireungContentTest::exists);
        List<NarrationTopic> topics = catalog.forSite("UIREUNG");
        assertEquals(6, topics.size());
        Set<String> sfx = new HashSet<>(Arrays.asList(AmbientMixer.SFX));
        Set<String> ids = new HashSet<>();
        for (NarrationTopic t : topics) {
            assertTrue(t.narrationId, t.narrationId.startsWith("ur_"));
            assertTrue(t.narrationId, t.hasAudio());
            assertTrue(t.narrationId, exists(t.scriptAsset));
            assertTrue(t.narrationId, exists(t.bgmAsset));
            assertTrue(t.narrationId, t.speech.length > 0);
            assertFalse(t.narrationId, t.sourceReferences.isEmpty());
            for (NarrationTopic.SfxCue cue : t.sfxCues) assertTrue(cue.sfx, sfx.contains(cue.sfx));
            ids.add(t.narrationId);
        }
        assertEquals(6, ids.size());
        assertEquals(6, catalog.forSite("JEONGNEUNG").size());
        assertEquals(6, catalog.forSite("SIMWOOJANG").size());
    }

    @Test
    public void uireungScriptsDoNotUseArchaicEndings() throws Exception {
        for (NarrationTopic t : NarrationCatalog.parse(read("narration/topics/catalog.json"), UireungContentTest::exists).forSite("UIREUNG")) {
            String script = read(t.scriptAsset);
            assertFalse(t.narrationId, script.contains("옵니다") || script.contains("나이다"));
        }
    }
}
