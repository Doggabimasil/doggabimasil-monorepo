package kr.doggabi.masil.narration;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import java.lang.ref.WeakReference;

import kr.doggabi.masil.R;

/**
 * 화면을 벗어나도 기본 해설이 끊기지 않도록 재생 중에만 유지하는 미디어 재생 포그라운드 서비스.
 * 플레이어는 NarrationViewModel이 소유하고, 이 서비스는 프로세스 유지·알림·일시정지 동작만 맡는다.
 * 일시정지·종료·해제되면 바로 멈춘다.
 */
public final class NarrationPlaybackService extends Service {

    private static final String CHANNEL_ID = "narration_playback";
    private static final int NOTIFICATION_ID = 1001;
    private static final String ACTION_PAUSE = "kr.doggabi.masil.narration.PAUSE";
    private static final String EXTRA_TITLE = "title";

    /** 알림의 일시정지 버튼이 멈출 플레이어. 화면 객체를 붙잡지 않도록 약한 참조로 둔다. */
    private static WeakReference<NarrationPlayer> activePlayer = new WeakReference<>(null);
    private static String activeTitle;

    /** 재생을 시작한 직후(사용자 동작으로 앱이 전면일 때) 부른다. */
    static void start(Context context, NarrationPlayer player, String title) {
        activePlayer = new WeakReference<>(player);
        activeTitle = title;
        context.startForegroundService(new Intent(context, NarrationPlaybackService.class)
                .putExtra(EXTRA_TITLE, title));
    }

    /** 재생 중에 알림 권한을 받았을 때 알림을 다시 올린다. 시작 때 권한이 없으면 알림이 게시되지 않는다. */
    static void refresh(Context context) {
        NarrationPlayer player = activePlayer.get();
        if (player != null && player.getState() == NarrationPlayer.State.PLAYING) {
            start(context, player, activeTitle);
        }
    }

    static void stop(Context context, NarrationPlayer player) {
        if (activePlayer.get() != player) return;
        activePlayer = new WeakReference<>(null);
        context.stopService(new Intent(context, NarrationPlaybackService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_PAUSE.equals(intent.getAction())) {
            NarrationPlayer player = activePlayer.get();
            if (player != null) player.pause(); // pause가 stop을 불러 서비스를 끝낸다.
            else stopSelf();
            return START_NOT_STICKY;
        }
        String title = intent == null ? null : intent.getStringExtra(EXTRA_TITLE);
        startForeground(NOTIFICATION_ID, notification(title),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        if (activePlayer.get() == null) stopSelf(); // 시작 직후 이미 멈췄으면 남지 않는다.
        return START_NOT_STICKY;
    }

    private Notification notification(String title) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
                getString(R.string.narration_channel), NotificationManager.IMPORTANCE_LOW));

        // 알림을 누르면 기존 해설 화면으로 돌아간다(새 화면을 만들지 않는다).
        Intent open = new Intent(this, kr.doggabi.masil.HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent pause = PendingIntent.getService(this, 1,
                new Intent(this, NarrationPlaybackService.class).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_headphone)
                .setContentTitle(title != null ? title : getString(R.string.narration_app_name))
                .setContentText(getString(R.string.narration_notification_playing))
                .setContentIntent(content)
                .addAction(R.drawable.ic_pause_small, getString(R.string.narration_pause), pause)
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
