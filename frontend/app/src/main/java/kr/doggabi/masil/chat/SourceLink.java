package kr.doggabi.masil.chat;

import java.net.URI;
import java.net.URISyntaxException;

/** Only an absolute public web link may be launched from evidence supplied by the API. */
public final class SourceLink {
    private SourceLink() { }
    public static boolean canOpen(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && !uri.getHost().isEmpty() && uri.getUserInfo() == null;
        } catch (URISyntaxException e) { return false; }
    }
}
