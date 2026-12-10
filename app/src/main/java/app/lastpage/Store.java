package app.lastpage;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** All data lives in private SharedPreferences on the phone. */
final class Store {
    private final SharedPreferences p;
    Store(Context c) { p = c.getSharedPreferences("lastpage", Context.MODE_PRIVATE); }

    static String day(long when) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(when)); }
    private static String today() { return day(System.currentTimeMillis()); }

    String lang() { return p.getString("lang", "en"); }
    void setLang(String l) { if ("ar".equals(l) || "en".equals(l)) p.edit().putString("lang", l).apply(); }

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

    /* ---------- locked apps ---------- */

    Set<String> locked() {
        Set<String> out = new LinkedHashSet<>();
        String saved = p.getString("locked", null);
        if (saved == null) { out.addAll(Arrays.asList(Rules.DEFAULT_PACKAGES)); return out; }
        try {
            JSONArray a = new JSONArray(saved);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException e) { out.addAll(Arrays.asList(Rules.DEFAULT_PACKAGES)); }
        return out;
    }

    private void saveLocked(Set<String> s) { p.edit().putString("locked", new JSONArray(s).toString()).apply(); }

    String label(String id) {
        switch (id) {
            case "TIKTOK": return "TikTok";
            case "INSTAGRAM": return "Instagram";
            case "YOUTUBE": return "YouTube";
            default: return p.getString("label." + id, id);
        }
    }

    void lock(String pkg, String label) {
        Set<String> s = locked();
        s.add(pkg);
        saveLocked(s);
        if (Rules.idFor(pkg).equals(pkg)) p.edit().putString("label." + pkg, label).apply();
    }

    /** Removes every package that shows under this name, so the three TikTok versions go together. */
    void unlockLabel(String label) {
        Set<String> s = locked();
        for (String pkg : new HashSet<>(s)) if (label(Rules.idFor(pkg)).equals(label)) s.remove(pkg);
        saveLocked(s);
    }

    /* ---------- time ---------- */

    long used(String day, String id) { return p.getLong("t." + day + "." + id, 0); }

    /** All time today, including apps that were locked earlier and have since been removed. */
    long usedToday() {
        String prefix = "t." + today() + ".";
        long sum = 0;
        for (Map.Entry<String, ?> e : p.getAll().entrySet())
            if (e.getKey().startsWith(prefix) && e.getValue() instanceof Long) sum += (Long) e.getValue();
        return sum;
    }

    void add(String id, long millis) {
        String d = today();
        p.edit().putLong("t." + d + "." + id, used(d, id) + millis).apply();
    }

    /* ---------- sets ---------- */

    int sets() { return p.getInt("sets", 1); }
    int unlocked() { return Math.min(Math.max(1, p.getInt("unlocked." + today(), 1)), sets()); }
    long baseMillis() { return Rules.baseMillis(limit(), sets(), unlocked()); }
    boolean limitReached() { return Rules.limitReached(usedToday(), limit(), sets(), unlocked(), bonus()); }

    void setSets(int n) {
        int old = sets();
        if (n < 1 || n > 12 || n == old) return;
        p.edit().putInt("sets", n).apply();
        try { log(new JSONObject().put("type", "sets").put("from", old).put("to", n)); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    /** Only works once the current set is used up. Starting a set is saved. */
    boolean startNextSet() {
        if (!limitReached() || unlocked() >= sets()) return false;
        p.edit().putInt("unlocked." + today(), unlocked() + 1).apply();
        try { log(new JSONObject().put("type", "set").put("n", unlocked())); }
        catch (JSONException e) { throw new IllegalStateException(e); }
        return true;
    }

    /* ---------- extra minutes, message passes, swipes ---------- */

    int bonus() { return p.getInt("bonus." + today(), 0); }
    int extras() { return p.getInt("extra." + today(), 0); }

    /** app is the covered app's id, or null when pressed inside Last Page. Every press is saved. */
    void extend(String app) {
        String d = today();
        int now = Rules.bonusAfterExtension(bonus(), usedToday(), baseMillis());
        p.edit().putInt("bonus." + d, now).putInt("extra." + d, extras() + 1).apply();
        try { log(new JSONObject().put("type", "extend").put("app", app == null ? "" : app).put("bonus", now)); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    void logMessages(String app) {
        try { log(new JSONObject().put("type", "messages").put("app", app == null ? "" : app)); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    JSONArray events() {
        try { return new JSONArray(p.getString("events", "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    private void log(JSONObject event) throws JSONException {
        JSONArray all = events();
        all.put(event.put("at", System.currentTimeMillis()));
        JSONArray keep = new JSONArray();
        for (int i = Math.max(0, all.length() - 1000); i < all.length(); i++) keep.put(all.get(i));
        p.edit().putString("events", keep.toString()).apply();
    }

    long swipes(String day, String id) { return p.getLong("s." + day + "." + id, 0); }

    void addSwipe(String id) {
        String d = today();
        p.edit().putLong("s." + d + "." + id, swipes(d, id) + 1).apply();
    }

    /* ---------- everything the screens need ---------- */

    String stateJson(boolean usage, boolean overlay, boolean counter) {
        try {
            String[] dayKeys = new String[14];
            Map<String, JSONObject> times = new HashMap<>(), swipes = new HashMap<>();
            for (int i = 13, k = 0; i >= 0; i--, k++) {
                Calendar c = Calendar.getInstance();
                c.add(Calendar.DAY_OF_MONTH, -i);
                dayKeys[k] = day(c.getTimeInMillis());
                times.put(dayKeys[k], new JSONObject());
                swipes.put(dayKeys[k], new JSONObject());
            }
            Set<String> lockedIds = new LinkedHashSet<>();
            for (String pkg : locked()) lockedIds.add(Rules.idFor(pkg));
            Set<String> ids = new LinkedHashSet<>(lockedIds);

            for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
                String key = e.getKey();
                if (key.length() < 14 || key.charAt(12) != '.' || !(e.getValue() instanceof Long)) continue;
                boolean isTime = key.startsWith("t."), isSwipe = key.startsWith("s.");
                if (!isTime && !isSwipe) continue;
                String d = key.substring(2, 12), id = key.substring(13);
                JSONObject target = (isTime ? times : swipes).get(d);
                if (target == null) continue;
                target.put(id, (long) (Long) e.getValue());
                ids.add(id);
            }

            JSONArray days = new JSONArray(), apps = new JSONArray(), lockedList = new JSONArray();
            for (String d : dayKeys) days.put(new JSONObject().put("day", d).put("t", times.get(d)).put("s", swipes.get(d)));
            for (String id : ids) apps.put(new JSONObject().put("id", id).put("label", label(id)).put("locked", lockedIds.contains(id)));
            for (String pkg : locked()) lockedList.put(new JSONObject().put("pkg", pkg).put("label", label(Rules.idFor(pkg))));

            return new JSONObject().put("limit", limit()).put("firstLimit", p.getInt("firstLimit", 0))
                    .put("bonus", bonus()).put("extras", extras())
                    .put("sets", sets()).put("unlocked", unlocked()).put("lang", lang())
                    .put("usage", usage).put("overlay", overlay).put("counter", counter)
                    .put("apps", apps).put("locked", lockedList)
                    .put("days", days).put("changes", changes()).put("events", events()).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
}
