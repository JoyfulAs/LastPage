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
    boolean langChosen() { return p.contains("lang"); }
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
        out.addAll(Arrays.asList(Rules.DEFAULT_PACKAGES)); // the three main apps are always locked
        if (saved == null) return out;
        try {
            JSONArray a = new JSONArray(saved);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException e) { /* defaults only */ }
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
        for (String pkg : new HashSet<>(s))
            if (!Rules.isMain(Rules.idFor(pkg)) && label(Rules.idFor(pkg)).equals(label)) s.remove(pkg);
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
        SharedPreferences.Editor e = p.edit().putLong("t." + d + "." + id, used(d, id) + millis);
        if (Rules.isMain(id) && !p.getBoolean("firstDone." + d + "." + id, false))
            e.putLong("first." + d + "." + id, firstUsed(id) + millis);
        e.apply();
    }

    /* ---------- first opening of the day ---------- */

    int firstCapSaved() { return p.getInt("firstCap", 0); }
    int firstCap() { return Rules.effectiveFirstCap(firstCapSaved(), limit()); }
    long firstUsed(String id) { return p.getLong("first." + today() + "." + id, 0); }
    boolean firstDone(String id) { return p.getBoolean("firstDone." + today() + "." + id, false); }

    /** True while the first session of the day for this app has used up its allowance. */
    boolean firstCapReached(String id) {
        return Rules.isMain(id) && !firstDone(id) && Rules.firstCapReached(firstUsed(id), firstCap());
    }

    /** Called when the app is left. The first session is over once any time was spent in it. */
    void endSession(String id) {
        if (!Rules.isMain(id) || firstDone(id) || firstUsed(id) <= 0) return;
        p.edit().putBoolean("firstDone." + today() + "." + id, true).apply();
    }

    void setFirstCap(int minutes) {
        int max = Rules.maxFirstCapMinutes(limit());
        int old = firstCap();
        if (minutes < 0 || minutes > max || minutes == old) return;
        p.edit().putInt("firstCap", minutes).apply();
        try { log(new JSONObject().put("type", "firstcap").put("from", old).put("to", minutes)); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    /* ---------- sets ---------- */

    int sets() { return p.getInt("sets", 1); }
    int unlocked() { return Math.min(Math.max(1, p.getInt("unlocked." + today(), 1)), sets()); }
    long naturalMillis() { return Rules.baseMillis(limit(), sets(), unlocked()); }
    long cap() { return p.getLong("cap." + today(), 0); }
    /** True when a change of sets is holding back part of the current set. */
    boolean totalSpent() { return Rules.totalSpent(usedToday(), limit()); }
    boolean capped() { return !totalSpent() && cap() > 0 && cap() < naturalMillis(); }
    long baseMillis() { return totalSpent() ? limit() * 60_000L : Rules.effectiveBase(naturalMillis(), cap()); }
    boolean limitReached() { return limit() > 0 && usedToday() >= baseMillis() + bonus() * 60_000L; }

    void setSets(int n) {
        int old = sets();
        if (n < 1 || n > 12 || n == old || n < Rules.minSetsToday(usedToday(), old)) return;
        long total = limit() * 60_000L, openNow = baseMillis();
        int open = Rules.unlockedAfterResize(limit(), old, unlocked(), n);
        SharedPreferences.Editor ed = p.edit().putInt("sets", n).putInt("unlocked." + today(), open);
        if (openNow < total) ed.putLong("cap." + today(), openNow); else ed.remove("cap." + today());
        ed.apply();
        try { log(new JSONObject().put("type", "sets").put("from", old).put("to", n)); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    /** Only works once the current set is used up. Starting a set is saved. */
    boolean startNextSet() {
        if (!limitReached() || totalSpent()) return false;
        if (capped()) { // the rest of the current set, held back after a change of sets
            p.edit().remove("cap." + today()).apply();
            try { log(new JSONObject().put("type", "set").put("n", unlocked())); }
            catch (JSONException e) { throw new IllegalStateException(e); }
            return true;
        }
        if (unlocked() >= sets()) return false;
        p.edit().putInt("unlocked." + today(), unlocked() + 1).apply();
        try { log(new JSONObject().put("type", "set").put("n", unlocked())); }
        catch (JSONException e) { throw new IllegalStateException(e); }
        return true;
    }

    /* ---------- extra minutes and message passes ---------- */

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

    /* ---------- quests (the to-do list) ---------- */

    JSONArray quests() {
        try { return new JSONArray(p.getString("quests", "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    private static long dayStart(String d) {
        try { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d).getTime(); }
        catch (Exception e) { return System.currentTimeMillis(); }
    }

    static String dayOffset(int offset) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, offset);
        return day(c.getTimeInMillis());
    }

    /** Removes finished quests a day after they were finished and unfinished ones 6 days after their day. */
    private JSONArray purge() {
        JSONArray all = quests(), keep = new JSONArray();
        long now = System.currentTimeMillis();
        for (int i = 0; i < all.length(); i++) {
            JSONObject q = all.optJSONObject(i);
            if (q != null && !Rules.questExpired(q.optBoolean("done"), q.optLong("doneAt"), dayStart(q.optString("day")), now)) keep.put(q);
        }
        if (keep.length() != all.length()) p.edit().putString("quests", keep.toString()).apply();
        return keep;
    }

    /** offset 0 is today, 1 is tomorrow. time is "HH:mm" or empty. */
    void addQuest(String text, int offset, String time) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty() || offset < 0 || offset > 1) return;
        if (text.length() > 120) text = text.substring(0, 120);
        if (time == null || !time.matches("([01]\\d|2[0-3]):[0-5]\\d")) time = "";
        JSONArray all = purge();
        if (all.length() >= 100) return;
        try {
            all.put(new JSONObject().put("id", System.currentTimeMillis() * 1000 + all.length()).put("text", text)
                    .put("day", dayOffset(offset)).put("time", time).put("done", false).put("doneAt", 0));
        } catch (JSONException e) { throw new IllegalStateException(e); }
        p.edit().putString("quests", all.toString()).apply();
    }

    void setQuestDone(long id, boolean done) {
        JSONArray all = purge();
        try {
            for (int i = 0; i < all.length(); i++) {
                JSONObject q = all.getJSONObject(i);
                if (q.getLong("id") != id) continue;
                if (q.optBoolean("done") != done) { // keep a count for the weekly summary
                    String k = "qd." + today();
                    p.edit().putInt(k, Math.max(0, p.getInt(k, 0) + (done ? 1 : -1))).apply();
                }
                q.put("done", done).put("doneAt", done ? System.currentTimeMillis() : 0);
            }
        } catch (JSONException e) { throw new IllegalStateException(e); }
        p.edit().putString("quests", all.toString()).apply();
    }

    void removeQuest(long id) {
        JSONArray all = purge(), keep = new JSONArray();
        for (int i = 0; i < all.length(); i++) if (all.optJSONObject(i).optLong("id") != id) keep.put(all.optJSONObject(i));
        p.edit().putString("quests", keep.toString()).apply();
    }

    /** Quests for today whose time has come and that have not been reminded yet. */
    java.util.List<JSONObject> dueReminders() {
        java.util.List<JSONObject> out = new java.util.ArrayList<>();
        String d = today(), nowHm = new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
        JSONArray all = purge();
        for (int i = 0; i < all.length(); i++) {
            JSONObject q = all.optJSONObject(i);
            if (q == null || q.optBoolean("done") || !d.equals(q.optString("day"))) continue;
            String t = q.optString("time");
            if (!t.isEmpty() && t.compareTo(nowHm) <= 0 && !p.getBoolean("notified." + q.optLong("id"), false)) out.add(q);
        }
        return out;
    }

    void markReminded(long id) { p.edit().putBoolean("notified." + id, true).apply(); }

    /** Unfinished quests for today, earliest time first. Quests without a time come last. */
    java.util.List<JSONObject> openToday() {
        java.util.List<JSONObject> out = new java.util.ArrayList<>();
        String d = today();
        JSONArray all = purge();
        for (int i = 0; i < all.length(); i++) {
            JSONObject q = all.optJSONObject(i);
            if (q != null && !q.optBoolean("done") && q.optString("day").compareTo(d) <= 0) out.add(q);
        }
        java.util.Collections.sort(out, (a, b) -> {
            String x = a.optString("time"), y = b.optString("time");
            return (x.isEmpty() ? "99:99" : x).compareTo(y.isEmpty() ? "99:99" : y);
        });
        return out;
    }

    /** Quests finished per day for the last 14 days, oldest first. */
    JSONArray questsDoneSince(int daysBack) {
        JSONArray a = new JSONArray();
        for (int i = daysBack; i >= 0; i--) a.put(p.getInt("qd." + dayOffset(-i), 0));
        return a;
    }

    /* ---------- everything the screens need ---------- */

    String stateJson(boolean usage, boolean overlay) {
        try {
            String[] dayKeys = new String[14];
            Map<String, JSONObject> times = new HashMap<>();
            for (int i = 13, k = 0; i >= 0; i--, k++) {
                Calendar c = Calendar.getInstance();
                c.add(Calendar.DAY_OF_MONTH, -i);
                dayKeys[k] = day(c.getTimeInMillis());
                times.put(dayKeys[k], new JSONObject());
            }
            Set<String> lockedIds = new LinkedHashSet<>();
            for (String pkg : locked()) lockedIds.add(Rules.idFor(pkg));
            Set<String> ids = new LinkedHashSet<>(lockedIds);

            for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
                String key = e.getKey();
                if (key.length() < 14 || key.charAt(12) != '.' || !(e.getValue() instanceof Long)) continue;
                if (!key.startsWith("t.")) continue;
                String d = key.substring(2, 12), id = key.substring(13);
                JSONObject target = times.get(d);
                if (target == null) continue;
                target.put(id, (long) (Long) e.getValue());
                ids.add(id);
            }

            JSONArray days = new JSONArray(), apps = new JSONArray(), lockedList = new JSONArray();
            for (String d : dayKeys) days.put(new JSONObject().put("day", d).put("t", times.get(d)));
            for (String id : ids) apps.put(new JSONObject().put("id", id).put("label", label(id)).put("locked", lockedIds.contains(id)).put("fixed", Rules.isMain(id)));
            for (String pkg : locked()) lockedList.put(new JSONObject().put("pkg", pkg).put("label", label(Rules.idFor(pkg))));

            JSONObject first = new JSONObject();
            for (String id : new String[]{"TIKTOK", "INSTAGRAM", "YOUTUBE"})
                first.put(id, new JSONObject().put("used", firstUsed(id)).put("done", firstDone(id)));
            return new JSONObject().put("limit", limit()).put("firstCap", firstCap())
                    .put("quests", purge()).put("questsDone", questsDoneSince(13)).put("today", today()).put("tomorrow", dayOffset(1))
                    .put("firstMax", Rules.maxFirstCapMinutes(limit())).put("first", first)
                    .put("langChosen", langChosen()).put("firstLimit", p.getInt("firstLimit", 0))
                    .put("bonus", bonus()).put("extras", extras())
                    .put("sets", sets()).put("minSets", Rules.minSetsToday(usedToday(), sets())).put("unlocked", unlocked()).put("cap", capped() ? cap() : 0).put("spent", totalSpent()).put("lang", lang())
                    .put("usage", usage).put("overlay", overlay)
                    .put("apps", apps).put("locked", lockedList)
                    .put("days", days).put("changes", changes()).put("events", events()).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
}
