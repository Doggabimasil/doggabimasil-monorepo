package kr.doggabi.masil.collection;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import kr.doggabi.masil.R;
import kr.doggabi.masil.ui.SystemInsets;

/**
 * 03 수집 획득 팝업. 서버 저장 결과가 CREATED일 때만 연다 (재저장·재전송 응답은 팝업 없음).
 * 카드 모서리의 도깨비불이 켜지는 짧은 연출만 두고, 소리·진동은 쓰지 않는다.
 */
public class CollectionAcquiredActivity extends AppCompatActivity {

    private static final String EXTRA_SITE_ID = "acquired.siteId";
    private static final String EXTRA_SITE_NAME = "acquired.siteName";
    private static final String EXTRA_PERSONA = "acquired.persona";
    private static final String EXTRA_STORY_TITLE = "acquired.storyTitle";

    public static Intent intent(Context context, String siteId, String siteName, String persona, String storyTitle) {
        return new Intent(context, CollectionAcquiredActivity.class)
                .putExtra(EXTRA_SITE_ID, siteId)
                .putExtra(EXTRA_SITE_NAME, siteName)
                .putExtra(EXTRA_PERSONA, persona)
                .putExtra(EXTRA_STORY_TITLE, storyTitle);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        SystemInsets.enableDarkEdgeToEdge(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_collection_acquired);
        View root = findViewById(R.id.acquired_content);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingStart(), bars.top, v.getPaddingEnd(), bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        String siteId = getIntent().getStringExtra(EXTRA_SITE_ID);
        String storyTitle = kr.doggabi.masil.site.LocalizedContent.phrase(this, getIntent().getStringExtra(EXTRA_STORY_TITLE));
        if (siteId == null) {
            finish();
            return;
        }
        // 넘겨받은 이름은 서버의 한국어 이름이다. 화면에는 화면 언어의 이름을 쓴다.
        String siteName = kr.doggabi.masil.site.SiteNames.site(this, siteId, getIntent().getStringExtra(EXTRA_SITE_NAME));
        String persona = kr.doggabi.masil.site.SiteNames.persona(this, siteId, getIntent().getStringExtra(EXTRA_PERSONA));

        ((ImageView) findViewById(R.id.acquired_backdrop)).setImageResource(CollectionArt.photo(siteId));
        ((ImageView) findViewById(R.id.acquired_photo)).setImageResource(CollectionArt.photo(siteId));
        ((TextView) findViewById(R.id.acquired_subtitle)).setText(getString(R.string.collection_acquired_subtitle, siteName, persona));
        ((TextView) findViewById(R.id.acquired_number)).setText(getString(R.string.collection_acquired_number, CollectionArt.number(siteId)));
        ((TextView) findViewById(R.id.acquired_story)).setText(storyTitle);
        ((TextView) findViewById(R.id.acquired_storyteller)).setText(getString(R.string.collection_acquired_storyteller, persona));

        findViewById(R.id.acquired_open).setOnClickListener(v -> {
            startActivity(kr.doggabi.masil.HomeActivity.openCollection(this));
            finish();
        });
        findViewById(R.id.acquired_continue).setOnClickListener(v -> finish());

        if (savedInstanceState == null) lightUp(findViewById(R.id.acquired_flame));
    }

    /** 도깨비불이 커지며 켜지는 0.5초 연출. 시스템 애니메이션이 꺼져 있으면 Android가 즉시 끝낸다. */
    private static void lightUp(View flame) {
        flame.setScaleX(0.3f);
        flame.setScaleY(0.3f);
        flame.setAlpha(0f);
        flame.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay(250).setDuration(500)
                .setInterpolator(new OvershootInterpolator(1.6f))
                .start();
    }
}
