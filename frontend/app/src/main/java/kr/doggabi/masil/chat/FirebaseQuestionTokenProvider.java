package kr.doggabi.masil.chat;

import android.content.Context;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import java.util.concurrent.TimeUnit;
import kr.doggabi.masil.auth.AuthSession;

/** Anonymous auth is prepared when the user explicitly opens questions or submits one. No dummy service member is created. */
public final class FirebaseQuestionTokenProvider implements QuestionTokenProvider {
    private final Context context;
    private final QuestionIdentity identity = new QuestionIdentity();
    public FirebaseQuestionTokenProvider(Context context) { this.context = context.getApplicationContext(); }
    /** 위치기반서비스 이용약관 동의 여부. 동의 전에는 질문에 위치를 재거나 보내지 않는다. */
    public boolean locationConsent() { return kr.doggabi.masil.location.LocationConsent.agreed(context); }
    @Override public synchronized String token(boolean allowAnonymous) throws Failure {
        if (!AuthSession.isConfigured(context)) throw new Failure("AUTH_NOT_CONFIGURED");
        FirebaseAuth auth = FirebaseAuth.getInstance();
        FirebaseUser user = auth.getCurrentUser();
        try {
            if (user == null) {
                if (!allowAnonymous || identity.hasOwner()) throw new Failure("AUTH_IDENTITY_CHANGED");
                user = Tasks.await(auth.signInAnonymously(), 6, TimeUnit.SECONDS).getUser();
            }
            FirebaseUser current = auth.getCurrentUser();
            if (user == null || current == null || !current.getUid().equals(user.getUid()) || !identity.bind(user.getUid()))
                throw new Failure("AUTH_IDENTITY_CHANGED");
            String token = Tasks.await(user.getIdToken(false), 5, TimeUnit.SECONDS).getToken();
            current = auth.getCurrentUser();
            if (token == null || token.isBlank() || current == null || !current.getUid().equals(user.getUid()))
                throw new Failure("AUTH_IDENTITY_CHANGED");
            return token;
        } catch (Failure known) { throw known; }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); throw new Failure("AUTH_UNAVAILABLE");
        } catch (Exception unavailable) { throw new Failure("AUTH_UNAVAILABLE"); }
    }
}
