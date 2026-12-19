package net.studyinbox.schedule;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

final class TeachingWeekSettings {
    static void show(Activity activity, ScheduleStore store, Runnable changed) {
        LocalDate current = store.firstTeachingMonday();
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
            .setTitle("教学周起点")
            .setMessage(current == null
                ? "请选择学校校历上第 1 周的周一。"
                : "当前第 1 周周一是 " + current + "。换学期时可在这里更新。")
            .setPositiveButton(current == null ? "选择日期" : "更改日期", (d, w) -> pick(activity, store, changed, current))
            .setNegativeButton("取消", null);
        if (current != null) {
            dialog.setNeutralButton("清除设置", (d, w) -> {
                store.firstTeachingMonday(null);
                changed.run();
            });
        }
        dialog.show();
    }

    private static void pick(Activity activity, ScheduleStore store, Runnable changed, LocalDate current) {
        LocalDate initial = current == null
            ? LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) : current;
        new DatePickerDialog(activity, (view, year, month, day) -> {
            LocalDate selected = LocalDate.of(year, month + 1, day);
            LocalDate monday = selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            if (selected.equals(monday)) {
                store.firstTeachingMonday(monday);
                changed.run();
                return;
            }
            new AlertDialog.Builder(activity).setTitle("使用这一周的周一？")
                .setMessage("所选日期是 " + selected + "。该周周一为 " + monday + "。")
                .setPositiveButton("设为第 1 周周一", (d, w) -> {
                    store.firstTeachingMonday(monday);
                    changed.run();
                })
                .setNegativeButton("重新选择", (d, w) -> pick(activity, store, changed, selected))
                .show();
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
    }

    private TeachingWeekSettings() {}
}
