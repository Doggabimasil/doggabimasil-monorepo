package kr.doggabi.masil.narration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public class NarrationCatalogTest {

    private static final String JSON = "{\"narrations\":["
            + "{\"narrationId\":\"b\",\"siteId\":\"JEONGNEUNG\",\"displayOrder\":2,\"title\":\"둘\",\"scriptAsset\":\"b.txt\","
            + "\"audioAsset\":null,\"durationMs\":1000},"
            + "{\"narrationId\":\"a\",\"siteId\":\"JEONGNEUNG\",\"displayOrder\":1,\"title\":\"하나\",\"description\":\"설명\","
            + "\"category\":\"인물\",\"scriptAsset\":\"a.txt\",\"audioAsset\":\"a.wav\",\"durationMs\":120000,"
            + "\"bgmAsset\":\"bgm.wav\",\"sfxCues\":[{\"atMs\":100,\"sfx\":\"palace_tone\"}],"
            + "\"speech\":[[1500,4000],[4800,9000]],"
            + "\"sourceReferences\":[{\"publisher\":\"국가유산청\",\"title\":\"서울 정릉\",\"url\":\"https://x\"}]},"
            + "{\"narrationId\":\"c\",\"siteId\":\"OTHER\",\"displayOrder\":3,\"title\":\"셋\",\"scriptAsset\":\"c.txt\","
            + "\"audioAsset\":\"missing.wav\",\"durationMs\":5000}"
            + "]}";

    @Test
    public void parsesFieldsAndSortsByDisplayOrder() throws Exception {
        NarrationCatalog catalog = NarrationCatalog.parse(JSON, path -> path.equals("a.wav"));
        List<NarrationTopic> all = catalog.all();
        assertEquals("a", all.get(0).narrationId);
        assertEquals("b", all.get(1).narrationId);
        NarrationTopic a = all.get(0);
        assertEquals("하나", a.title);
        assertEquals("설명", a.description);
        assertEquals("인물", a.category);
        assertEquals(120000, a.durationMs);
        assertEquals("bgm.wav", a.bgmAsset);
        assertEquals(1, a.sfxCues.size());
        assertEquals("palace_tone", a.sfxCues.get(0).sfx);
        assertEquals(2, a.speech.length);
        assertEquals(4800, a.speech[1][0]);
        assertEquals("국가유산청", a.sourceReferences.get(0).publisher);
        assertTrue(a.hasAudio());
    }

    @Test
    public void missingAudioBecomesPendingInsteadOfPlayable() throws Exception {
        NarrationCatalog catalog = NarrationCatalog.parse(JSON, path -> path.equals("a.wav"));
        assertFalse(catalog.find("b").hasAudio());
        // 목록에 경로가 있어도 실제 파일이 없으면 준비 중
        NarrationTopic c = catalog.find("c");
        assertFalse(c.hasAudio());
        assertNull(c.audioAsset);
        assertEquals("셋", c.title);
    }

    @Test
    public void filtersBySite() throws Exception {
        NarrationCatalog catalog = NarrationCatalog.parse(JSON, path -> true);
        assertEquals(2, catalog.forSite("JEONGNEUNG").size());
        assertEquals(1, catalog.forSite("OTHER").size());
        assertNull(catalog.find("zzz"));
    }

    /** 실제 앱에 들어가는 목록 파일이 규칙을 지키는지 확인한다. */
    @Test
    public void shippedCatalogIsConsistent() throws Exception {
        Path assets = Paths.get("src", "main", "assets");
        String json = new String(Files.readAllBytes(assets.resolve(NarrationCatalog.ASSET)), StandardCharsets.UTF_8);
        NarrationCatalog catalog = NarrationCatalog.parse(json, path -> Files.isRegularFile(assets.resolve(path)));
        List<NarrationTopic> topics = catalog.forSite("JEONGNEUNG");
        assertEquals(6, topics.size());
        for (int i = 0; i < topics.size(); i++) {
            NarrationTopic t = topics.get(i);
            assertEquals(i + 1, t.displayOrder);
            assertTrue(t.narrationId, Files.isRegularFile(assets.resolve(t.scriptAsset)));
            assertTrue(t.narrationId, Files.isRegularFile(assets.resolve(t.bgmAsset)));
            assertFalse(t.narrationId, t.sourceReferences.isEmpty());
            assertTrue(t.narrationId, t.durationMs >= 90_000 && t.durationMs <= 180_000);
            if (t.hasAudio()) {
                assertFalse(t.narrationId, t.speech.length == 0);
                for (NarrationTopic.SfxCue cue : t.sfxCues) {
                    assertTrue(cue.sfx, Files.isRegularFile(assets.resolve("narration/sfx/" + cue.sfx + ".wav")));
                    assertTrue(cue.atMs >= 0 && cue.atMs < t.durationMs);
                }
            } else {
                assertTrue(t.sfxCues.isEmpty());
            }
        }
    }
}
