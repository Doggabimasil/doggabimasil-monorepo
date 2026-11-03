package kr.doggabi.masil.site;

import android.content.Context;
import kr.doggabi.masil.BuildConfig;

public final class SiteSourceFactory {
    private SiteSourceFactory() { }
    public static boolean isFixture() { return false; }
    public static SiteRepository.Source create(Context context) {
        if (BuildConfig.SITE_API_BASE_URL.isEmpty()) return () -> { throw new SiteApi.Failure("NOT_CONFIGURED"); };
        try { return new SiteApi(BuildConfig.SITE_API_BASE_URL); }
        catch (IllegalArgumentException e) { return () -> { throw new SiteApi.Failure("CONFIGURATION_ERROR"); }; }
    }
}
