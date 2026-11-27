package kr.doggabi.masil.chat;

import java.net.URI;

/** Provider credentials may only be sent to the configured origin; local HTTP is debug-only. */
public final class QuestionEndpoint {
    private QuestionEndpoint() { }
    public static boolean allowed(String value, boolean debug) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URI uri = new URI(value);
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                    || uri.getPath() != null && !uri.getPath().isEmpty() && !uri.getPath().equals("/")) return false;
            if ("https".equals(uri.getScheme())) return true;
            return debug && "http".equals(uri.getScheme())
                    && java.util.Set.of("127.0.0.1","localhost","[::1]","::1").contains(uri.getHost());
        } catch (Exception invalid) { return false; }
    }
}
