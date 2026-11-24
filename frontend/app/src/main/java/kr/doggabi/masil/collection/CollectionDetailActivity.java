package kr.doggabi.masil.collection;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.firebase.auth.FirebaseUser;

import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.chat.SourceLink;
import kr.doggabi.masil.collection.CollectionModels.Detail;
import kr.doggabi.masil.collection.CollectionModels.Source;
import kr.doggabi.masil.ui.SystemInsets;

/**
 * 02 도감 상세: 내가 모은 이야기 하나와 저장한 대화 요약·출처.
 * 해설 재생·다시 듣기 진입은 두지 않는다 (PRD v1.1). 요약이 없으면 없다고 안내하고 생성하지 않는다.
 */
public class CollectionDetailActivity extends AppCompatActivity {

    private static final String EXTRA_SITE_ID = "collection.siteId";
    private static final String EXTRA_STORY_ID = "collection.storyId";

    public static Intent intent(Context context, String siteId, String storyId) {
        return new Intent(context, CollectionDetailActivity.class)
                .putExtra(EXTRA_SITE_ID, siteId)
                .putExtra(EXTRA_STORY_ID, storyId);
    }

    private String storyId;
    private View loading;
    private View card;
    private View retry;
    private TextView message;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        SystemInsets.enableDarkEdgeToEdge(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_collection_detail);
        View root = findViewById(R.id.detail_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        String siteId = getIntent().getStringExtra(EXTRA_SITE_ID);
        storyId = getIntent().getStringExtra(EXTRA_STORY_ID);
        if (siteId == null || storyId == null) {
            finish();
            return;
        }
        loading = findViewById(R.id.detail_loading);
        card = findViewById(R.id.detail_card);
        retry = findViewById(R.id.detail_retry);
        message = findViewById(R.id.detail_message);

        // 응답 전에도 장소 사진·이름은 바로 보여 준다.
        ((ImageView) findViewById(R.id.detail_photo)).setImageResource(CollectionArt.photo(siteId));
        ((ImageView) findViewById(R.id.detail_avatar)).setImageResource(CollectionArt.persona(siteId));
        ((TextView) findViewById(R.id.detail_subtitle)).setText(CollectionArt.subtitle(this, siteId));
        findViewById(R.id.detail_back).setOnClickListener(v -> finish());
        // Reuse the existing home, passing the actual destination for both cold and warm entry.
        findViewById(R.id.detail_map).setOnClickListener(v -> {
            startActivity(kr.doggabi.masil.HomeActivity.findOnMap(this, siteId));
            finish();
        });
        retry.setOnClickListener(v -> load());
        load();
    }

    private void load() {
        FirebaseUser user = AuthSession.currentUser(this);
        if (user == null || user.isAnonymous()) {
            showMessage(R.string.collection_guest, false);
            return;
        }
        loading.setVisibility(View.VISIBLE);
        message.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
        CollectionApi.detail(user, storyId, response -> {
            if (isFinishing() || isDestroyed()) return;
            loading.setVisibility(View.GONE);
            if (response.ok()) {
                render(response.value);
            } else if (response.outcome == CollectionApi.Outcome.NOT_FOUND) {
                showMessage(R.string.collection_detail_not_found, false);
            } else if (response.outcome == CollectionApi.Outcome.NOT_CONFIGURED) {
                showMessage(R.string.collection_not_configured, false);
            } else {
                showMessage(R.string.collection_load_failed, true);
            }
        });
    }

    private void openLink(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.collection_detail_source_missing, Toast.LENGTH_SHORT).show();
        }
    }

    private void showMessage(@StringRes int text, boolean canRetry) {
        message.setText(text);
        message.setVisibility(View.VISIBLE);
        retry.setVisibility(canRetry ? View.VISIBLE : View.GONE);
    }

    private void render(Detail detail) {
        ((TextView) findViewById(R.id.detail_title)).setText(kr.doggabi.masil.site.SiteNames.site(this, detail.siteId, detail.siteName));
        ((TextView) findViewById(R.id.detail_badge)).setText(
                getString(R.string.collection_detail_badge, CollectionArt.fullDate(detail.acquiredAt)));
        ((MaterialButton) findViewById(R.id.detail_map)).setText(getString(R.string.collection_detail_map, kr.doggabi.masil.site.SiteNames.site(this, detail.siteId, detail.siteName)));
        ((TextView) findViewById(R.id.detail_site_tag)).setText(kr.doggabi.masil.site.SiteNames.site(this, detail.siteId, detail.siteName));
        String storyTitle = kr.doggabi.masil.site.LocalizedContent.phrase(this, detail.storyTitle);
        ((TextView) findViewById(R.id.detail_heading)).setText(storyTitle);
        ((TextView) findViewById(R.id.detail_footer)).setText(getString(R.string.collection_detail_footer, storyTitle));

        TextView chip = findViewById(R.id.detail_chip);
        TextView summary = findViewById(R.id.detail_summary);
        if (detail.summaryText != null) {
            chip.setText(getString(R.string.collection_detail_chip, kr.doggabi.masil.site.SiteNames.persona(this, detail.siteId, detail.persona)));
            summary.setText(detail.summaryText);
            summary.setTextColor(getColor(R.color.text_primary));
        } else {
            chip.setText(getString(R.string.collection_detail_story_chip, kr.doggabi.masil.site.SiteNames.persona(this, detail.siteId, detail.persona)));
            summary.setText(getString(R.string.collection_detail_no_summary, kr.doggabi.masil.site.SiteNames.persona(this, detail.siteId, detail.persona)));
            summary.setTextColor(getColor(R.color.text_muted));
        }
        card.setVisibility(View.VISIBLE);

        renderSources(detail.sources, R.id.detail_sources, R.id.detail_source_list,
                R.string.collection_detail_summary_sources_title);
        renderSources(detail.storySources, R.id.detail_story_sources, R.id.detail_story_source_list,
                R.string.collection_detail_story_sources_title);
    }

    private void renderSources(java.util.List<Source> sources, int titleId, int listId, @StringRes int heading) {
        // 출처: 제목과 원문 링크. 공개 웹 주소(SourceLink)만 열고, 없으면 「원문 링크 없음」.
        TextView sourcesTitle = findViewById(titleId);
        LinearLayout list = findViewById(listId);
        list.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Source s : sources) {
            if (s.title == null || s.title.isEmpty()) continue;
            View row = inflater.inflate(R.layout.item_collection_source, list, false);
            String sourceTitle = kr.doggabi.masil.site.LocalizedContent.phrase(this, s.title);
            ((TextView) row.findViewById(R.id.source_title)).setText(getString(R.string.source_title_quoted, sourceTitle));
            TextView open = row.findViewById(R.id.source_open);
            if (SourceLink.canOpen(s.url)) {
                row.setOnClickListener(v -> openLink(s.url));
                row.setContentDescription(sourceTitle + ", " + getString(R.string.collection_detail_source_open));
            } else {
                open.setText(R.string.collection_detail_source_missing);
                open.setTextColor(getColor(R.color.text_muted));
                row.setClickable(false);
                row.setBackground(null);
            }
            list.addView(row);
        }
        boolean any = list.getChildCount() > 0;
        sourcesTitle.setText(heading);
        sourcesTitle.setVisibility(any ? View.VISIBLE : View.GONE);
        list.setVisibility(any ? View.VISIBLE : View.GONE);
    }
}
