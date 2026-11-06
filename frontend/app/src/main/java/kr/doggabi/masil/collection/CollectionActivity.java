package kr.doggabi.masil.collection;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.firebase.auth.FirebaseUser;

import java.util.List;

import kr.doggabi.masil.HomeActivity;
import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.collection.CollectionModels.Listing;
import kr.doggabi.masil.collection.CollectionModels.Slot;
import kr.doggabi.masil.ui.SystemInsets;

/**
 * 01 도감 메인: 도깨비불 3칸(첫 출시 장소) + 모은 이야기 카드 + 남은 곳 안내.
 * 비로그인·서버 없음·오류일 때도 3칸은 꺼진 채로 보여 주고, 오류를 0건으로 보이지 않게 안내를 따로 띄운다.
 * 도감 조회에는 위치·현장 확인이 필요 없고, 해설 재생 진입도 두지 않는다 (PRD v1.1).
 */
public class CollectionActivity extends AppCompatActivity {

    public static Intent intent(Context context) {
        return new Intent(context, CollectionActivity.class);
    }

    private LinearLayout flames;
    private LinearLayout cards;
    private TextView flameCount;
    private TextView cardCount;
    private TextView message;
    private View retry;
    private View loading;
    private boolean requestInFlight;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        SystemInsets.enableDarkEdgeToEdge(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_collection);
        View root = findViewById(R.id.collection_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        flames = findViewById(R.id.collection_flames);
        cards = findViewById(R.id.collection_cards);
        flameCount = findViewById(R.id.collection_flame_count);
        cardCount = findViewById(R.id.collection_card_count);
        message = findViewById(R.id.collection_message);
        retry = findViewById(R.id.collection_retry);
        loading = findViewById(R.id.collection_loading);

        retry.setOnClickListener(v -> load());
        // 지도·도깨비불은 원래 화면(지도 + 해설 진입)으로 돌아간다.
        findViewById(R.id.collection_nav_map).setOnClickListener(v -> finish());
        findViewById(R.id.collection_nav_fire).setOnClickListener(v -> finish());

        render(new Listing(0, 3, CollectionArt.offlineSlots()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        load(); // 해설을 듣고 돌아오면 새로 켜진 불이 바로 보이게 매번 다시 불러온다.
    }

    private void load() {
        FirebaseUser user = AuthSession.currentUser(this);
        boolean guest = user == null || user.isAnonymous()
                || getIntent().getBooleanExtra(HomeActivity.EXTRA_GUEST, false);
        if (guest) {
            showMessage(R.string.collection_guest, false);
            return;
        }
        if (requestInFlight) return;
        requestInFlight = true;
        loading.setVisibility(cards.getChildCount() == 0 ? View.VISIBLE : View.GONE);
        CollectionApi.list(user, response -> {
            requestInFlight = false;
            if (isFinishing() || isDestroyed()) return;
            loading.setVisibility(View.GONE);
            if (response.ok()) {
                message.setVisibility(View.GONE);
                retry.setVisibility(View.GONE);
                render(response.value);
                return;
            }
            switch (response.outcome) {
                case NOT_CONFIGURED: showMessage(R.string.collection_not_configured, false); break;
                case EMAIL_NOT_VERIFIED: showMessage(R.string.collection_email_not_verified, false); break;
                case REGISTRATION_REQUIRED: showMessage(R.string.collection_registration_required, false); break;
                case ACCOUNT_DELETING: showMessage(R.string.collection_account_deleting, false); break;
                case LOGIN_REQUIRED: showMessage(R.string.collection_login_required, false); break;
                default: showMessage(R.string.collection_load_failed, true); break;
            }
        });
    }

    private void showMessage(@StringRes int text, boolean canRetry) {
        message.setText(text);
        message.setVisibility(View.VISIBLE);
        retry.setVisibility(canRetry ? View.VISIBLE : View.GONE);
    }

    private void render(Listing listing) {
        flameCount.setText(getString(R.string.collection_count, listing.collectedCount, listing.totalCount));
        cardCount.setText(getString(R.string.collection_cards_count, listing.collectedCount));
        renderFlames(listing.slots);
        renderCards(listing.slots, listing.collectedCount);
    }

    private void renderFlames(List<Slot> slots) {
        flames.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Slot slot : slots) {
            View item = inflater.inflate(R.layout.view_collection_flame, flames, false);
            ImageView glow = item.findViewById(R.id.flame_glow);
            View circle = item.findViewById(R.id.flame_circle);
            ImageView icon = item.findViewById(R.id.flame_icon);
            TextView name = item.findViewById(R.id.flame_name);
            TextView meta = item.findViewById(R.id.flame_meta);
            name.setText(slot.siteName);
            if (slot.collected) {
                glow.setVisibility(View.VISIBLE);
                circle.setBackgroundResource(R.drawable.collection_flame_lit);
                icon.setAlpha(1f);
                name.setTextColor(getColor(R.color.text_primary));
                meta.setText(getString(R.string.collection_slot_lit, CollectionArt.shortDate(slot.acquiredAt)));
                meta.setTextColor(getColor(R.color.text_muted));
                item.setContentDescription(getString(R.string.collection_slot_lit_description, slot.siteName));
                item.setOnClickListener(v -> openDetail(slot));
            } else {
                glow.setVisibility(View.INVISIBLE);
                circle.setBackgroundResource(R.drawable.collection_flame_dim);
                icon.setAlpha(0.28f);
                name.setTextColor(getColor(R.color.text_muted));
                meta.setText(R.string.collection_slot_dim);
                meta.setTextColor(getColor(R.color.accent_lantern));
                item.setContentDescription(getString(R.string.collection_slot_dim_description, slot.siteName));
                item.setClickable(false);
            }
            flames.addView(item);
        }
    }

    private void renderCards(List<Slot> slots, int collectedCount) {
        cards.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Slot slot : slots) {
            if (!slot.collected) continue;
            View card = inflater.inflate(R.layout.item_collection_card, cards, false);
            ((ImageView) card.findViewById(R.id.card_photo)).setImageResource(CollectionArt.photo(slot.siteId));
            ((ImageView) card.findViewById(R.id.card_avatar)).setImageResource(CollectionArt.persona(slot.siteId));
            ((TextView) card.findViewById(R.id.card_chip)).setText(getString(R.string.collection_card_chip, slot.persona));
            ((TextView) card.findViewById(R.id.card_title)).setText(slot.storyTitle);
            ((TextView) card.findViewById(R.id.card_meta)).setText(getString(
                    slot.hasSummary ? R.string.collection_card_meta_summary : R.string.collection_card_meta,
                    slot.siteName, CollectionArt.monthDay(slot.acquiredAt)));
            card.setOnClickListener(v -> openDetail(slot));
            cards.addView(card);
        }
        if (collectedCount == 0) {
            TextView none = new TextView(this);
            none.setText(R.string.collection_none_yet);
            none.setTextColor(getColor(R.color.text_muted));
            none.setTextSize(13);
            none.setPadding(0, 0, 0, dp(12));
            cards.addView(none, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        for (Slot slot : slots) {
            if (slot.collected) continue;
            View empty = inflater.inflate(R.layout.item_collection_empty, cards, false);
            TextView title = empty.findViewById(R.id.empty_title);
            if (CollectionSaver.canSave(this, slot.storyId)) {
                // 80% 이상 들었지만 아직 담지 않은 이야기: 여기서도 사용자가 직접 담을 수 있다.
                title.setText(getString(R.string.collection_empty_ready_title, slot.siteName));
                ((TextView) empty.findViewById(R.id.empty_body)).setText(R.string.collection_empty_ready_body);
                TextView action = empty.findViewById(R.id.empty_action);
                action.setText(R.string.collection_empty_ready_action);
                action.setTextColor(getColor(R.color.accent_dokkaebi));
                empty.setOnClickListener(v -> CollectionSaver.saveFromCollection(this, new StoryRef(slot.storyId,
                        slot.siteId, slot.siteName, slot.persona, slot.storyTitle), this::load));
            } else {
                title.setText(getString(R.string.collection_empty_title, slot.siteName));
                empty.setOnClickListener(v -> finish()); // 지도로 돌아가서 그 장소를 찾는다
            }
            cards.addView(empty);
        }
    }

    private void openDetail(Slot slot) {
        startActivity(CollectionDetailActivity.intent(this, slot.siteId, slot.storyId));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
