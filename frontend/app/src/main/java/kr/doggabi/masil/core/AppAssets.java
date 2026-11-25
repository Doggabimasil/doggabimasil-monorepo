package kr.doggabi.masil.core;

import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 앱에 담긴 자산을 읽는 공통 창구.
 *
 * 자산은 앱이 실행되는 동안 바뀌지 않으므로, 있는지 여부와 한 번 파싱한 결과를 프로세스 안에 기억해 두고
 * 화면이 다시 만들어질 때(탭 이동·언어 변경·회전) 같은 파일을 다시 읽고 파싱하지 않게 한다.
 * 기억해 둔 값은 바꾸지 않는(불변) 객체여야 한다.
 */
public final class AppAssets {
    private static final Map<String, Boolean> EXISTS = new HashMap<>();
    private static final Map<String, Object> PARSED = new HashMap<>();

    private AppAssets() {
    }

    /** 자산 하나를 UTF-8 글로 읽는다. */
    public static String text(Context context, String path) throws IOException {
        try (InputStream in = context.getAssets().open(path)) {
            return Streams.utf8(in);
        }
    }

    /** 비어 있지 않은 자산이 있는지. 결과는 기억해 둔다. */
    public static boolean exists(Context context, String path) {
        synchronized (EXISTS) {
            Boolean known = EXISTS.get(path);
            if (known == null) {
                try (InputStream in = context.getAssets().open(path)) {
                    known = in.read() != -1;
                } catch (IOException missing) {
                    known = false;
                }
                EXISTS.put(path, known);
            }
            return known;
        }
    }

    public interface Parser<T> {
        T parse() throws Exception;
    }

    /**
     * key로 한 번 파싱한 불변 값을 돌려준다. 실패하면 기억하지 않고 fallback을 돌려주며 다음에 다시 시도한다.
     * key에는 파일 경로와, 결과를 바꾸는 조건(화면 언어 등)을 함께 넣는다.
     */
    @SuppressWarnings("unchecked")
    public static <T> T parsed(String key, Parser<T> parser, T fallback) {
        synchronized (PARSED) {
            if (PARSED.containsKey(key)) return (T) PARSED.get(key);
        }
        T value;
        try {
            value = parser.parse();
        } catch (Exception unavailable) {
            return fallback;
        }
        synchronized (PARSED) {
            PARSED.put(key, value);
        }
        return value;
    }
}
