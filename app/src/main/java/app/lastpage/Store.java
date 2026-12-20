package app.lastpage;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** All data lives in private SharedPreferences on the phone. */
final class Store {
    private final SharedPreferences p;
    Store(Context c) { p = c.getSharedPreferences("lastpage", Context.MODE_PRIVATE); }

    static String day(long when) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(when));
    }

    /** 0 means the user has not chosen a limit yet, so nothing is blocked. */
    int limit() { return p.getInt("limit", 0); }

    void setLimit(int minutes) {
        int old = limit();
        if (minutes < 1 || minutes > 24 * 60 || minutes == old) return;
        SharedPreferences.Editor e = p.edit().putInt("limit", minutes);
        if (old > 0) {
            try {
                JSONArray log = changes();
                log.put(new JSONObject().put("at", System.currentTimeMillis())
                        .put("from", old).put("to", minutes));
                e.putString("changes", log.toString());
            } catch (JSONException ex) {
                throw new IllegalStateException(ex);
            }
        } else {
            e.putInt("firstLimit", minutes);
        }
        e.apply();
    }

    JSONArray changes() {
        try {
            return new JSONArray(p.getString("changes", "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    long used(String day, Rules.App app) {
        return p.getLong("t." + day + "." + app.name(), 0);
    }

    long usedToday() {
        String today = day(System.currentTimeMillis());
        long sum = 0;
        for (Rules.App app : Rules.App.values()) sum += used(today, app);
        return sum;
    }

    void add(Rules.App app, long millis) {
        if (millis <= 0) return;
        String today = day(System.currentTimeMillis());
        p.edit().putLong("t." + today + "." + app.name(), used(today, app) + millis).apply();
    }

    void setReport(Rules.App app, String text) {
        if (app == null) return;
        String key = "report." + app.name();
        if (!text.equals(p.getString(key, null))) {
            p.edit().putString(key, text).apply();
        }
    }

    String reports() {
        StringBuilder b = new StringBuilder();
        for (Rules.App app : Rules.App.values()) {
            b.append(app.name()).append(": ")
                    .append(p.getString("report." + app.name(), "not seen yet"))
                    .append("\n\n");
        }
        return b.toString();
    }

    String stateJson(boolean serviceOn) {
        try {
            JSONArray days = new JSONArray();
            for (int i = 6; i >= 0; i--) {
                java.util.Calendar c = java.util.Calendar.getInstance();
                c.add(java.util.Calendar.DAY_OF_MONTH, -i);
                String date = day(c.getTimeInMillis());
                JSONObject item = new JSONObject().put("day", date);
                for (Rules.App app : Rules.App.values()) {
                    item.put(app.name(), used(date, app));
                }
                days.put(item);
            }
            return new JSONObject().put("limit", limit())
                    .put("firstLimit", p.getInt("firstLimit", 0))
                    .put("serviceOn", serviceOn)
                    .put("days", days)
                    .put("changes", changes()).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
