package uk.inworks.myspace;

// Recovered 30.11.2026 from my-space.apk 1.4 (code 5) with jadx 1.5.7.

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

public class MySpaceMessagingService extends FirebaseMessagingService {
    static final String CHANNEL = "myspace_notifications";
    static final String PREFS = "myspace_push";

    @Override
    public void onNewToken(String token) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("token", token).apply();
        MainActivity.onPushToken(token);
    }

    /** Server sends data messages {title, body, url, tag}. */
    @Override
    public void onMessageReceived(RemoteMessage message) {
        Map<String, String> data = message.getData();
        String title = valueOr(data.get("title"), "My Space");
        String body = valueOr(data.get("body"), "");
        String url = MainActivity.safeUrl(data.get("url"));
        String tag = valueOr(data.get("tag"), url);
        if (body.isEmpty() && message.getNotification() != null) {
            title = valueOr(message.getNotification().getTitle(), title);
            body = valueOr(message.getNotification().getBody(), body);
        }
        show(this, title, body, url, tag);
    }

    static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, context.getString(R.string.push_channel), NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.push_channel_hint));
        nm.createNotificationChannel(channel);
    }

    @SuppressWarnings("deprecation")
    private static void show(Context context, String title, String body, String url, String tag) {
        ensureChannel(context);
        Intent intent = new Intent(context, MainActivity.class);
        intent.setAction(Intent.ACTION_VIEW);
        intent.putExtra(MainActivity.EXTRA_URL, url);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, tag.hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL)
                : new Notification.Builder(context);
        builder.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pending);

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.notify(tag, 1, builder.build());
            } catch (SecurityException ignored) {
            }
        }
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }
}
