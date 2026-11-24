package kr.doggabi.masil.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class VoiceEnvelopeTest {

    /** 조용한 0.5초 → 큰 소리 0.5초 → 작은 소리 0.5초 → 조용한 0.5초. */
    private static byte[] wav(int rate, int channels, long declaredDataSize) {
        int half = rate / 2;
        ByteBuffer pcm = ByteBuffer.allocate(4 * half * channels * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int part = 0; part < 4; part++) {
            double amplitude = part == 1 ? 12000 : part == 2 ? 1200 : 0;
            for (int i = 0; i < half; i++) {
                short sample = (short) (amplitude * Math.sin(2 * Math.PI * 220 * i / rate));
                for (int c = 0; c < channels; c++) pcm.putShort(sample);
            }
        }
        byte[] data = pcm.array();
        ByteBuffer out = ByteBuffer.allocate(44 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes()).putInt(36 + data.length).put("WAVE".getBytes());
        out.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) channels).putInt(rate)
                .putInt(rate * channels * 2).putShort((short) (channels * 2)).putShort((short) 16);
        out.put("data".getBytes()).putInt((int) declaredDataSize).put(data);
        return out.array();
    }

    @Test
    public void followsTheLoudAndQuietPartsOfTheVoice() {
        VoiceEnvelope envelope = VoiceEnvelope.of(wav(24000, 1, 24000L * 2 * 2));
        assertNotNull(envelope);
        assertEquals(2000, envelope.durationMs());
        assertEquals(0f, envelope.at(250), 0.001f);
        assertTrue("큰 소리", envelope.at(750) > 0.95f);
        float quiet = envelope.at(1250);
        assertTrue("작은 소리는 큰 소리보다 낮고 조용함보다 높다: " + quiet, quiet > 0.3f && quiet < 0.8f);
        assertEquals(0f, envelope.at(1750), 0.001f);
        assertEquals(0f, envelope.at(5000), 0.001f);
        assertEquals(0f, envelope.at(-1), 0.001f);
    }

    @Test
    public void readsStereoAndStreamedFilesWithoutALength() {
        assertTrue(VoiceEnvelope.of(wav(16000, 2, 16000L * 2 * 2 * 2)).at(750) > 0.95f);
        // 길이를 0이나 최댓값으로 적은 스트리밍 WAV도 남은 바이트로 읽는다.
        assertTrue(VoiceEnvelope.of(wav(24000, 1, 0)).at(750) > 0.95f);
        assertTrue(VoiceEnvelope.of(wav(24000, 1, 0xFFFFFFFFL)).at(750) > 0.95f);
    }

    @Test
    public void anythingElseHasNoEnvelope() {
        assertNull(VoiceEnvelope.of(null));
        assertNull(VoiceEnvelope.of(new byte[10]));
        assertNull(VoiceEnvelope.of("ID3 not a wav file at all, just some bytes of another format....".getBytes()));
        byte[] silent = wav(24000, 1, 24000L * 2 * 2);
        java.util.Arrays.fill(silent, 44, silent.length, (byte) 0);
        assertNull("소리가 없는 음원", VoiceEnvelope.of(silent));
        ByteArrayOutputStream cut = new ByteArrayOutputStream();
        cut.write(wav(24000, 1, 24000L * 2 * 2), 0, 30);
        assertNull(VoiceEnvelope.of(cut.toByteArray()));
    }
}
