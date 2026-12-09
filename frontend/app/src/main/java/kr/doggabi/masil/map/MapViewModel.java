package kr.doggabi.masil.map;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.concurrent.Executors;
import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.site.SiteCache;
import kr.doggabi.masil.site.SiteRepository;
import kr.doggabi.masil.site.SiteSourceFactory;

/** Retained across rotation. Holds application context and data, never a map or a view. */
public final class MapViewModel extends AndroidViewModel {
    /**
     * 운영 서버의 세 장소 좌표는 아직 현장 검수 전(PROVISIONAL)이다. 출시 빌드에서 PROVISIONAL을 거절하면
     * 지도에 장소가 하나도 뜨지 않으므로 출시 빌드도 받아들인다. 미검수 좌표일 때 앱은 이미 주소 검색 길찾기,
     * 정릉 지도 좌표 보정(SiteMapCoordinates), 미검수 안내(SiteVisitLocation)로 처리한다.
     * 서버 좌표를 현장 검수해 VERIFIED로 바꾸면 이 값을 다시 BuildConfig.DEBUG로 되돌릴 수 있다. (2026-11-22 출시 차단 해소)
     */
    static final boolean ALLOW_PROVISIONAL_COORDINATES = true;

    public final MapSelection selection = new MapSelection();
    public boolean entryLocationAttempted;
    public boolean entryMarkersHighlighted;
    public final MapFocusRequest mapFocus = new MapFocusRequest();
    private final MutableLiveData<SiteRepository.State> state = new MutableLiveData<>();
    private final SiteRepository repository;
    public final boolean fixture = SiteSourceFactory.isFixture();
    public MapViewModel(@NonNull Application app) {
        super(app);
        Handler main = new Handler(Looper.getMainLooper());
        String scope = (BuildConfig.DEBUG ? "debug|" : "release|")
                + (fixture ? "fixture:sites-map-v3" : BuildConfig.SITE_API_BASE_URL);
        repository = new SiteRepository(SiteSourceFactory.create(app),
                new SiteCache(app.getFilesDir(), scope, ALLOW_PROVISIONAL_COORDINATES), ALLOW_PROVISIONAL_COORDINATES,
                Executors.newSingleThreadExecutor(), main::post, state::setValue);
        repository.refresh();
    }
    public LiveData<SiteRepository.State> state() { return state; }
    public boolean refresh() { return repository.refresh(); }
    /** Retry stale data on foreground entry; normal snapshots refresh after six hours. */
    public boolean refreshIfDue() {
        SiteRepository.State current = state.getValue();
        if (current == null || current.loading) return false;
        if (current.fetchedAt == null || current.stale
                || java.time.Duration.between(current.fetchedAt, java.time.Instant.now()).toHours() >= 6)
            return repository.refresh();
        return false;
    }
    @Override protected void onCleared() { repository.close(); }
}
