package org.zutcampus.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class CampusStore {
    record Reading(String amount, String unit, Instant savedAt) {}

    private final SharedPreferences preferences;

    CampusStore(Context context) {
        preferences = context.getSharedPreferences("campus", Context.MODE_PRIVATE);
    }

    List<Lesson> lessons() {
        List<Lesson> lessons = new ArrayList<>();
        JSONArray saved;
        try {
            saved = new JSONArray(preferences.getString("lessons", "[]"));
        } catch (JSONException unreadable) {
            return lessons;
        }
        for (int index = 0; index < saved.length(); index++) {
            try {
                JSONObject item = saved.getJSONObject(index);
                lessons.add(new Lesson(item.getString("title"), item.getString("room"),
                        LocalDateTime.parse(item.getString("starts")), LocalDateTime.parse(item.getString("ends")),
                        readSource(item)));
            } catch (JSONException | DateTimeParseException | IllegalArgumentException unreadable) {
                // Keep the other saved lessons.
            }
        }
        lessons.sort(Comparator.comparing(Lesson::starts));
        return lessons;
    }

    boolean saveLessons(List<Lesson> lessons) {
        JSONArray saved = new JSONArray();
        try {
            for (Lesson lesson : lessons) {
                saved.put(new JSONObject().put("title", lesson.title()).put("room", lesson.room())
                        .put("starts", lesson.starts().toString()).put("ends", lesson.ends().toString())
                        .put("source", lesson.source().name()).put("imported", lesson.imported()));
            }
        } catch (JSONException invalid) {
            return false;
        }
        return preferences.edit().putString("lessons", saved.toString()).commit();
    }

    static Lesson.Source readSource(JSONObject item) {
        return item.has("source") ? Lesson.Source.valueOf(item.optString("source"))
                : item.optBoolean("imported", false) ? Lesson.Source.ICS : Lesson.Source.MANUAL;
    }

    Reading reading(CampusService service) {
        String key = service.name();
        String amount = preferences.getString(key + ".amount", "");
        if (amount.isEmpty()) return null;
        return new Reading(amount, preferences.getString(key + ".unit", service.defaultUnit),
                Instant.ofEpochMilli(preferences.getLong(key + ".timestamp", 0)));
    }

    boolean saveReading(CampusService service, String amount, String unit) {
        String key = service.name();
        return preferences.edit().putString(key + ".amount", amount).putString(key + ".unit", unit)
                .putLong(key + ".timestamp", System.currentTimeMillis()).commit();
    }

    String waterLink() {
        return preferences.getString("water.link", "");
    }

    boolean saveWaterLink(String link) {
        return preferences.edit().putString("water.link", link).commit();
    }
}
