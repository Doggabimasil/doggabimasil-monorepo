package kr.doggabi.masil;

import kr.doggabi.masil.narration.NarrationActivity;
import kr.doggabi.masil.map.MapFocusRequest;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/** Map entry shares the narration host; entering the map never starts audio. */
public class HomeActivity extends NarrationActivity {
    public static final String EXTRA_GUEST = "guest";
    public static final String EXTRA_NICKNAME = "nickname";

    public static Intent findOnMap(Context context, String siteId) {
        return new Intent(context, HomeActivity.class)
                .putExtra(MapFocusRequest.SITE_ID_KEY, siteId)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private static final String EXTRA_COLLECTION_TAB = "home.open.collection";

    public static Intent openCollection(Context context) {
        return new Intent(context, HomeActivity.class)
                .putExtra(EXTRA_COLLECTION_TAB, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        deliverMapDestination(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Preserve the existing guest/nickname launch metadata; consume only this request.
        deliverMapDestination(intent);
    }

    private void deliverMapDestination(Intent intent) {
        if (intent.getBooleanExtra(EXTRA_COLLECTION_TAB, false)) {
            intent.removeExtra(EXTRA_COLLECTION_TAB);
            selectHomeTab(TAB_COLLECTION);
            return;
        }
        String siteId = intent.getStringExtra(MapFocusRequest.SITE_ID_KEY);
        intent.removeExtra(MapFocusRequest.SITE_ID_KEY);
        showSiteOnMap(siteId);
    }

    @Override protected boolean opensNarrationOnEntry() { return false; }
}
