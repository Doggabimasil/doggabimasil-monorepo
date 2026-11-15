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
    public static final String EXTRA_MAP_SITE_ID = "map.find.siteId";
    public static final String MAP_FOCUS_RESULT = "map.find.request";

    public static Intent findOnMap(Context context, String siteId) {
        return new Intent(context, HomeActivity.class)
                .putExtra(EXTRA_MAP_SITE_ID, siteId)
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
        String siteId = intent.getStringExtra(EXTRA_MAP_SITE_ID);
        intent.removeExtra(EXTRA_MAP_SITE_ID);
        if (!MapFocusRequest.isKnownSite(siteId)) return;
        selectHomeTab(TAB_MAP);
        Bundle request = new Bundle();
        request.putString(EXTRA_MAP_SITE_ID, siteId);
        getSupportFragmentManager().setFragmentResult(MAP_FOCUS_RESULT, request);
    }

    @Override protected boolean opensNarrationOnEntry() { return false; }
}
