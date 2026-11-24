package kr.doggabi.masil.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** 스트림을 끝까지 읽는 공통 코드. 자산·내부 파일·HTTP 응답이 모두 이것을 쓴다. */
public final class Streams {
    private Streams() {
    }

    public static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
        return out.toByteArray();
    }

    public static String utf8(InputStream in) throws IOException {
        return new String(bytes(in), StandardCharsets.UTF_8);
    }
}
