package app.lastpage;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Calendar;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** All data lives in private SharedPreferences on the phone. */
final class Store {
    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.US);
    private static final DateTimeFormatter HM_FORMAT = DateTimeFormatter.ofPattern("HH:mm", Locale.US);

    private final SharedPreferences p;
    Store(Context c) { p = c.getSharedPreferences("lastpage", Context.MODE_PRIVATE); }

    static String day(long when) {
        return Instant.ofEpochMilli(when).atZone(ZoneId.systemDefault()).format(DAY_FORMAT);
    }
    private static String today() { return day(System.currentTimeMillis()); }

    String lang() { return p.getString("lang", "en"); }
    boolean langChosen() { return p.contains("lang"); }
    void setLang(String l) { if ("ar".equals(l) || "en".equals(l)) p.edit().putString("lang", l).apply(); }
    String englishFont() { return "michael"; }
    void setEnglishFont(String f) { /* English typography is fixed to Michael. */ }

    boolean tutorialSeen() { return p.getBoolean("tutorialSeen", false); }
    void markTutorialSeen() { p.edit().putBoolean("tutorialSeen", true).apply(); }

    /** 0 means the user has not chosen a limit yet, so nothing is blocked. */
    int limit() {
        String pendingDay = p.getString("pendingDay", null);
        int stored = p.getInt("limit", 0);
        if (pendingDay != null && today().compareTo(pendingDay) >= 0) {
            stored = Rules.clampDailyLimit(p.getInt("pendingLimit", stored));
            p.edit().putInt("limit", stored)
                    .remove("pendingDay").remove("pendingLimit").apply();
        } else {
            int bounded = Rules.clampDailyLimit(stored);
            if (bounded != stored) p.edit().putInt("limit", bounded).apply();
            stored = bounded;
        }
        int firstLimit = p.getInt("firstLimit", stored);
        int boundedFirstLimit = Rules.clampDailyLimit(firstLimit);
        if (boundedFirstLimit != firstLimit)
            p.edit().putInt("firstLimit", boundedFirstLimit).apply();
        return stored;
    }

    int pendingLimit() {
        limit();
        return p.getString("pendingDay", null) == null
                ? 0 : Rules.clampDailyLimit(p.getInt("pendingLimit", 0));
    }

    /** Lowering applies at once. Raising starts tomorrow, so the limit cannot be stretched in the middle of a day. */
    void setLimit(int minutes) {
        int old = limit();
        if (!Rules.validDailyLimit(minutes)) return;
        if (minutes == old) { p.edit().remove("pendingDay").remove("pendingLimit").apply(); return; } // cancels a waiting raise
        boolean raise = old > 0 && minutes > old;
        SharedPreferences.Editor e = p.edit();
        if (raise) e.putInt("pendingLimit", minutes).putString("pendingDay", dayOffset(1));
        else e.putInt("limit", minutes).remove("pendingLimit").remove("pendingDay");
        if (old > 0) { // the first choice is not a change
            try {
                JSONArray log = changes();
                log.put(new JSONObject().put("at", System.currentTimeMillis()).put("from", old).put("to", minutes).put("pending", raise));
                e.putString("changes", log.toString());
            } catch (JSONException ex) { throw new IllegalStateException(ex); }
        } else e.putInt("firstLimit", minutes).putString("firstDay", today());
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
        String d = today(), totalKey = "total." + d;
        if (p.contains(totalKey)) return Math.max(0, p.getLong(totalKey, 0));
        // One-time migration for existing installs; the 500 ms guard loop then reads one key.
        String prefix = "t." + d + ".";
        long sum = 0;
        for (Map.Entry<String, ?> entry : p.getAll().entrySet())
            if (entry.getKey().startsWith(prefix) && entry.getValue() instanceof Long)
                sum += Math.max(0, (Long) entry.getValue());
        p.edit().putLong(totalKey, sum).apply();
        return sum;
    }

    int appLimit(String id) {
        if (id == null || id.isEmpty()) return 0;
        String key = "appLimit." + id;
        int stored = p.getInt(key, 0);
        int bounded = Rules.clampDailyLimit(stored);
        if (bounded != stored) p.edit().putInt(key, bounded).apply();
        return bounded;
    }
    void setAppLimit(String id, int minutes) {
        if (id == null || id.isEmpty() || minutes < 0 || minutes > Rules.MAX_DAILY_LIMIT_MINUTES) return;
        p.edit().putInt("appLimit." + id, minutes).apply();
    }
    boolean appLimitReached(String id) {
        int minutes = appLimit(id);
        return minutes > 0 && used(today(), id) >= minutes * 60_000L;
    }

    void add(String id, long millis) {
        String d = today();
        SharedPreferences.Editor e = p.edit()
                .putLong("t." + d + "." + id, used(d, id) + millis)
                .putLong("total." + d, usedToday() + millis);
        if (Rules.isMain(id) && !p.getBoolean("firstDone." + d + "." + id, false))
            e.putLong("first." + d + "." + id, firstUsed(id) + millis);
        String hk = "h." + d + "." + String.format(Locale.US, "%02d", Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        e.putLong(hk, p.getLong(hk, 0) + millis);
        e.apply();
    }

    /* ---------- first opening of the day ---------- */

    int firstCapSaved() { return p.getInt("firstCap", 0); }
    int firstCap() { return Rules.effectiveFirstCap(firstCapSaved(), limit()); }
    long firstUsed(String id) { return p.getLong("first." + today() + "." + id, 0); }
    boolean firstDone(String id) { return p.getBoolean("firstDone." + today() + "." + id, false); }

    /** True while the first session of the day for this app has used up its allowance. */
    boolean firstCapReached(String id) {
        return Rules.shouldEnforceFirstSessionCap(id, firstDone(id), firstUsed(id), firstCap());
    }

    /** Called on every confirmed app exit. The first session is complete once any time was spent. */
    void endSession(String id) {
        if (!Rules.isMain(id) || firstDone(id) || !Rules.shouldCompleteFirstSessionOnExit(firstUsed(id))) return;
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

    int messagesUsed() { return p.getInt("msg." + today(), 0); }
    int messagesLeft() { return Math.max(0, Rules.MESSAGE_PASSES_PER_DAY - messagesUsed()); }
    boolean mutedByUs() { return p.getBoolean("mutedByUs", false); }
    void setMutedByUs(boolean on) { p.edit().putBoolean("mutedByUs", on).apply(); }

    void logMessages(String app) {
        p.edit().putInt("msg." + today(), messagesUsed() + 1).apply();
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
        try {
            return LocalDate.parse(d, DAY_FORMAT).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (DateTimeException e) {
            return System.currentTimeMillis();
        }
    }

    static String dayOffset(int offset) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, offset);
        return day(c.getTimeInMillis());
    }

    /** Removes finished quests a day after they were finished and unfinished ones 6 days after their day. */
    private JSONArray purge() {
        JSONArray all = quests(), keep = new JSONArray();
        Set<String> expiredIds = new HashSet<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < all.length(); i++) {
            JSONObject q = all.optJSONObject(i);
            if (q == null) continue;
            if (!Rules.questExpired(q.optBoolean("done"), q.optLong("doneAt"), dayStart(q.optString("day")), now)) {
                keep.put(q);
            } else {
                long id = q.optLong("id");
                if (id > 0) expiredIds.add(Long.toString(id));
            }
        }
        if (keep.length() != all.length()) {
            SharedPreferences.Editor edit = p.edit().putString("quests", keep.toString());
            for (String id : expiredIds) edit.remove("notified." + id);
            edit.apply();
        }
        return keep;
    }

    /** offset 0 is today, through 30 days ahead. time is "HH:mm" or empty. */
    void addQuest(String text, int offset, String time) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty() || !Rules.validQuestOffset(offset)) return;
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
                if (q.optBoolean("done") != done) { // chart the date the quest was actually completed
                    long previousDoneAt = q.optLong("doneAt", 0);
                    String countDay = done ? today() : (previousDoneAt > 0 ? day(previousDoneAt) : today());
                    String k = "qd." + countDay;
                    p.edit().putInt(k, Math.max(0, p.getInt(k, 0) + (done ? 1 : -1))).apply();
                }
                q.put("done", done).put("doneAt", done ? System.currentTimeMillis() : 0);
            }
        } catch (JSONException e) { throw new IllegalStateException(e); }
        p.edit().putString("quests", all.toString()).apply();
    }

    /** Move only an overdue, unfinished quest to tomorrow; its time and history remain intact. */
    boolean moveQuestToTomorrow(long id) {
        JSONArray all = purge();
        String currentDay = today();
        String tomorrow = dayOffset(1);
        try {
            for (int i = 0; i < all.length(); i++) {
                JSONObject q = all.optJSONObject(i);
                if (q == null || q.optLong("id") != id) continue;
                if (!Rules.canMoveQuestToTomorrow(q.optString("day"), q.optBoolean("done"), currentDay))
                    return false;
                q.put("day", tomorrow);
                p.edit().putString("quests", all.toString()).remove("notified." + id).apply();
                return true;
            }
        } catch (JSONException e) { throw new IllegalStateException(e); }
        return false;
    }

    void removeQuest(long id) {
        JSONArray all = purge(), keep = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            JSONObject q = all.optJSONObject(i);
            if (q != null && q.optLong("id") != id) keep.put(q);
        }
        p.edit().putString("quests", keep.toString()).remove("notified." + id).apply();
    }

    /** Quests for today whose time has come and that have not been reminded yet. */
    java.util.List<JSONObject> dueReminders() {
        java.util.List<JSONObject> out = new java.util.ArrayList<>();
        String d = today(), nowHm = hm(System.currentTimeMillis());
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

    /* ---------- bedtime, breaks, note, streak, reasons, backup ---------- */

    boolean bedOn() { return p.getBoolean("bedOn", false); }
    String bedStart() { return p.getString("bedStart", "23:00"); }
    String bedEnd() { return p.getString("bedEnd", "06:00"); }
    private static int nowMinutes() { Calendar c = Calendar.getInstance(); return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE); }
    boolean bedtimeNow() { return bedOn() && Rules.inBedtime(Rules.parseHm(bedStart()), Rules.parseHm(bedEnd()), nowMinutes()); }

    /** The bedtime lock can only be changed while it is not active. */
    void setBedtime(boolean on, String start, String end) {
        if (bedtimeNow() || Rules.parseHm(start) < 0 || Rules.parseHm(end) < 0 || start.equals(end)) return;
        p.edit().putBoolean("bedOn", on).putString("bedStart", start).putString("bedEnd", end).apply();
        try { log(new JSONObject().put("type", "bed").put("on", on).put("start", start).put("end", end)); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    long breakUntil() { return p.getLong("breakUntil", 0); }
    boolean breakNow() { return System.currentTimeMillis() < breakUntil(); }

    /** A break cannot be cancelled. A new one can only make it longer. */
    void startBreak(int hours) {
        if (hours != 1 && hours != 3 && hours != 8) return;
        p.edit().putLong("breakUntil", Math.max(breakUntil(), System.currentTimeMillis() + hours * 3_600_000L)).apply();
        try { log(new JSONObject().put("type", "break").put("hours", hours)); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    static String hm(long ms) {
        return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HM_FORMAT);
    }

    String note() { return p.getString("note", ""); }
    void setNote(String s) {
        s = s == null ? "" : s.trim();
        if (s.length() > 140) s = s.substring(0, 140);
        p.edit().putString("note", s).apply();
    }

    /** First day this install has data for, so days before it never count towards a streak. */
    private String firstDay() {
        String f = p.getString("firstDay", null);
        if (f != null) return f;
        String min = today();
        for (String k : p.getAll().keySet()) if (k.startsWith("t.") && k.length() >= 12 && k.substring(2, 12).compareTo(min) < 0) min = k.substring(2, 12);
        p.edit().putString("firstDay", min).apply();
        return min;
    }

    /** Days in a row (ending today) with total use at or under the limit. */
    int streak() {
        int lim = limit();
        if (lim <= 0) return 0;
        Map<String, Long> perDay = new HashMap<>();
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            String k = e.getKey();
            if (k.startsWith("t.") && k.length() > 13 && e.getValue() instanceof Long)
                perDay.merge(k.substring(2, 12), (Long) e.getValue(), Long::sum);
        }
        String first = firstDay();
        int n = 0;
        for (int i = 0; i < 400; i++) {
            String d = dayOffset(-i);
            if (d.compareTo(first) < 0 || perDay.getOrDefault(d, 0L) > lim * 60_000L) break;
            n++;
        }
        return n;
    }

    int bestStreak() {
        return bestStreak(streak());
    }

    int bestStreak(int currentStreak) {
        int storedBest = p.getInt("best", 0);
        int best = Math.max(storedBest, currentStreak);
        if (best != storedBest) p.edit().putInt("best", best).apply();
        return best;
    }

    boolean askWhy() { return p.getBoolean("askWhy", true); }
    void setAskWhy(boolean on) { p.edit().putBoolean("askWhy", on).apply(); }

    /** True when there is nothing to ask: the first opening of the day is asked once per app. */
    boolean reasonAsked(String id) {
        return limit() <= 0 || !askWhy() || !Rules.isMain(id) || p.getBoolean("asked." + today() + "." + id, false);
    }

    void answerReason(String id, String reason) {
        SharedPreferences.Editor e = p.edit().putBoolean("asked." + today() + "." + id, true);
        if (!"skip".equals(reason)) { String k = "why." + today() + "." + reason; e.putInt(k, p.getInt(k, 0) + 1); }
        e.apply();
    }

    private JSONObject moreState() throws JSONException {
        JSONObject why = new JSONObject();
        long[] hours = new long[24];
        for (int i = 0; i < 7; i++) {
            String d = dayOffset(-i);
            for (String r : new String[]{"bored", "stressed", "notification", "habit"})
                why.put(r, why.optInt(r, 0) + p.getInt("why." + d + "." + r, 0));
            for (int h = 0; h < 24; h++) hours[h] += p.getLong("h." + d + "." + String.format(Locale.US, "%02d", h), 0);
        }
        JSONArray hs = new JSONArray();
        for (long h : hours) hs.put(h);
        int currentStreak = streak();
        return new JSONObject().put("msgLeft", messagesLeft()).put("plusWait", Rules.plusWaitSeconds(extras())).put("pendingLimit", pendingLimit()).put("streak", currentStreak).put("best", bestStreak(currentStreak))
                .put("note", note()).put("bedOn", bedOn()).put("bedStart", bedStart()).put("bedEnd", bedEnd())
                .put("bedNow", bedtimeNow()).put("breakUntil", breakUntil()).put("breakNow", breakNow())
                .put("askWhy", askWhy()).put("why", why).put("hours", hs);
    }

    String exportJson() {
        try {
            JSONObject data = new JSONObject();
            for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
                Object v = e.getValue();
                String type = v instanceof Integer ? "i" : v instanceof Long ? "l" : v instanceof Boolean ? "b" : v instanceof String ? "s" : null;
                if (type != null) data.put(e.getKey(), new JSONArray().put(type).put(v));
            }
            return new JSONObject().put("app", "lastpage").put("v", 1).put("data", data).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    private static boolean importable(String k) {
        for (String x : new String[]{"t.", "h.", "why.", "asked.", "first.", "firstDone.", "unlocked.", "cap.", "bonus.", "extra.", "msg.", "qd.", "notified.", "label.", "appLimit."})
            if (k.startsWith(x)) return true;
        return Arrays.asList("limit", "firstLimit", "sets", "firstCap", "lang", "locked", "changes", "events", "quests", "note",
                "bedOn", "bedStart", "bedEnd", "firstDay", "best", "askWhy", "tutorialSeen").contains(k);
    }

    /** Restores a backup. Only a fresh install accepts one, so it cannot be used to wipe today's use. Returns ok, notfresh or invalid. */
    String importJson(String json) {
        if (limit() > 0) return "notfresh";
        try {
            if (json == null || json.length() > 2_000_000) return "invalid";
            JSONObject root = new JSONObject(json.trim());
            if (!"lastpage".equals(root.optString("app")) || root.optInt("v", -1) != 1) return "invalid";
            JSONObject data = root.getJSONObject("data");
            if (data.length() > 20_000) return "invalid";
            Map<String, Object> staged = new HashMap<>();
            for (Iterator<String> it = data.keys(); it.hasNext(); ) {
                String k = it.next();
                if (!importable(k)) continue;
                JSONArray a = data.getJSONArray(k);
                if (a.length() != 2) return "invalid";
                Object value;
                switch (a.getString(0)) {
                    case "i": value = a.getInt(1); break;
                    case "l": value = a.getLong(1); break;
                    case "b": value = a.getBoolean(1); break;
                    case "s": value = a.getString(1); break;
                    default: return "invalid";
                }
                if (!validImportedValue(k, value)) return "invalid";
                staged.put(k, value);
            }
            SharedPreferences.Editor e = p.edit();
            for (Map.Entry<String, Object> entry : staged.entrySet()) {
                Object v = entry.getValue(); String k = entry.getKey();
                if (v instanceof Integer) {
                    int n = (Integer) v;
                    if (k.equals("limit") || k.equals("firstLimit") || k.startsWith("appLimit."))
                        n = Rules.clampDailyLimit(n);
                    else if (k.equals("firstCap"))
                        n = Math.min(n, Rules.maxFirstCapMinutes(Rules.MAX_DAILY_LIMIT_MINUTES));
                    e.putInt(k, n);
                }
                else if (v instanceof Long) e.putLong(k, (Long) v);
                else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                else if (v instanceof String) e.putString(k, (String) v);
            }
            e.apply();
            return "ok";
        } catch (Exception e) { return "invalid"; }
    }

    static boolean validImportedValue(String key, Object value) {
        if (key == null || key.isEmpty() || key.length() > 300 || value == null) return false;

        if (key.equals("limit") || key.equals("firstLimit") || key.startsWith("appLimit.")) {
            if (!(value instanceof Integer)) return false;
            int n = (Integer) value;
            return n >= 0 && n <= 1440; // legacy backups are clamped to 3 hours when applied
        }
        if (key.equals("sets")) return value instanceof Integer && (Integer) value >= 1 && (Integer) value <= 12;
        if (key.equals("firstCap")) return value instanceof Integer && (Integer) value >= 0 && (Integer) value <= 216;
        if (key.equals("best")) return value instanceof Integer && (Integer) value >= 0 && (Integer) value <= 400;
        if (key.startsWith("unlocked.")) return value instanceof Integer && (Integer) value >= 1 && (Integer) value <= 12;
        if (key.startsWith("qd.") || key.startsWith("why.") || key.startsWith("msg.")
                || key.startsWith("extra.") || key.startsWith("bonus."))
            return value instanceof Integer && (Integer) value >= 0 && (Integer) value <= 100_000;

        if (key.startsWith("t.") || key.startsWith("h.") || key.startsWith("first.") || key.startsWith("cap."))
            return value instanceof Long && (Long) value >= 0;
        if (key.startsWith("asked.") || key.startsWith("firstDone.") || key.startsWith("notified."))
            return value instanceof Boolean;

        if (value instanceof String) {
            String v = (String) value;
            if (key.equals("lang")) return "en".equals(v) || "ar".equals(v);
            if (key.equals("bedStart") || key.equals("bedEnd")) return Rules.parseHm(v) >= 0;
            if (key.equals("note")) return v.length() <= 140;
            if (key.startsWith("label.")) return v.length() <= 200;
            if (key.equals("firstDay")) return v.matches("\\d{4}-\\d{2}-\\d{2}");
            if (key.equals("locked")) return validLockedBackup(v);
            if (key.equals("changes") || key.equals("events")) return validObjectArray(v, 2_000);
            if (key.equals("quests")) return validQuestArray(v);
        }
        if (key.equals("bedOn") || key.equals("askWhy") || key.equals("tutorialSeen")) return value instanceof Boolean;
        return false;
    }

    private static boolean validObjectArray(String json, int maxItems) {
        try {
            JSONArray array = new JSONArray(json);
            if (array.length() > maxItems) return false;
            for (int i = 0; i < array.length(); i++)
                if (!(array.get(i) instanceof JSONObject)) return false;
            return true;
        } catch (JSONException e) {
            return false;
        }
    }

    private static boolean validLockedBackup(String json) {
        try {
            JSONArray array = new JSONArray(json);
            if (array.length() > 200) return false;
            for (int i = 0; i < array.length(); i++) {
                Object value = array.get(i);
                if (!(value instanceof String)) return false;
                String pkg = (String) value;
                if (pkg.length() > 255 || !pkg.matches("[A-Za-z0-9_.]+")) return false;
            }
            return true;
        } catch (JSONException e) {
            return false;
        }
    }

    private static boolean validQuestArray(String json) {
        try {
            JSONArray array = new JSONArray(json);
            if (array.length() > 1_000) return false;
            for (int i = 0; i < array.length(); i++) {
                JSONObject quest = array.getJSONObject(i);
                String text = quest.optString("text", "");
                String day = quest.optString("day", "");
                String time = quest.optString("time", "");
                if (!(quest.opt("id") instanceof Number) || quest.optLong("id", 0) <= 0
                        || !(quest.opt("text") instanceof String) || text.isEmpty() || text.length() > 120
                        || !(quest.opt("day") instanceof String) || !day.matches("\\d{4}-\\d{2}-\\d{2}")
                        || !(quest.opt("time") instanceof String) || (!time.isEmpty() && Rules.parseHm(time) < 0)
                        || !(quest.opt("done") instanceof Boolean)
                        || !(quest.opt("doneAt") instanceof Number) || quest.optLong("doneAt", -1) < 0) return false;
            }
            return true;
        } catch (JSONException e) {
            return false;
        }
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
            for (String pkg : locked()) {
                String id = Rules.idFor(pkg);
                lockedList.put(new JSONObject().put("pkg", pkg).put("id", id).put("label", label(id))
                        .put("appLimit", appLimit(id)).put("used", used(today(), id)));
            }

            JSONObject first = new JSONObject();
            for (String id : new String[]{"TIKTOK", "INSTAGRAM", "YOUTUBE"})
                first.put(id, new JSONObject().put("used", firstUsed(id)).put("done", firstDone(id)));
            JSONObject out = new JSONObject().put("limit", limit()).put("firstCap", firstCap())
                    .put("quests", purge()).put("questsDone", questsDoneSince(13)).put("today", today()).put("tomorrow", dayOffset(1))
                    .put("firstMax", Rules.maxFirstCapMinutes(limit())).put("first", first)
                    .put("langChosen", langChosen()).put("tutorialSeen", tutorialSeen()).put("firstLimit", p.getInt("firstLimit", 0))
                    .put("bonus", bonus()).put("extras", extras())
                    .put("sets", sets()).put("minSets", Rules.minSetsToday(usedToday(), sets())).put("unlocked", unlocked()).put("cap", capped() ? cap() : 0).put("spent", totalSpent()).put("lang", lang()).put("englishFont", englishFont())
                    .put("usage", usage).put("overlay", overlay)
                    .put("apps", apps).put("locked", lockedList)
                    .put("days", days).put("changes", changes()).put("events", events());
            JSONObject more = moreState();
            for (Iterator<String> it = more.keys(); it.hasNext(); ) { String k = it.next(); out.put(k, more.get(k)); }
            return out.toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
}
