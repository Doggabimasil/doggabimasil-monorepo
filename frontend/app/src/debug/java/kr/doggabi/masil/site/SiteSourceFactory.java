package kr.doggabi.masil.site;

import android.content.Context;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import kr.doggabi.masil.BuildConfig;

/** The fixture and its factory exist only in the debug source set. */
public final class SiteSourceFactory {
    private SiteSourceFactory() { }
    public static boolean isFixture() { return BuildConfig.SITE_FIXTURES_ENABLED && BuildConfig.SITE_API_BASE_URL.isEmpty(); }
    public static SiteRepository.Source create(Context context) {
        if (!isFixture()) {
            if (BuildConfig.SITE_API_BASE_URL.isEmpty()) return () -> { throw new SiteApi.Failure("NOT_CONFIGURED"); };
            try { return new SiteApi(BuildConfig.SITE_API_BASE_URL, true); }
            catch (IllegalArgumentException e) { return () -> { throw new SiteApi.Failure("CONFIGURATION_ERROR"); }; }
        }
        Context app = context.getApplicationContext();
        return () -> {
            try (InputStream input = app.getAssets().open("sites-dev-v1.json");
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096]; int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                return output.toString(StandardCharsets.UTF_8.name());
            }
        };
    }
}
