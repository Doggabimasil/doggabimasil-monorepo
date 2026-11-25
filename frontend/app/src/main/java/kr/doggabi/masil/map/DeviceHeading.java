package kr.doggabi.masil.map;

import android.content.Context;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.view.Surface;

import java.util.function.Consumer;
import java.util.function.IntSupplier;

/** Device-facing azimuth clockwise from true north. GPS supplies position and magnetic declination. */
final class DeviceHeading implements SensorEventListener {
    private final SensorManager manager;
    private final Sensor sensor;
    private final IntSupplier displayRotation;
    private final Consumer<Float> onHeading;
    private final float[] rotation = new float[9];
    private final float[] remapped = new float[9];
    private final float[] orientation = new float[3];
    private boolean listening;
    private float declination;

    DeviceHeading(Context context, IntSupplier displayRotation, Consumer<Float> onHeading) {
        manager = context.getSystemService(SensorManager.class);
        Sensor fused = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        sensor = fused != null || manager == null ? fused
                : manager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR);
        this.displayRotation = displayRotation;
        this.onHeading = onHeading;
    }

    void start(Location fix) {
        declination = new GeomagneticField((float) fix.getLatitude(), (float) fix.getLongitude(),
                fix.hasAltitude() ? (float) fix.getAltitude() : 0f, System.currentTimeMillis()).getDeclination();
        if (!listening && sensor != null) {
            listening = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
        }
    }

    void stop() {
        if (!listening) return;
        listening = false;
        manager.unregisterListener(this);
        onHeading.accept(null);
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (!listening) return;
        if (event.accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
            onHeading.accept(null);
            return;
        }
        SensorManager.getRotationMatrixFromVector(rotation, event.values);
        int x = SensorManager.AXIS_X;
        int y = SensorManager.AXIS_Y;
        switch (displayRotation.getAsInt()) {
            case Surface.ROTATION_90: x = SensorManager.AXIS_Y; y = SensorManager.AXIS_MINUS_X; break;
            case Surface.ROTATION_180: x = SensorManager.AXIS_MINUS_X; y = SensorManager.AXIS_MINUS_Y; break;
            case Surface.ROTATION_270: x = SensorManager.AXIS_MINUS_Y; y = SensorManager.AXIS_X; break;
            default: break;
        }
        SensorManager.remapCoordinateSystem(rotation, x, y, remapped);
        SensorManager.getOrientation(remapped, orientation);
        float bearing = (float) Math.toDegrees(orientation[0]) + declination;
        onHeading.accept(Float.isFinite(bearing) ? (bearing + 360f) % 360f : null);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {
        if (listening && accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) onHeading.accept(null);
    }
}
