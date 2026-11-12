package kr.doggabi.masil.bookmark;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.widget.ImageButton;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import kr.doggabi.masil.R;
import kr.doggabi.masil.auth.AuthSession;
import kr.doggabi.masil.auth.SaveLoginActivity;
import kr.doggabi.masil.auth.SaveLoginContext;

/** 미리보기와 상세의 두 버튼이 같은 회원·장소 상태를 공유한다. 낙관적으로 성공 표시하지 않는다. */
public final class BookmarkButtons {
    private final Fragment host;
    private final Map<ImageButton,String[]> buttons=new HashMap<>();
    private final Map<String,Boolean> saved=new HashMap<>();
    private final ActivityResultLauncher<android.content.Intent> login;
    private final FirebaseAuth.AuthStateListener authListener=auth->refresh();
    private String owner;
    private long request;
    private boolean loaded,busy;
    private BookmarkApi.Outcome lastError;

    /** Fragment.onCreate에서 만들어 로그인 복귀 콜백을 미리 등록한다. */
    public BookmarkButtons(Fragment host) {
        this.host=host;
        login=host.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),result->{
            if(result.getResultCode()==Activity.RESULT_OK)refresh();
        });
    }
    public void start() {
        if(AuthSession.isConfigured(host.requireContext()))FirebaseAuth.getInstance().addAuthStateListener(authListener);
        else refresh();
    }
    public void stop() {
        if(host.getContext()!=null&&AuthSession.isConfigured(host.requireContext()))
            FirebaseAuth.getInstance().removeAuthStateListener(authListener);
        request++;busy=false;
    }
    public void clearViews() { request++;buttons.clear();saved.clear();loaded=false; }

    public void bind(ImageButton button,String siteId,String name) {
        buttons.put(button,new String[]{siteId,name});
        button.setOnClickListener(v->toggle(siteId,name));
        render(button,siteId,name);
    }
    private String currentUid() {
        if(host.getContext()==null)return null;
        FirebaseUser user=AuthSession.currentUser(host.requireContext());
        return user==null||user.isAnonymous()?null:user.getUid();
    }
    private boolean current(long ticket,String uid) {
        return host.isAdded()&&host.getView()!=null&&ticket==request&&Objects.equals(uid,currentUid());
    }
    public void refresh() {
        if(!host.isAdded()||host.getView()==null)return;
        owner=currentUid();saved.clear();loaded=false;busy=false;lastError=null;
        long ticket=++request;String uid=owner;renderAll();
        if(uid==null)return;
        BookmarkApi.list(AuthSession.currentUser(host.requireContext()),response->{
            if(!current(ticket,uid))return;
            if(response.ok()) {
                for(BookmarkApi.Item item:response.value)saved.put(item.siteId,true);
                loaded=true;
            } else lastError=response.outcome;
            renderAll();
        });
    }
    private void toggle(String siteId,String name) {
        if(busy)return;
        if(!Objects.equals(owner,currentUid())) { refresh();return; }
        if(owner==null||lastError==BookmarkApi.Outcome.LOGIN_REQUIRED) { askLogin(siteId);return; }
        if(lastError==BookmarkApi.Outcome.EMAIL_NOT_VERIFIED) { message(R.string.bookmark_email_required);return; }
        if(lastError==BookmarkApi.Outcome.ACCOUNT_DELETING) { message(R.string.bookmark_account_deleting);return; }
        if(!loaded) { refresh();message(R.string.bookmark_loading);return; }
        boolean desired=!Boolean.TRUE.equals(saved.get(siteId));
        String uid=owner;long ticket=++request;busy=true;renderAll();
        BookmarkApi.set(AuthSession.currentUser(host.requireContext()),siteId,desired,response->{
            if(!current(ticket,uid))return;
            busy=false;
            if(response.ok()&&response.value.saved==desired) {
                saved.put(siteId,response.value.saved);
                message(desired?R.string.bookmark_saved:R.string.bookmark_removed);
            } else {
                // 응답 유실 때 실제 저장됐을 수도 있다. 다음 탭은 상태 조회만 하고 반대로 토글하지 않는다.
                loaded=false;saved.clear();lastError=response.outcome;
                message(R.string.bookmark_unknown_result);
            }
            renderAll();
        });
    }
    private void askLogin(String siteId) {
        new MaterialAlertDialogBuilder(host.requireContext()).setTitle(R.string.bookmark_login_title)
                .setMessage(R.string.bookmark_login_body).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.go_login,(d,w)->{
                    if(lastError==BookmarkApi.Outcome.LOGIN_REQUIRED)AuthSession.signOut(host.requireContext());
                    try {
                        login.launch(SaveLoginActivity.createIntent(host.requireContext(),new SaveLoginContext(
                                "bookmark:"+siteId,UUID.randomUUID().toString(),null,SystemClock.elapsedRealtime())));
                    } catch(IllegalStateException e) { message(R.string.bookmark_failed); }
                }).show();
    }
    private void renderAll() { for(var e:buttons.entrySet())render(e.getKey(),e.getValue()[0],e.getValue()[1]); }
    private void render(ImageButton button,String id,String name) {
        boolean active=Objects.equals(owner,currentUid())&&loaded&&Boolean.TRUE.equals(saved.get(id));
        button.setSelected(active);button.setEnabled(!busy);
        button.setAlpha(busy?.45f:owner!=null&&!loaded?.65f:1f);
        button.setImageTintList(ColorStateList.valueOf(host.requireContext().getColor(
                active?R.color.accent_dokkaebi:R.color.text_primary)));
        int label=owner!=null&&!loaded?R.string.bookmark_check_site:active?R.string.bookmark_remove:R.string.bookmark_save;
        button.setContentDescription(host.getString(label,name));
    }
    private void message(int text) {
        if(host.getView()!=null)Snackbar.make(host.getView(),text,Snackbar.LENGTH_LONG).show();
    }
}
