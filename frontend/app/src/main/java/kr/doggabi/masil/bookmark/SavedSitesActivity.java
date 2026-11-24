package kr.doggabi.masil.bookmark;

import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import kr.doggabi.masil.HomeActivity;
import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.auth.SaveLoginActivity;
import kr.doggabi.masil.auth.SaveLoginContext;
import kr.doggabi.masil.map.SiteArtwork;
import kr.doggabi.masil.ui.SystemInsets;

/** 도감과 별개인 저장 장소 목록. 공개 지도 이동만 제공하며 청취·AI·위치를 요구하지 않는다. */
public class SavedSitesActivity extends AppCompatActivity {
    private LinearLayout cards;
    private TextView message,credits;
    private MaterialButton action;
    private long request;
    private boolean busy;
    private androidx.appcompat.app.AlertDialog confirmation;
    private final FirebaseAuth.AuthStateListener authListener=auth->load();
    private final ActivityResultLauncher<Intent> login=registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),result->load());

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);SystemInsets.enableDarkEdgeToEdge(this);
        setContentView(R.layout.activity_saved_sites);
        SystemInsets.applyToContent(this,findViewById(R.id.saved_root),null);
        cards=findViewById(R.id.saved_cards);message=findViewById(R.id.saved_message);
        action=findViewById(R.id.saved_action);credits=findViewById(R.id.saved_credits);
        findViewById(R.id.back).setOnClickListener(v->finish());
    }
    @Override protected void onStart() {
        super.onStart();
        if(AuthSession.isConfigured(this))FirebaseAuth.getInstance().addAuthStateListener(authListener);
        else load();
    }
    @Override protected void onStop() {
        request++;
        if(AuthSession.isConfigured(this))FirebaseAuth.getInstance().removeAuthStateListener(authListener);
        cards.removeAllViews();credits.setVisibility(View.GONE);
        super.onStop();
    }
    private String uid() {
        FirebaseUser user=AuthSession.currentUser(this);
        return user==null||user.isAnonymous()?null:user.getUid();
    }
    private boolean current(long ticket,String owner) {
        return !isFinishing()&&!isDestroyed()&&ticket==request&&Objects.equals(owner,uid());
    }
    private void load() {
        if(cards==null||isFinishing()||isDestroyed())return;
        long ticket=++request;String owner=uid();
        busy=false;
        if(confirmation!=null)confirmation.dismiss();
        confirmation=null;
        cards.removeAllViews();credits.setVisibility(View.GONE);action.setVisibility(View.GONE);
        message.setVisibility(View.VISIBLE);message.setText(R.string.bookmark_loading);
        if(owner==null) { show(R.string.bookmark_login_body,R.string.go_login,this::openLogin);return; }
        BookmarkApi.list(AuthSession.currentUser(this),response->{
            if(!current(ticket,owner))return;
            if(response.ok())render(response.value);
            else if(response.outcome==BookmarkApi.Outcome.LOGIN_REQUIRED)
                show(R.string.bookmark_login_body,R.string.go_login,()->{AuthSession.signOut(this);openLogin();});
            else if(response.outcome==BookmarkApi.Outcome.EMAIL_NOT_VERIFIED)
                show(R.string.bookmark_email_required,R.string.bookmark_retry,this::load);
            else if(response.outcome==BookmarkApi.Outcome.ACCOUNT_DELETING)
                show(R.string.bookmark_account_deleting,R.string.bookmark_retry,this::load);
            else show(R.string.bookmark_failed,R.string.bookmark_retry,this::load);
        });
    }
    private void show(int text,int button,Runnable run) {
        message.setText(text);message.setVisibility(View.VISIBLE);
        action.setText(button);action.setVisibility(View.VISIBLE);action.setOnClickListener(v->run.run());
    }
    private void openLogin() {
        try { login.launch(SaveLoginActivity.createIntent(this,new SaveLoginContext(
                "bookmarks",UUID.randomUUID().toString(),null,SystemClock.elapsedRealtime()))); }
        catch(IllegalStateException e) { show(R.string.bookmark_failed,R.string.bookmark_retry,this::load); }
    }
    private void render(List<BookmarkApi.Item> items) {
        cards.removeAllViews();
        if(items.isEmpty()) {
            show(R.string.bookmark_empty,R.string.bookmark_browse,()->{
                startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
                finish();
            });return;
        }
        message.setVisibility(View.GONE);action.setVisibility(View.GONE);
        for(BookmarkApi.Item item:items) {
            String owner=uid();
            View row=getLayoutInflater().inflate(R.layout.item_saved_site,cards,false);
            ((ImageView)row.findViewById(R.id.saved_photo)).setImageResource(SiteArtwork.photo(item.siteId));
            ((TextView)row.findViewById(R.id.saved_name)).setText(kr.doggabi.masil.site.PlaceNames.of(this,item.name));
            ((TextView)row.findViewById(R.id.saved_description)).setText(SiteArtwork.description(item.siteId));
            row.setContentDescription(getString(R.string.bookmark_open_site,kr.doggabi.masil.site.PlaceNames.of(this,item.name)));
            row.setOnClickListener(v->{startActivity(HomeActivity.findOnMap(this,item.siteId));finish();});
            View remove=row.findViewById(R.id.saved_remove);
            remove.setContentDescription(getString(R.string.bookmark_remove,kr.doggabi.masil.site.PlaceNames.of(this,item.name)));
            remove.setOnClickListener(v->{
                if(busy||!Objects.equals(owner,uid()))return;
                confirmation=new MaterialAlertDialogBuilder(this)
                        .setMessage(getString(R.string.bookmark_remove_confirm,kr.doggabi.masil.site.PlaceNames.of(this,item.name)))
                        .setNegativeButton(R.string.cancel,null)
                        .setPositiveButton(R.string.bookmark_remove_action,(d,w)->remove(item,owner)).show();
            });
            cards.addView(row);
        }
        credits.setVisibility(View.VISIBLE);
        credits.setOnClickListener(v->{
            StringBuilder text=new StringBuilder();
            for(BookmarkApi.Item item:items)text.append(SiteArtwork.credit(item.siteId)).append("<br><br>");
            TextView body=new TextView(this);body.setText(Html.fromHtml(text.toString(),Html.FROM_HTML_MODE_LEGACY));
            body.setMovementMethod(LinkMovementMethod.getInstance());body.setPadding(24,24,24,24);
            new MaterialAlertDialogBuilder(this).setTitle(R.string.bookmark_photo_credits).setView(body)
                    .setPositiveButton(android.R.string.ok,null).show();
        });
    }
    private void remove(BookmarkApi.Item item,String owner) {
        if(busy||owner==null||!Objects.equals(owner,uid()))return;
        busy=true;long ticket=++request;
        // 쓰기 결과가 불확실하면 성공 문구 대신 상태 재조회를 제공한다.
        action.setVisibility(View.GONE);cards.setEnabled(false);
        BookmarkApi.set(AuthSession.currentUser(this),item.siteId,false,response->{
            if(!current(ticket,owner))return;
            busy=false;
            cards.setEnabled(true);
            if(response.ok()&&!response.value.saved)load();
            else show(R.string.bookmark_unknown_result,R.string.bookmark_retry,this::load);
        });
    }
}
