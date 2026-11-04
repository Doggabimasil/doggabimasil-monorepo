package kr.doggabi.masil;

import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import kr.doggabi.masil.databinding.ActivityHomeBinding;
import kr.doggabi.masil.map.HeritageMapFragment;
import kr.doggabi.masil.ui.SystemInsets;

/** Login and guest entry share the map host. No location request on entry. */
public class HomeActivity extends AppCompatActivity {
    public static final String EXTRA_GUEST = "guest";
    /** 서버 회원 정보의 닉네임 (AuthSession.routeSignedIn이 전달, 지도 화면에서 필요할 때 쓴다) */
    public static final String EXTRA_NICKNAME = "nickname";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SystemInsets.enableDarkEdgeToEdge(this);
        ActivityHomeBinding binding = ActivityHomeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        SystemInsets.applyToContent(this, binding.content, null);
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.homeMapHost, new HeritageMapFragment()).commit();
        }
    }
}
