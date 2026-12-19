package net.studyinbox.schedule;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.Toast;
import org.json.JSONObject;
import java.time.LocalDate;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int NOTIFICATION_REQUEST = 72;
    private ScheduleStore store;
    private Ui ui;

    @Override protected void onResume() {
        super.onResume();
        store = new ScheduleStore(this);
        ScheduleReminder.refresh(this);
        render();
    }

    private void render() {
        ui = new Ui(this);
        ui.add(ui.body, ui.text("学习日程", 30, Ui.INK, true), 0);
        LinearLayout actions = ui.row(ui.body, 16);
        ui.weight(actions, ui.button("粘贴导入", true, () -> open(ImportActivity.PASTE)), 0);
        ui.weight(actions, ui.button("选截图", false, () -> open(ImportActivity.PICK)), 8);
        ui.add(ui.body, ui.button("添加控制中心按钮", false, this::addTile), 8);
        LocalDate monday = store.firstTeachingMonday();
        String weekLabel = monday == null ? "设置教学周起点" : "第 1 周周一 · " + monday;
        ui.add(ui.body, ui.button(weekLabel, false, () -> TeachingWeekSettings.show(this, store, this::render)), 8);
        String reminderLabel = "日程提醒 · 未开启";
        if (store.remindersEnabled()) {
            reminderLabel = !ScheduleReminder.notificationsAllowed(this) ? "日程提醒 · 需要通知权限"
                : ScheduleReminder.exactAllowed(this) ? "日程提醒 · 提前 30 分钟" : "日程提醒 · 可能延迟";
        }
        ui.add(ui.body, ui.button(reminderLabel, false, this::reminderSettings), 8);

        if (!store.draft().isBlank()) {
            ui.add(ui.body, ui.button("继续上次导入", false, () -> open(null)), 8);
        }

        List<JSONObject> items = store.items();
        LocalDate today = LocalDate.now();
        if (items.isEmpty()) {
            LinearLayout empty = ui.card();
            ui.add(empty, ui.text("还没有日程", 18, Ui.INK, true), 0);
            ui.add(empty, ui.text("复制群通知后粘贴，或从系统分享面板导入文字和截图。", 14, Ui.MUTED, false), 5);
            ui.add(ui.body, empty, 20);
            return;
        }
        String previous = "";
        for (JSONObject item : items) {
            String date = item.optString("date");
            String group = date.isEmpty() ? "时间待定" : date.equals(today.toString()) ? "今天  ·  " + date : date;
            if (!group.equals(previous)) {
                ui.add(ui.body, ui.text(group, 15, Ui.ACCENT, true), 20);
                previous = group;
            }
            showItem(item);
        }
    }

    private void open(String action) {
        startActivity(new Intent(this, ImportActivity.class).setAction(action));
    }

    private void showItem(JSONObject item) {
        LinearLayout card = ui.card();
        ui.add(card, ui.text(item.optString("title"), 18, Ui.INK, true), 0);
        int kind = item.optInt("kind", 3);
        String label = NoticeParser.KINDS[kind];
        String time = item.optString("time");
        String place = item.optString("place");
        if (!time.isEmpty()) label += "  ·  " + time + (kind == 1 ? " 截止" : "");
        if (!place.isEmpty()) label += "  ·  " + place;
        ui.add(card, ui.text(label, 14, Ui.MUTED, false), 4);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(view -> new AlertDialog.Builder(this)
            .setTitle(item.optString("title"))
            .setMessage(item.optString("source"))
            .setPositiveButton("关闭", null)
            .setNeutralButton("删除日程", (d, w) -> confirmDelete(item))
            .show());
        ui.add(ui.body, card, 8);
    }

    private void confirmDelete(JSONObject item) {
        new AlertDialog.Builder(this).setTitle("删除这条日程？")
            .setMessage(item.optString("title")).setNegativeButton("取消", null)
            .setPositiveButton("删除", (dialog, which) -> {
                String id = item.optString("id");
                if (store.delete(id)) {
                    ScheduleReminder.cancelItem(this, id);
                    render();
                } else Toast.makeText(this, "删除失败，请重试", Toast.LENGTH_SHORT).show();
            }).show();
    }

    private void reminderSettings() {
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("日程提醒");
        if (!store.remindersEnabled()) {
            dialog.setMessage("有日期和具体时间的日程会提前 30 分钟提醒，通知保留到事项开始或作业截止。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开启提醒", (d, w) -> {
                    store.remindersEnabled(true);
                    ScheduleReminder.ensureChannel(this);
                    if (ScheduleReminder.notificationsAllowed(this)) {
                        ScheduleReminder.refresh(this);
                        render();
                        reminderSettings();
                    } else requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_REQUEST);
                });
        } else {
            dialog.setNegativeButton("关闭提醒", (d, w) -> {
                ScheduleReminder.disable(this);
                render();
            });
            if (!ScheduleReminder.notificationsAllowed(this)) {
                dialog.setMessage("请在系统设置中允许「学习日程」发送通知，并开启「日程提醒」通知类别。")
                    .setPositiveButton("系统通知设置", (d, w) -> startActivity(
                        new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
            } else if (!ScheduleReminder.exactAllowed(this)) {
                dialog.setMessage("已开启提前 30 分钟提醒。允许「闹钟和提醒」权限后可以更准时，当前可能延迟。")
                    .setPositiveButton("允许精确提醒", (d, w) -> startActivity(
                        new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))))
                    .setNeutralButton("发送测试通知", (d, w) -> ScheduleReminder.testNotification(this));
            } else {
                dialog.setMessage("有日期和具体时间的日程会提前 30 分钟提醒，通知保留到事项开始或作业截止。")
                    .setPositiveButton("发送测试通知", (d, w) -> ScheduleReminder.testNotification(this));
            }
        }
        dialog.show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == NOTIFICATION_REQUEST) {
            ScheduleReminder.refresh(this);
            render();
            if (ScheduleReminder.notificationsAllowed(this)) reminderSettings();
        }
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                getSystemService(StatusBarManager.class).requestAddTileService(
                    new ComponentName(this, ImportTile.class), "剪贴板加日程",
                    Icon.createWithResource(this, R.drawable.ic_tile), getMainExecutor(), code -> {
                        if (code == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                            Toast.makeText(this, "已添加，可在控制中心编辑位置", Toast.LENGTH_LONG).show();
                        } else if (code != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                            showTileHelp();
                        }
                    });
                return;
            } catch (RuntimeException ignored) {
                // Some devices provide only the manual tile editor.
            }
        }
        showTileHelp();
    }

    private void showTileHelp() {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle("添加「剪贴板加日程」")
            .setMessage("从屏幕右上角下拉控制中心，打开「编辑」，找到「剪贴板加日程」并放到首屏。")
            .setPositiveButton("知道了", null).show();
    }
}
