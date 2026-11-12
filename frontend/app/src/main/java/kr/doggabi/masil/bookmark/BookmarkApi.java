package kr.doggabi.masil.bookmark;

import com.google.firebase.auth.FirebaseUser;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import kr.doggabi.masil.collection.CollectionHttp;

/** 회원 토큰으로만 접근하는 장소 북마크. 실패는 미저장 상태로 바꾸지 않는다. */
public final class BookmarkApi {
    public enum Outcome { OK, LOGIN_REQUIRED, EMAIL_NOT_VERIFIED, ACCOUNT_DELETING, FAILED, NOT_CONFIGURED }
    public static final class Item {
        public final String siteId,name,categoryCode,persona,savedAt;
        Item(String id,String name,String category,String persona,String date) {
            this.siteId=id;this.name=name;this.categoryCode=category;this.persona=persona;this.savedAt=date;
        }
    }
    public static final class State {
        public final String siteId,savedAt;
        public final boolean saved;
        State(String id,boolean saved,String date) { this.siteId=id;this.saved=saved;this.savedAt=date; }
    }
    public static final class Response<T> {
        public final Outcome outcome;
        public final T value;
        Response(Outcome outcome,T value) { this.outcome=outcome;this.value=value; }
        public boolean ok() { return outcome==Outcome.OK && value!=null; }
    }
    public interface Callback<T> { void complete(Response<T> result); }
    private interface Parser<T> { T parse(String text) throws JSONException; }
    private BookmarkApi() { }

    public static boolean knownSite(String id) {
        return "JEONGNEUNG".equals(id)||"UIREUNG".equals(id)||"SIMWOOJANG".equals(id);
    }
    public static void list(FirebaseUser user,Callback<List<Item>> callback) {
        call(user,"GET","/api/v1/bookmarks",BookmarkApi::items,callback);
    }
    public static void state(FirebaseUser user,String siteId,Callback<State> callback) {
        if(!knownSite(siteId)) { callback.complete(new Response<>(Outcome.FAILED,null));return; }
        call(user,"GET","/api/v1/bookmarks/"+siteId,text->state(text,siteId),callback);
    }
    public static void set(FirebaseUser user,String siteId,boolean saved,Callback<State> callback) {
        if(!knownSite(siteId)) { callback.complete(new Response<>(Outcome.FAILED,null));return; }
        call(user,saved?"PUT":"DELETE","/api/v1/bookmarks/"+siteId,text->state(text,siteId),callback);
    }
    private static <T> void call(FirebaseUser user,String method,String path,Parser<T> parser,Callback<T> callback) {
        if(user==null||user.isAnonymous()) { callback.complete(new Response<>(Outcome.LOGIN_REQUIRED,null));return; }
        if(!CollectionHttp.configured()) { callback.complete(new Response<>(Outcome.NOT_CONFIGURED,null));return; }
        CollectionHttp.send(user,method,path,null,raw->{
            if(!raw.success()) { callback.complete(new Response<>(error(raw.status,raw.body),null));return; }
            try { callback.complete(new Response<>(Outcome.OK,parser.parse(raw.body))); }
            catch(JSONException|IllegalArgumentException e) { callback.complete(new Response<>(Outcome.FAILED,null)); }
        });
    }
    static Outcome error(int status,String body) {
        String code="";
        try { code=new JSONObject(body).optString("code",""); } catch(JSONException ignored) { }
        if("AUTH_EMAIL_NOT_VERIFIED".equals(code))return Outcome.EMAIL_NOT_VERIFIED;
        if("AUTH_ACCOUNT_DELETING".equals(code))return Outcome.ACCOUNT_DELETING;
        if(status==401||"AUTH_REGISTRATION_REQUIRED".equals(code)||"AUTH_PROVIDER_UNSUPPORTED".equals(code))
            return Outcome.LOGIN_REQUIRED;
        return Outcome.FAILED;
    }
    static List<Item> items(String text) throws JSONException {
        JSONArray items=new JSONObject(text).getJSONArray("items");
        List<Item> out=new ArrayList<>();HashSet<String> ids=new HashSet<>();
        for(int i=0;i<items.length();i++) {
            JSONObject row=items.getJSONObject(i);String id=row.getString("siteId");
            if(!knownSite(id)||!ids.add(id))throw new JSONException("Unknown or duplicate bookmark");
            out.add(new Item(id,row.getString("name"),row.getString("categoryCode"),
                    row.getString("persona"),row.getString("savedAt")));
        }
        return Collections.unmodifiableList(out);
    }
    static State state(String text,String expectedId) throws JSONException {
        JSONObject row=new JSONObject(text);String id=row.getString("siteId");
        if(!knownSite(id)||!id.equals(expectedId))throw new JSONException("Unexpected bookmark target");
        boolean saved=row.getBoolean("saved");
        return new State(id,saved,saved?row.getString("savedAt"):null);
    }
}
