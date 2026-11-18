package kr.doggabi.masil.collection;

import org.junit.Test;
import org.junit.After;
import org.json.JSONObject;
import static org.junit.Assert.*;
import java.nio.file.*;
import java.nio.*;
import java.security.MessageDigest;

public class ListeningBundleTest {
    private ListeningBundle real() throws Exception {
        return ListeningBundle.parse(new String(Files.readAllBytes(Path.of("src/main/assets/collection/jeongneung-listening-bundle.json")), java.nio.charset.StandardCharsets.UTF_8));
    }
    private ListeningBundle small(String version) throws Exception {
        return ListeningBundle.parse("{\"storyId\":\"JEONGNEUNG-01\",\"version\":\""+version+"\",\"totalDurationMs\":2000,\"tracks\":[{\"trackId\":\"base\",\"durationMs\":1000,\"offsetMs\":0},{\"trackId\":\"topic\",\"durationMs\":1000,\"offsetMs\":1000}]}");
    }
    private void play(ListeningTracker t, ListeningBundle b, String id, long end) {
        long duration=b.track(id).durationMs;
        for(long p=0;p<=end;p+=250)t.bundleProgress(b,id,p,duration);
        t.bundleProgress(b,id,end,duration);
    }
    @After public void clear() { ListeningTracker.resetAll(); }

    @Test public void metadataMatchesEveryPackagedAudioAndActualWaveDuration() throws Exception {
        var json=new JSONObject(new String(Files.readAllBytes(Path.of("src/main/assets/collection/jeongneung-listening-bundle.json")), java.nio.charset.StandardCharsets.UTF_8));
        var b=real();assertEquals(7,b.trackCount());assertTrue(b.totalDurationMs > 0);
        var tracks=json.getJSONArray("tracks");
        for(int i=0;i<tracks.length();i++) {
            var track=tracks.getJSONObject(i);
            byte[] wav=Files.readAllBytes(Path.of("src/main/assets",track.getString("audioAsset")));
            assertEquals(track.getString("audioSha256"),java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(wav)));
            ByteBuffer buffer=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
            int byteRate=0;long dataBytes=-1;
            for(int p=12;p+8<=wav.length;) {
                String name=new String(wav,p,4,java.nio.charset.StandardCharsets.US_ASCII);
                int length=buffer.getInt(p+4);
                if(name.equals("fmt "))byteRate=buffer.getInt(p+16);
                if(name.equals("data")){dataBytes=Integer.toUnsignedLong(length);break;}
                p+=8+length+(length&1);
            }
            assertTrue(byteRate>0 && dataBytes>0);
            assertEquals(track.getLong("durationMs"),dataBytes*1000/byteRate);
        }
    }
    @Test public void everySiteBundleMatchesItsPackagedAudioAndTheServerCopy() throws Exception {
        for(String story:new String[]{"JEONGNEUNG-01","UIREUNG-01","SIMWOOJANG-01"}) {
            String asset=ListeningBundle.assetPath(story);
            assertNotNull(asset);
            byte[] app=Files.readAllBytes(Path.of("src/main/assets",asset));
            byte[] server=Files.readAllBytes(Path.of("../../backend/src/main/resources",asset));
            assertArrayEquals(story,app,server);
            var b=ListeningBundle.parse(new String(app,java.nio.charset.StandardCharsets.UTF_8));
            assertEquals(story,b.storyId);assertEquals(7,b.trackCount());
            var tracks=new JSONObject(new String(app,java.nio.charset.StandardCharsets.UTF_8)).getJSONArray("tracks");
            for(int i=0;i<tracks.length();i++) {
                byte[] wav=Files.readAllBytes(Path.of("src/main/assets",tracks.getJSONObject(i).getString("audioAsset")));
                assertEquals(tracks.getJSONObject(i).getString("audioSha256"),
                        java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(wav)));
            }
        }
        assertNull(ListeningBundle.assetPath("demo-jeongneung-story"));
        assertNull(ListeningBundle.assetPath(null));
    }
    @Test public void basicOnlyAndRepeatingItNeverUnlocksCollection() throws Exception {
        ListeningBundle b=real();ListeningTracker t=new ListeningTracker();
        play(t,b,"JEONGNEUNG-01",b.track("JEONGNEUNG-01").durationMs);
        long heard=t.coveredMs();assertEquals(b.track("JEONGNEUNG-01").durationMs,heard);assertEquals((int)(heard * 100 / b.totalDurationMs),t.percent());assertFalse(t.eligible());
        play(t,b,"JEONGNEUNG-01",b.track("JEONGNEUNG-01").durationMs);
        assertEquals(heard,t.coveredMs());assertFalse(t.eligible());
    }
    @Test public void differentAudioWithTheSameLocalTimesCountsSeparately() throws Exception {
        ListeningBundle b=small("v1");ListeningTracker t=new ListeningTracker();
        play(t,b,"base",1000);play(t,b,"topic",600);
        assertEquals(1600,t.coveredMs());assertEquals(80,t.percent());assertTrue(t.eligible());
        play(t,b,"topic",600);assertEquals(1600,t.coveredMs());
    }
    @Test public void switchesDoNotCountUnplayedGapsEvenAcrossAdjacentTrackBoundaries() throws Exception {
        ListeningBundle b=small("v1");ListeningTracker t=new ListeningTracker();
        play(t,b,"base",900);
        t.bundleProgress(b,"topic",100,1000);
        assertEquals(900,t.coveredMs());
        t.bundleProgress(b,"topic",350,1000);assertEquals(1150,t.coveredMs());
    }
    @Test public void seekingOverTheWholeTrackDoesNotCountIt() throws Exception {
        ListeningBundle b=real();ListeningTracker t=new ListeningTracker();
        long duration=b.track("jn_topic_01").durationMs;
        t.bundleProgress(b,"jn_topic_01",0,duration);
        t.bundleProgress(b,"jn_topic_01",duration,duration);
        assertEquals(0,t.coveredMs());assertFalse(t.eligible());
    }
    @Test public void fullBundleIsExactlyOneHundredPercentAndRepeatsDoNotIncreaseIt() throws Exception {
        ListeningBundle b=real();ListeningTracker t=new ListeningTracker();
        for(String id:new String[]{"JEONGNEUNG-01","jn_topic_01","jn_topic_02","jn_topic_03","jn_topic_04","jn_topic_05","jn_topic_06"})play(t,b,id,b.track(id).durationMs);
        assertEquals(b.totalDurationMs,t.coveredMs());assertEquals(100,t.percent());
        play(t,b,"jn_topic_06",b.track("jn_topic_06").durationMs);assertEquals(b.totalDurationMs,t.coveredMs());
    }
    @Test public void malformedUnknownOrMismatchedTrackNeverCreatesProgress() throws Exception {
        ListeningBundle b=small("v1");ListeningTracker t=new ListeningTracker();
        t.bundleProgress(b,"unknown",100,1000);t.bundleProgress(b,"base",100,99999);
        assertEquals(0,t.coveredMs());
        String malformed="{\"storyId\":\"s\",\"version\":\"v\",\"totalDurationMs\":1000,\"tracks\":[{\"trackId\":\"a\",\"durationMs\":1000,\"offsetMs\":99}]}";
        assertThrows(org.json.JSONException.class,()->ListeningBundle.parse(malformed));
    }
    @Test public void contentVersionChangeDropsOldTimelineInsteadOfReinterpretingIt() throws Exception {
        ListeningTracker t=new ListeningTracker();play(t,small("v1"),"base",1000);
        t.bundleProgress(small("v2"),"base",0,1000);assertEquals(0,t.coveredMs());
    }
    @Test public void sameSessionKeepsProgressAcrossTopicsButAnotherUserDoesNot() throws Exception {
        ListeningBundle b=small("v1");Object vm=new Object();
        for(int p=0;p<=1000;p+=250)ListeningTracker.onBundleProgress(vm,"u1",b.storyId,b,"base",p,1000);
        var first=ListeningTracker.current("u1",b.storyId);
        ListeningTracker.onBundleProgress(vm,"u1",b.storyId,b,"topic",0,1000);
        ListeningTracker.onBundleProgress(vm,"u1",b.storyId,b,"topic",500,1000);
        assertSame(first,ListeningTracker.current("u1",b.storyId));assertEquals(75,first.percent());
        ListeningTracker.onBundleProgress(vm,"u2",b.storyId,b,"topic",500,1000);
        assertNull(ListeningTracker.current("u1",b.storyId));assertEquals(0,ListeningTracker.current("u2",b.storyId).percent());
    }
}
