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
    public final MapSelection selection = new MapSelection();
    public boolean entryLocationAttempted;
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
                new SiteCache(app.getFilesDir(), scope, BuildConfig.DEBUG), BuildConfig.DEBUG,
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
