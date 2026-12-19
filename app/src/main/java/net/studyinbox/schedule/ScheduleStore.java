package net.studyinbox.schedule;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class ScheduleStore {
    private final SharedPreferences prefs;

    ScheduleStore(Context context) {
        prefs = context.getSharedPreferences("schedule", Context.MODE_PRIVATE);
    }

    String draft() {
        return prefs.getString("draft", "");
    }

    void draft(String source) {
        prefs.edit().putString("draft", source).apply();
    }

    LocalDate firstTeachingMonday() {
        String value = prefs.getString("teachingWeekMonday", "");
        return value.isEmpty() ? null : LocalDate.parse(value);
    }

    void firstTeachingMonday(LocalDate date) {
        if (date == null) prefs.edit().remove("teachingWeekMonday").apply();
        else prefs.edit().putString("teachingWeekMonday", date.toString()).apply();
    }

    boolean remindersEnabled() {
        return prefs.getBoolean("remindersEnabled", false);
    }

    void remindersEnabled(boolean enabled) {
        prefs.edit().putBoolean("remindersEnabled", enabled).apply();
    }

    void markReminded(Set<String> delivered) {
        List<JSONObject> items = items();
        try {
            for (JSONObject item : items) {
                if (delivered.contains(item.optString("id"))) item.put("reminderDelivered", true);
            }
        } catch (JSONException invalid) {
            throw new IllegalStateException("Cannot save reminder status", invalid);
        }
        prefs.edit().putString("items", new JSONArray(items).toString()).apply();
    }

    List<JSONObject> items() {
        List<JSONObject> items = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString("items", "[]"));
            for (int i = 0; i < array.length(); i++) items.add(array.getJSONObject(i));
        } catch (JSONException invalid) {
            throw new IllegalStateException("Invalid saved schedule", invalid);
        }
        items.sort(Comparator.comparing((JSONObject i) -> i.optString("date").isEmpty()
            ? "9999-99-99" : i.optString("date")).thenComparing(i -> i.optString("time")));
        return items;
    }

    boolean add(List<NoticeParser.Item> batch) {
        List<JSONObject> items = items();
        try {
            for (NoticeParser.Item item : batch) {
                boolean duplicate = items.stream().anyMatch(saved ->
                    saved.optString("title").equals(item.title) && saved.optString("date").equals(item.date)
                    && saved.optString("time").equals(item.time) && saved.optString("place").equals(item.place)
                    && saved.optInt("kind") == item.kind && saved.optString("source").equals(item.source));
                if (duplicate) continue;
                items.add(new JSONObject()
                    .put("id", UUID.randomUUID().toString()).put("title", item.title)
                    .put("date", item.date).put("time", item.time).put("place", item.place)
                    .put("kind", item.kind).put("source", item.source));
            }
        } catch (JSONException invalid) {
            throw new IllegalStateException("Invalid schedule item", invalid);
        }
        return prefs.edit().putString("items", new JSONArray(items).toString()).remove("draft").commit();
    }

    boolean delete(String id) {
        List<JSONObject> items = items();
        items.removeIf(item -> item.optString("id").equals(id));
        return prefs.edit().putString("items", new JSONArray(items).toString()).commit();
    }
}
