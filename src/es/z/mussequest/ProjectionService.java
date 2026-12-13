package es.z.mussequest;
import android.app.*;
import android.content.Intent;
import android.os.IBinder;
/** FGS mediaProjection requerido en Android 14+ para el fallback del post. */
public class ProjectionService extends Service {
    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("musse-mr", "Musse viendo a través", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "musse-mr")
            .setContentTitle("Musse").setContentText("Viendo a través (pantalla MR compartida)")
            .setSmallIcon(android.R.drawable.presence_video_online).build();
        if (android.os.Build.VERSION.SDK_INT >= 29)
            startForeground(7, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else startForeground(7, n);
    }
    @Override public int onStartCommand(Intent i, int f, int id) { return START_STICKY; }
    @Override public IBinder onBind(Intent i) { return null; }
}
