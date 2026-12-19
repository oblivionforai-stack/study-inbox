package net.studyinbox.schedule;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import org.json.JSONObject;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class ScheduleReminder extends BroadcastReceiver {
    private static final String CHANNEL = "schedule_reminders";
    private static final long LEAD_TIME = TimeUnit.MINUTES.toMillis(30);
    private static final int NOTIFICATION_ID = 1;

    @Override public void onReceive(Context context, Intent intent) {
        refresh(context);
    }

    static boolean notificationsAllowed(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            && manager.areNotificationsEnabled()
            && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    static boolean exactAllowed(Context context) {
        return context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static void ensureChannel(Context context) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "日程提醒", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("事项开始或作业截止前的提醒");
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    static void refresh(Context context) {
        ScheduleStore store = new ScheduleStore(context);
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent pending = PendingIntent.getBroadcast(context, 61,
            new Intent(context, ScheduleReminder.class), PendingIntent.FLAG_IMMUTABLE);
        if (!store.remindersEnabled() || !notificationsAllowed(context)) {
            alarms.cancel(pending);
            return;
        }

        ensureChannel(context);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        long now = System.currentTimeMillis();
        long next = Long.MAX_VALUE;
        ZoneId zone = ZoneId.systemDefault();
        Set<String> delivered = new HashSet<>();

        for (JSONObject item : store.items()) {
            String id = item.optString("id");
            long start = startMillis(item, zone);
            if (id.isEmpty() || start <= now || item.optBoolean("reminderDelivered")) continue;
            long target = start - LEAD_TIME;
            if (target > now) {
                next = Math.min(target, next);
                continue;
            }
            if (!notificationsAllowed(context)) break;
            String label = item.optString("time") + (item.optInt("kind") == 1 ? " 截止" : " 开始");
            String place = item.optString("place").strip();
            if (!place.isEmpty()) label += " · " + place;
            Notification notification = builder(context, item.optString("title"), label)
                .setTimeoutAfter(start - now)
                .setOngoing(true)
                .build();
            notifications.notify(id, NOTIFICATION_ID, notification);
            delivered.add(id);
        }
        if (!delivered.isEmpty()) store.markReminded(delivered);
        if (next == Long.MAX_VALUE) {
            alarms.cancel(pending);
            return;
        }
        if (alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending);
                return;
            } catch (SecurityException ignored) {
                // The special access may have been revoked during this call.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending);
    }

    private static long startMillis(JSONObject item, ZoneId zone) {
        try {
            return LocalDateTime.parse(item.optString("date") + "T" + item.optString("time"))
                .atZone(zone).toInstant().toEpochMilli();
        } catch (DateTimeException invalid) {
            return Long.MIN_VALUE;
        }
    }

    static void cancelItem(Context context, String id) {
        context.getSystemService(NotificationManager.class).cancel(id, NOTIFICATION_ID);
        refresh(context);
    }

    static void disable(Context context) {
        new ScheduleStore(context).remindersEnabled(false);
        context.getSystemService(NotificationManager.class).cancelAll();
        refresh(context);
    }

    static void testNotification(Context context) {
        if (!notificationsAllowed(context)) return;
        ensureChannel(context);
        Notification test = builder(context, "学习日程测试通知", "你已允许学习日程发送通知。")
            .setAutoCancel(true)
            .setTimeoutAfter(TimeUnit.MINUTES.toMillis(2))
            .build();
        context.getSystemService(NotificationManager.class).notify("test", NOTIFICATION_ID, test);
    }

    private static Notification.Builder builder(Context context, String title, String detail) {
        PendingIntent openApp = PendingIntent.getActivity(context, 62,
            new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(new Notification.BigTextStyle().bigText(detail))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp);
    }
}
