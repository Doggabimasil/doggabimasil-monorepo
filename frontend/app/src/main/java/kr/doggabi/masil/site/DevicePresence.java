package kr.doggabi.masil.site;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import kr.doggabi.masil.location.LocationPermissionController;

/** One foreground question lookup, on the API worker. Always releases subscriptions. */
final class DevicePresence {
    @SuppressWarnings("MissingPermission")
    static Presence read(Context context, BooleanSupplier cancelled) {
        if (Looper.myLooper() == Looper.getMainLooper())
            throw new IllegalStateException("Location lookup must run on the question worker");
        if (cancelled.getAsBoolean() || !LocationPermissionController.hasPrecise(context)) return null;
        LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (manager == null) return null;
        AtomicReference<Location> fix = new AtomicReference<>();
        CountDownLatch ready = new CountDownLatch(1);
        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                if (!cancelled.getAsBoolean() && usable(location)) {
                    fix.compareAndSet(null, new Location(location));
                    ready.countDown();
                }
            }
            @Override public void onProviderDisabled(String provider) { }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        };
        try {
            int requested = 0;
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try {
                    if (manager.isProviderEnabled(provider)) {
                        manager.requestLocationUpdates(provider, 0, 0, listener, Looper.getMainLooper());
                        requested++;
                    }
                } catch (SecurityException | IllegalArgumentException ignored) { }
            }
            if (requested == 0) return null;
            long deadline = SystemClock.elapsedRealtime() + 12_000;
            while (!cancelled.getAsBoolean() && SystemClock.elapsedRealtime() < deadline) {
                if (ready.await(100, TimeUnit.MILLISECONDS)) break;
            }
            Location location = fix.get();
            if (cancelled.getAsBoolean() || !LocationPermissionController.hasPrecise(context)
                    || location == null || !usable(location)) return null;
            return new Presence(location.getLatitude(), location.getLongitude(), location.getAccuracy(),
                    Instant.ofEpochMilli(location.getTime()).toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            try { manager.removeUpdates(listener); } catch (SecurityException ignored) { }
        }
    }
    private static boolean usable(Location location) {
        long elapsed = SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos();
        return elapsed >= 0 && PresenceFix.usable(location.getLatitude(), location.getLongitude(),
                location.hasAccuracy() ? location.getAccuracy() : Double.NaN,
                elapsed / 1_000_000, location.getTime(), System.currentTimeMillis());
    }
}
