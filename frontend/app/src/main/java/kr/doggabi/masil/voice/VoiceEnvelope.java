package kr.doggabi.masil.voice;

import androidx.annotation.Nullable;

import java.util.Arrays;

/**
 * 인물 목소리 음원(16비트 PCM WAV, 또는 기기 디코더로 푼 OGG/Opus)의 시간별 크기. 화면의 파형이 지금 나오는 소리에 맞춰 움직이게 한다.
 * 음원은 이미 메모리에 있으므로 마이크 권한이나 재생 중 측정 없이 한 번 계산해 두고 재생 위치로 찾는다.
 */
public final class VoiceEnvelope {

    /** 크기 한 칸의 길이. 말소리의 음절 변화(100~200ms)를 따라가기에 충분하다. */
    public static final int STEP_MS = 20;
    /** 이보다 작은 소리(-50dBFS)는 조용한 것으로 본다. */
    private static final double FLOOR_DB = -50;

    private final float[] levels;

    private VoiceEnvelope(float[] levels) {
        this.levels = levels;
    }

    /** @return 16비트 PCM WAV가 아니거나 소리가 없으면 null */
    @Nullable
    public static VoiceEnvelope of(@Nullable byte[] wav) {
        if (wav == null || wav.length < 44 || !tag(wav, 0, "RIFF") || !tag(wav, 8, "WAVE")) return null;
        int channels = 0, rate = 0, bits = 0, format = 0, data = -1, dataEnd = 0;
        for (int at = 12; at + 8 <= wav.length; ) {
            long size = u32(wav, at + 4);
            int body = at + 8;
            if (tag(wav, at, "fmt ") && body + 16 <= wav.length) {
                format = u16(wav, body);
                channels = u16(wav, body + 2);
                rate = (int) u32(wav, body + 4);
                bits = u16(wav, body + 14);
            } else if (tag(wav, at, "data")) {
                data = body;
                // 스트리밍으로 만든 WAV는 길이를 0이나 최댓값으로 적어 두기도 한다: 남은 바이트 전부를 소리로 본다.
                dataEnd = size == 0 || body + size > wav.length ? wav.length : (int) (body + size);
                break;
            }
            long next = body + size + (size & 1);
            if (next <= at || next > wav.length) break;
            at = (int) next;
        }
        if (data < 0 || format != 1 || bits != 16 || channels < 1 || rate < 8000) return null;
        return fromPcm(wav, data, dataEnd, channels, rate);
    }

    /**
     * 압축 음원(OGG/Opus 등)을 기기 디코더로 16비트 PCM으로 풀어 크기를 구한다. 시간이 걸리므로 화면 스레드에서 부르지 않는다.
     * @return 풀 수 없거나 소리가 없으면 null
     */
    @Nullable
    public static VoiceEnvelope decode(java.io.File file) {
        android.media.MediaExtractor extractor = new android.media.MediaExtractor();
        android.media.MediaCodec codec = null;
        try {
            extractor.setDataSource(file.getPath());
            int track = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { track = i; break; }
            }
            if (track < 0) return null;
            extractor.selectTrack(track);
            android.media.MediaFormat format = extractor.getTrackFormat(track);
            int rate = format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE);
            int channels = format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT);
            codec = android.media.MediaCodec.createDecoderByType(format.getString(android.media.MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            java.io.ByteArrayOutputStream pcm = new java.io.ByteArrayOutputStream();
            android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
            boolean inputDone = false;
            for (int guard = 0; guard < 200000; guard++) {
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        java.nio.ByteBuffer buffer = codec.getInputBuffer(in);
                        int size = buffer == null ? -1 : extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 10_000);
                if (out == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    android.media.MediaFormat now = codec.getOutputFormat();
                    rate = now.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE);
                    channels = now.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT);
                } else if (out >= 0) {
                    java.nio.ByteBuffer buffer = codec.getOutputBuffer(out);
                    if (buffer != null && info.size > 0) {
                        byte[] chunk = new byte[info.size];
                        buffer.position(info.offset);
                        buffer.get(chunk);
                        pcm.write(chunk, 0, chunk.length);
                    }
                    codec.releaseOutputBuffer(out, false);
                    if ((info.flags & android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
            byte[] bytes = pcm.toByteArray();
            return channels < 1 || rate < 8000 ? null : fromPcm(bytes, 0, bytes.length, channels, rate);
        } catch (Exception unavailable) {
            return null;
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) { }
                codec.release();
            }
            extractor.release();
        }
    }

    /** 16비트 PCM(little-endian) 구간 [data, dataEnd)의 시간별 크기. */
    @Nullable
    static VoiceEnvelope fromPcm(byte[] wav, int data, int dataEnd, int channels, int rate) {
        int frame = 2 * channels;
        int window = Math.max(1, rate * STEP_MS / 1000);
        int frames = (dataEnd - data) / frame;
        int steps = (frames + window - 1) / window;
        if (steps == 0) return null;
        float[] levels = new float[steps];
        for (int step = 0; step < steps; step++) {
            int from = step * window, to = Math.min(frames, from + window);
            double sum = 0;
            for (int f = from; f < to; f++) {
                int at = data + f * frame;
                for (int c = 0; c < channels; c++) {
                    short sample = (short) ((wav[at + 2 * c] & 0xff) | (wav[at + 2 * c + 1] << 8));
                    sum += (double) sample * sample;
                }
            }
            double rms = Math.sqrt(sum / ((to - from) * channels)) / 32768.0;
            double db = rms <= 0 ? FLOOR_DB : Math.max(FLOOR_DB, 20 * Math.log10(rms));
            levels[step] = (float) ((db - FLOOR_DB) / -FLOOR_DB);
        }
        // 녹음마다 크기가 달라도 파형이 고르게 움직이게, 그 음원에서 큰 축에 드는 소리를 1로 맞춘다.
        float[] sorted = levels.clone();
        Arrays.sort(sorted);
        float loud = sorted[Math.min(sorted.length - 1, (int) (sorted.length * 0.95f))];
        if (loud <= 0.05f) return null;
        for (int i = 0; i < levels.length; i++) levels[i] = Math.min(1f, levels[i] / loud);
        return new VoiceEnvelope(levels);
    }

    /** 재생 위치의 소리 크기(0~1). 음원 밖이면 0. */
    public float at(long positionMs) {
        long step = positionMs / STEP_MS;
        return step < 0 || step >= levels.length ? 0f : levels[(int) step];
    }

    public long durationMs() {
        return (long) levels.length * STEP_MS;
    }

    private static boolean tag(byte[] bytes, int at, String name) {
        for (int i = 0; i < 4; i++) if (bytes[at + i] != name.charAt(i)) return false;
        return true;
    }

    private static int u16(byte[] bytes, int at) {
        return (bytes[at] & 0xff) | ((bytes[at + 1] & 0xff) << 8);
    }

    private static long u32(byte[] bytes, int at) {
        return (bytes[at] & 0xffL) | ((bytes[at + 1] & 0xffL) << 8) | ((bytes[at + 2] & 0xffL) << 16) | ((bytes[at + 3] & 0xffL) << 24);
    }
}
