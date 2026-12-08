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

    static String day(long when) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(when)); }

    /** 0 means the user has not chosen a limit yet, so nothing is blocked. */
    int limit() { return p.getInt("limit", 0); }

    void setLimit(int minutes) {
        int old = limit();
        if (minutes < 1 || minutes > 24 * 60 || minutes == old) return;
        SharedPreferences.Editor e = p.edit().putInt("limit", minutes);
        if (old > 0) { // the first choice is not a change
            try {
                JSONArray log = changes();
                log.put(new JSONObject().put("at", System.currentTimeMillis()).put("from", old).put("to", minutes));
                e.putString("changes", log.toString());
            } catch (JSONException ex) { throw new IllegalStateException(ex); }
        } else e.putInt("firstLimit", minutes);
        e.apply();
    }

    JSONArray changes() {
        try { return new JSONArray(p.getString("changes", "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    long used(String day, Rules.App app) { return p.getLong("t." + day + "." + app.name(), 0); }

    long usedToday() {
        String d = day(System.currentTimeMillis());
        long sum = 0;
        for (Rules.App a : Rules.App.values()) sum += used(d, a);
        return sum;
    }

    void add(Rules.App app, long millis) {
        String d = day(System.currentTimeMillis());
        p.edit().putLong("t." + d + "." + app.name(), used(d, app) + millis).apply();
    }

    void setReport(Rules.App app, String text) { p.edit().putString("report." + app.name(), text).apply(); }

    String reports() {
        StringBuilder b = new StringBuilder();
        for (Rules.App a : Rules.App.values())
            b.append(a.name()).append(": ").append(p.getString("report." + a.name(), "not seen yet")).append("\n\n");
        return b.toString();
    }

    String stateJson(boolean serviceOn) {
        try {
            JSONArray days = new JSONArray();
            for (int i = 6; i >= 0; i--) {
                java.util.Calendar c = java.util.Calendar.getInstance();
                c.add(java.util.Calendar.DAY_OF_MONTH, -i);
                String d = day(c.getTimeInMillis());
                JSONObject o = new JSONObject().put("day", d);
                for (Rules.App a : Rules.App.values()) o.put(a.name(), used(d, a));
                days.put(o);
            }
            return new JSONObject().put("limit", limit()).put("firstLimit", p.getInt("firstLimit", 0))
                    .put("serviceOn", serviceOn).put("days", days).put("changes", changes()).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
}
