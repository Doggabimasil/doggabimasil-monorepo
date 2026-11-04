package kr.doggabi.masil.site;

import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;

/** Internal, environment-scoped snapshot. fetchedAt is retrieval time, not source verification. */
public final class SiteCache {
    public static final class Entry {
        public final SiteResponse response;
        public final Instant fetchedAt;
        Entry(SiteResponse response, Instant fetchedAt) { this.response = response; this.fetchedAt = fetchedAt; }
    }
    private final File file;
    private final String scope;
    private final boolean allowProvisional;
    public SiteCache(File directory, String scope, boolean allowProvisional) {
        this.scope = scope + "|schema=1";
        this.allowProvisional = allowProvisional;
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(this.scope.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (byte b : bytes) key.append(String.format(java.util.Locale.ROOT, "%02x", b));
            file = new File(directory, "sites-" + key + ".json");
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public synchronized Entry read() {
        if (!file.isFile()) return null;
        try {
            if (file.length() > 2_100_000) throw new IOException("Cache too large");
            JSONObject envelope = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            if (!scope.equals(envelope.getString("scope"))) throw new IOException("Cache scope mismatch");
            return new Entry(SiteResponse.parse(envelope.getString("data"), allowProvisional),
                    Instant.parse(envelope.getString("fetchedAt")));
        } catch (Exception e) {
            // Corruption is not a successful empty response.
            try { Files.deleteIfExists(file.toPath()); } catch (IOException ignored) { }
            return null;
        }
    }
    public synchronized void write(SiteResponse response, Instant fetchedAt) throws Exception {
        SiteResponse.parse(response.json, allowProvisional);
        Files.createDirectories(file.getParentFile().toPath());
        String text = new JSONObject().put("scope", scope).put("data", response.json)
                .put("fetchedAt", fetchedAt.toString()).toString();
        File temp = File.createTempFile("sites-", ".tmp", file.getParentFile());
        try {
            Files.write(temp.toPath(), text.getBytes(StandardCharsets.UTF_8));
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp.toPath()); }
    }
}
