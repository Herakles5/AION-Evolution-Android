package com.buddyapps.aievolutionengine;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/**
 * Receives the framework PackageInstaller commit broadcast for an AION Evolution
 * in-app update. Relaunches the app after a successful install and reports
 * failures via a notification.
 */
public class UpdateInstallReceiver extends BroadcastReceiver {
    private static final String CHANNEL_ID = "app_updates";
    private static final int NOTIFICATION_ID = 1100;

    @Override
    public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent next = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (next != null) {
                next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(next);
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            ensureChannel(context);
            Notification notification = new Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("AION Evolution update installed – restart the app to use it")
                    .setAutoCancel(true)
                    .build();
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            manager.notify(NOTIFICATION_ID, notification);
        } else {
            ensureChannel(context);
            Notification notification = new Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Update failed (status " + status + ")")
                    .setAutoCancel(true)
                    .build();
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            manager.notify(NOTIFICATION_ID, notification);
        }
    }

    private static void ensureChannel(Context context) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "AION updates", NotificationManager.IMPORTANCE_DEFAULT));
        }
    }
}
