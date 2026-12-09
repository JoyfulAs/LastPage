package app.lastpage;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** All data lives in private SharedPreferences on the phone. */
final class Store {
    private final SharedPreferences p;
    Store(Context c) { p = c.getSharedPreferences("lastpage", Context.MODE_PRIVATE); }

    static String day(long when) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(when)); }
    private static String today() { return day(System.currentTimeMillis()); }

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
        String d = today();
        long sum = 0;
        for (Rules.App a : Rules.App.values()) sum += used(d, a);
        return sum;
    }

    void add(Rules.App app, long millis) {
        String d = today();
        p.edit().putLong("t." + d + "." + app.name(), used(d, app) + millis).apply();
    }

    /** Extra minutes the user added for today. */
    int bonus() { return p.getInt("bonus." + today(), 0); }
    int extras() { return p.getInt("extra." + today(), 0); }

    void extend() {
        String d = today();
        p.edit().putInt("bonus." + d, Rules.bonusAfterExtension(bonus(), usedToday(), limit()))
                .putInt("extra." + d, extras() + 1).apply();
    }

    long swipes(String day, Rules.App app) { return p.getLong("s." + day + "." + app.name(), 0); }

    void addSwipe(Rules.App app) {
        String d = today();
        p.edit().putLong("s." + d + "." + app.name(), swipes(d, app) + 1).apply();
    }

    String stateJson(boolean usage, boolean overlay, boolean counter) {
        try {
            JSONArray days = new JSONArray();
            for (int i = 13; i >= 0; i--) {
                Calendar c = Calendar.getInstance();
                c.add(Calendar.DAY_OF_MONTH, -i);
                String d = day(c.getTimeInMillis());
                JSONObject o = new JSONObject().put("day", d);
                for (Rules.App a : Rules.App.values()) o.put(a.name(), used(d, a)).put("sw_" + a.name(), swipes(d, a));
                days.put(o);
            }
            return new JSONObject().put("limit", limit()).put("firstLimit", p.getInt("firstLimit", 0))
                    .put("bonus", bonus()).put("extras", extras())
                    .put("usage", usage).put("overlay", overlay).put("counter", counter)
                    .put("days", days).put("changes", changes()).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
}
