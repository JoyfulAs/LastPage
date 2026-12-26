package app.lastpage;

import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.app.usage.UsageStats;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/**
 * Uses UsageEvents and visible-app UsageStats to identify the open app, then covers locked apps after
 * the user's limit.
 */
public class GuardService extends Service {
    private static final String ACTION_MAIN_ACTIVITY_VISIBILITY = "app.lastpage.MAIN_ACTIVITY_VISIBILITY";
    private static final String EXTRA_MAIN_ACTIVITY_VISIBLE = "main_activity_visible";
    private static final long TICK = 500, USAGE_EVENT_OVERLAP = 60_000L;
    private static final long FRONT_EVENT_STALE_MS = 1_000L, FRONT_STATS_CHECK_INTERVAL = 1_000L;
    private static final long EXIT_CONFIRM_MS = 350L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Store store;
    private String front;
    private long queriedUntil, frontEventTime, lastTick, lastUsageStatsCheck, pendingExitSince;
    private String pendingExitPackage;
    private String countingApp, coverKey, reasonPromptApp, firstCapApp;
    private boolean mainActivityVisible;
    private View cover;
    private android.os.CountDownTimer waitTimer;
    private long lastReminderCheck, lastWidget;
    private AudioFocusRequest focus;
    private boolean mutedByUs;

    static boolean hasUsageAccess(Context c) {
        AppOpsManager ops = (AppOpsManager) c.getSystemService(APP_OPS_SERVICE);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                == AppOpsManager.MODE_ALLOWED;
    }

    static long heartbeatAgeMs(Context c) {
        long last = c.getSharedPreferences("guard_health", MODE_PRIVATE).getLong("heartbeat", 0);
        return last == 0 ? Long.MAX_VALUE : Math.max(0, System.currentTimeMillis() - last);
    }

    static void startIfAllowed(Context c) {
        if (hasUsageAccess(c) && Settings.canDrawOverlays(c))
            c.startForegroundService(new Intent(c, GuardService.class));
    }

    /** Lets the guard dismiss its own overlay while Last Page is visibly open. */
    static void setMainActivityVisible(Context c, boolean visible) {
        if (!hasUsageAccess(c) || !Settings.canDrawOverlays(c)) return;
        Intent intent = new Intent(c, GuardService.class)
                .setAction(ACTION_MAIN_ACTIVITY_VISIBILITY)
                .putExtra(EXTRA_MAIN_ACTIVITY_VISIBLE, visible);
        try { c.startService(intent); }
        catch (IllegalStateException ignored) { /* The foreground service will report its next state. */ }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try { check(); } finally { handler.postDelayed(this, TICK); }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        store = new Store(this);
        if (store.mutedByUs()) { mutedByUs = true; unmuteMedia(); } // the service was killed while it had the sound off
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("guard", "Counting", NotificationManager.IMPORTANCE_MIN));
        nm.createNotificationChannel(new NotificationChannel("quests", "Quest reminders", NotificationManager.IMPORTANCE_HIGH));
        Notification n = new Notification.Builder(this, "guard")
                .setSmallIcon(R.drawable.icon)
                .setContentTitle(Texts.get(store, "notif.title"))
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);
        handler.post(tick);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_MAIN_ACTIVITY_VISIBILITY.equals(intent.getAction())) {
            mainActivityVisible = intent.getBooleanExtra(EXTRA_MAIN_ACTIVITY_VISIBLE, false);
            if (mainActivityVisible) {
                finishActiveFirstSession();
                skipPendingReasonPrompt();
                pendingExitPackage = null;
                pendingExitSince = 0;
                uncover();
            }
        }
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        uncover();
        super.onDestroy();
    }

    /**
     * The package of the most recently resumed screen. UsageEvents is the primary signal.
     * Some OEM builds delay or omit a resume event when returning to an already-open task,
     * so recent visible-app UsageStats provide a second signal when the event stream goes stale.
     */
    private String frontPackage() {
        long now = System.currentTimeMillis();
        long from = queriedUntil == 0 ? now - 6 * 60 * 60 * 1000L : now - USAGE_EVENT_OVERLAP;
        UsageEvents events = getSystemService(UsageStatsManager.class).queryEvents(from, now);
        UsageEvents.Event e = new UsageEvents.Event();
        long newestTime = frontEventTime;
        String newestPackage = front;

        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e);
            int type = e.getEventType();
            boolean resumed = type == UsageEvents.Event.MOVE_TO_FOREGROUND;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && type == UsageEvents.Event.ACTIVITY_RESUMED) resumed = true;
            if (resumed && e.getPackageName() != null && e.getTimeStamp() >= newestTime) {
                newestTime = e.getTimeStamp();
                newestPackage = e.getPackageName();
            }
        }

        if (newestPackage != null && newestTime >= frontEventTime) {
            front = newestPackage;
            frontEventTime = newestTime;
        }
        queriedUntil = now;

        long elapsedNow = SystemClock.elapsedRealtime();
        if ((frontEventTime == 0 || now - frontEventTime > FRONT_EVENT_STALE_MS)
                && elapsedNow - lastUsageStatsCheck >= FRONT_STATS_CHECK_INTERVAL) {
            lastUsageStatsCheck = elapsedNow;
            refreshFrontFromUsageStats(now);
        }
        return front;
    }

    /** Fallback for OEMs that do not promptly deliver ACTIVITY_RESUMED on task re-entry. */
    private void refreshFrontFromUsageStats(long now) {
        try {
            UsageStatsManager manager = getSystemService(UsageStatsManager.class);
            List<UsageStats> stats = manager.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY, now - 6 * 60 * 60 * 1000L, now);
            if (stats == null) return;

            long newestTime = frontEventTime;
            String newestPackage = front;
            for (UsageStats stat : stats) {
                long visibleAt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ? stat.getLastTimeVisible() : stat.getLastTimeUsed();
                if (visibleAt > newestTime && visibleAt <= now + 2_000L) {
                    newestTime = visibleAt;
                    newestPackage = stat.getPackageName();
                }
            }
            if (newestPackage != null && newestTime > frontEventTime) {
                front = newestPackage;
                frontEventTime = newestTime;
            }
        } catch (RuntimeException ignored) {
            // UsageEvents remains the primary source; a missing fallback must not stop the guard.
        }
    }

    private void check() {
        getSharedPreferences("guard_health", MODE_PRIVATE).edit().putLong("heartbeat", System.currentTimeMillis()).apply();
        long now = SystemClock.elapsedRealtime();
        long elapsed = Math.min(now - lastTick, 2 * TICK);
        lastTick = now;

        if (!hasUsageAccess(this) || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        if (now - lastReminderCheck > 10_000) { lastReminderCheck = now; remind(); }
        if (now - lastWidget > 30_000) { lastWidget = now; LastPageWidget.refresh(this); }
        if (mainActivityVisible) {
            finishActiveFirstSession();
            skipPendingReasonPrompt();
            pendingExitPackage = null;
            pendingExitSince = 0;
            uncover();
            return;
        }
        boolean screenOn = getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
        String pkg = screenOn ? frontPackage() : null;
        String app = pkg != null && store.locked().contains(pkg) ? Rules.idFor(pkg) : null;
        if (reasonPromptApp != null && !reasonPromptApp.equals(app)) {
            skipPendingReasonPrompt();
            uncover();
        }
        if (app == null) {
            // Do not drop an active cover on a single stale/transition foreground sample.
            if (screenOn && cover != null && holdCoverForExit(pkg, now)) return;
            pendingExitPackage = null;
            pendingExitSince = 0;
            endSession();
            uncover();
            return;
        }
        pendingExitPackage = null;
        pendingExitSince = 0;
        if ((countingApp != null && !app.equals(countingApp)) || (firstCapApp != null && !app.equals(firstCapApp))) endSession();

        // A break or the bedtime lock beats everything, including "See messages".
        if (store.breakNow()) { endSession(); cover(app, false, "break"); return; }
        if (store.bedtimeNow()) { endSession(); cover(app, false, "bed"); return; }

        if (store.appLimitReached(app)) { endSession(); cover(app, false, "appLimit"); return; }
        if (store.limitReached()) {
            endSession();
            cover(app, false, null);
            return;
        }
        if (store.firstCapReached(app)) { firstCapApp = app; cover(app, true, null); return; }
        if (!store.reasonAsked(app)) { countingApp = null; coverReason(app); return; }
        uncover();
        if (app.equals(countingApp)) store.add(app, elapsed);
        countingApp = app;
    }

    /**
     * A non-locked foreground app must remain the reported app briefly before the cover is removed.
     * This absorbs one-off launcher/system-window samples while switching back to a locked app.
     */
    private boolean holdCoverForExit(String pkg, long now) {
        String candidate = pkg == null ? "" : pkg;
        if (!candidate.equals(pendingExitPackage)) {
            pendingExitPackage = candidate;
            pendingExitSince = now;
            return true;
        }
        return now - pendingExitSince < EXIT_CONFIRM_MS;
    }

    /** A notification at the time chosen for each of today's unfinished quests. Needs the notification permission. */
    private void remind() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        for (org.json.JSONObject q : store.dueReminders()) {
            long id = q.optLong("id");
            if (!nm.areNotificationsEnabled()) continue;
            try {
                nm.notify((int) (id % 100000) + 100, new Notification.Builder(this, "quests")
                    .setSmallIcon(R.drawable.icon)
                    .setContentTitle(Texts.get(store, "notif.quest"))
                    .setContentText(q.optString("text"))
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(this, 1,
                            new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                    .build());
                store.markReminded(id);
            } catch (SecurityException ignored) {
                // Keep the reminder pending; it can be retried if notification access returns.
            }
        }
    }

    /** A small question on the first opening of each app each day. Answers are only counted. */
    private void coverReason(String app) {
        reasonPromptApp = app;
        String key = "reason|" + app + "|" + store.lang();
        if (cover != null && key.equals(coverKey)) return;
        uncover();
        boolean ar = "ar".equals(store.lang());
        int muted = 0xFFA9A9AD, blue = 0xFF25F4EE, surface = 0xFF161616, line = 0xFF2F2F33;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(24), dp(40), dp(24), dp(32));
        box.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        TextView brand = label("LAST PAGE", 12, blue, true, 14);
        brand.setLetterSpacing(0.25f);
        box.addView(brand);
        box.addView(label(Texts.get(store, "why.title", store.label(app)), 28, Color.WHITE, true, 22));
        for (String r : new String[]{"bored", "stressed", "notification", "habit"})
            box.addView(button(Texts.get(store, "why." + r), surface, Color.WHITE, line, v -> { store.answerReason(app, r); reasonPromptApp = null; uncover(); }));
        box.addView(button(Texts.get(store, "why.skip"), Color.TRANSPARENT, muted, 0, v -> { store.answerReason(app, "skip"); reasonPromptApp = null; uncover(); }));
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.BLACK);
        scroll.addView(box, new android.widget.FrameLayout.LayoutParams(-1, -1));
        getSystemService(WindowManager.class).addView(scroll, new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE));
        cover = scroll;
        coverKey = key;
        muteMedia();
    }

    private void finishFirstSession(String app) {
        if (app != null) store.endSession(app);
        if (app != null && app.equals(countingApp)) countingApp = null;
        if (app != null && app.equals(firstCapApp)) firstCapApp = null;
    }

    private void finishActiveFirstSession() {
        if (firstCapApp != null) store.endSession(firstCapApp);
        if (countingApp != null && !countingApp.equals(firstCapApp)) store.endSession(countingApp);
        countingApp = null;
        firstCapApp = null;
    }

    private void skipPendingReasonPrompt() {
        if (reasonPromptApp == null) return;
        store.answerReason(reasonPromptApp, "skip");
        reasonPromptApp = null;
    }

    private void endSession() {
        if (firstCapApp != null) store.endSession(firstCapApp);
        if (countingApp != null && !countingApp.equals(firstCapApp)) store.endSession(countingApp);
        countingApp = null;
        firstCapApp = null;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private android.graphics.drawable.GradientDrawable shape(int fill, int radiusDp, int strokeColor) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private android.graphics.Typeface englishTypeface(boolean bold) {
        if (!"en".equals(store.lang()))
            return android.graphics.Typeface.create(bold ? "sans-serif-medium" : "sans-serif", android.graphics.Typeface.NORMAL);
        switch (store.englishFont()) {
            case "holmes":
                return android.graphics.Typeface.create("serif", bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            case "stephanie":
                return android.graphics.Typeface.create("cursive", bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            default:
                return android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD);
        }
    }

    private Button button(String label, int bg, int fg, int stroke, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(englishTypeface(true));
        b.setTextColor(fg);
        b.setBackground(shape(bg, 14, stroke));
        b.setStateListAnimator(null);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(54));
        lp.bottomMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView label(String s, float size, int color, boolean bold, int bottomDp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.START);
        t.setTypeface(englishTypeface(bold));
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, 0, 0, dp(bottomDp));
        return t;
    }

    private void cover(String app, boolean first, String special) {
        int sets = store.sets(), unlocked = store.unlocked();
        boolean moreSets = special == null && !first && !store.totalSpent() && (unlocked < sets || store.capped());
        java.util.List<org.json.JSONObject> quests = store.openToday();
        StringBuilder qkey = new StringBuilder();
        for (org.json.JSONObject q : quests) qkey.append(q.optLong("id")).append(',');
        boolean capped = special == null && !first && store.capped();
        String key = app + "|" + capped + "|" + unlocked + "/" + sets + "|" + store.lang() + "|" + first + "|" + special + "|" + store.note() + "|" + qkey;
        // Android can detach an application-overlay window during task transitions.
        // Never trust a stale View reference as proof that the lock screen is still visible.
        if (cover != null && (!cover.isAttachedToWindow() || !cover.isShown())) {
            if (waitTimer != null) { waitTimer.cancel(); waitTimer = null; }
            View staleCover = cover;
            cover = null;
            coverKey = null;
            if (staleCover.isAttachedToWindow()) {
                try {
                    getSystemService(WindowManager.class).removeView(staleCover);
                } catch (IllegalArgumentException ignored) {
                    // The system may have detached it between the visibility check and removal.
                }
            }
        }
        if (cover != null && key.equals(coverKey)) {
            muteMedia();
            return;
        }
        uncover();

        boolean ar = "ar".equals(store.lang());
        int muted = 0xFFA9A9AD, blue = 0xFF25F4EE, surface = 0xFF161616, line = 0xFF2F2F33;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(24), dp(40), dp(24), dp(32));
        box.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        TextView brand = label("LAST PAGE", 12, blue, true, 14);
        brand.setLetterSpacing(0.25f);
        box.addView(brand);

        String title = "appLimit".equals(special) ? Texts.get(store, "cover.app.title", store.label(app))
                : "bed".equals(special) ? Texts.get(store, "cover.bed.title")
                : "break".equals(special) ? Texts.get(store, "cover.break.title")
                : first ? Texts.get(store, "cover.first.title", store.label(app))
                : capped ? Texts.get(store, "cover.cap.title")
                : moreSets ? Texts.get(store, "cover.set.title", unlocked, sets) : Texts.get(store, "cover.done.title");
        String body = "appLimit".equals(special) ? Texts.get(store, "cover.app.body")
                : "bed".equals(special) ? Texts.get(store, "cover.bed.body", store.bedEnd())
                : "break".equals(special) ? Texts.get(store, "cover.break.body", Store.hm(store.breakUntil()))
                : first ? Texts.get(store, "cover.first.body")
                : capped ? Texts.get(store, "cover.cap.body", unlocked)
                : moreSets ? Texts.get(store, "cover.set.body", unlocked + 1) : Texts.get(store, "cover.done.body");
        box.addView(label(title, 30, Color.WHITE, true, 10));
        box.addView(label(body, 16, muted, false, 18));

        // One calm line of numbers.
        String stat = first ? Texts.get(store, "cover.first.stat", Texts.dur(store, store.firstCap() * 60_000L))
                : Texts.get(store, "cover.stat", Texts.dur(store, store.usedToday()),
                        Texts.dur(store, Rules.budgetMillis(store.limit(), sets, unlocked, store.bonus())));
        if (special == null) {
            TextView pill = label(stat, 14, Color.WHITE, true, 0);
            pill.setPadding(dp(14), dp(8), dp(14), dp(8));
            pill.setBackground(shape(surface, 20, line));
            LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(-2, -2);
            pillLp.bottomMargin = dp(20);
            pill.setLayoutParams(pillLp);
            box.addView(pill);
        }

        // The note you wrote to yourself.
        if (!store.note().isEmpty()) {
            LinearLayout nc = new LinearLayout(this);
            nc.setOrientation(LinearLayout.VERTICAL);
            nc.setPadding(dp(18), dp(14), dp(18), dp(6));
            nc.setBackground(shape(surface, 16, line));
            LinearLayout.LayoutParams ncLp = new LinearLayout.LayoutParams(-1, -2);
            ncLp.bottomMargin = dp(14);
            nc.setLayoutParams(ncLp);
            TextView nh = label(Texts.get(store, "cover.note.h"), 11, blue, true, 8);
            nh.setLetterSpacing(ar ? 0f : 0.18f);
            nc.addView(nh);
            TextView nt = label("\u201C" + store.note() + "\u201D", 17, Color.WHITE, false, 8);
            nt.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.ITALIC));
            nc.addView(nt);
            box.addView(nc);
        }

        // Current quest: the unfinished quests for today.
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(8));
        card.setBackground(shape(surface, 16, line));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.bottomMargin = dp(24);
        card.setLayoutParams(cardLp);
        TextView qh = label(Texts.get(store, "cover.quest.h"), 11, blue, true, 8);
        qh.setLetterSpacing(ar ? 0f : 0.18f);
        card.addView(qh);
        if (quests.isEmpty()) {
            card.addView(label(Texts.get(store, "cover.quest.none"), 15, muted, false, 8));
        } else {
            org.json.JSONObject cur = quests.get(0);
            String time = cur.optString("time");
            card.addView(label(cur.optString("text"), 20, Color.WHITE, true, time.isEmpty() ? 12 : 2));
            if (!time.isEmpty()) card.addView(label(time, 14, blue, false, 8));
            final boolean[] questConfirming = {false};
            Button done = button(Texts.get(store, "btn.quest.done"), surface, Color.WHITE, line, v -> {
                if (!questConfirming[0]) {
                    questConfirming[0] = true;
                    Button confirm = (Button) v;
                    confirm.setText(Texts.get(store, "btn.quest.confirm"));
                    confirm.setTextColor(blue);
                    confirm.setBackground(shape(0xFF273544, 14, blue));
                    return;
                }
                store.setQuestDone(cur.optLong("id"), true);
                LastPageWidget.refresh(this);
                uncover();
            });
            card.addView(done);
            if (quests.size() > 1) {
                card.addView(label(Texts.get(store, "cover.quest.also"), 12, muted, true, 4));
                for (int i = 1; i < Math.min(4, quests.size()); i++) {
                    String t = quests.get(i).optString("time");
                    card.addView(label((t.isEmpty() ? "" : t + "  ") + quests.get(i).optString("text"), 15, Color.WHITE, false, 4));
                }
                if (quests.size() > 4) card.addView(label(Texts.get(store, "cover.quest.more", quests.size() - 4), 13, muted, false, 4));
            }
        }
        box.addView(card);

        final boolean[] leaving = {false};
        box.addView(button(Texts.get(store, "btn.close"), 0xFF3978F6, Color.WHITE, 0, v -> {
            if (leaving[0]) return;
            leaving[0] = true;
            if (first) finishFirstSession(app);
            dismissCoverThen(() -> startActivity(new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        }));
        if (special == null && !app.equals("YOUTUBE"))
            box.addView(label(Texts.get(store, "msg.locked"), 14, muted, false, 12));
        if (!first && special == null) {
            TextView breath = label(Texts.get(store, "breath.in"), 15, blue, false, 6);
            breath.setGravity(Gravity.CENTER);
            box.addView(breath);
            final int wait = Rules.plusWaitSeconds(store.extras());
            Button plus = button(Texts.get(store, "btn.plus.wait", wait), surface, muted, line, v -> { store.extend(app); uncover(); });
            plus.setEnabled(false);
            waitTimer = new android.os.CountDownTimer(wait * 1000L, 1000) {
                @Override public void onTick(long left) {
                    int s = (int) Math.ceil(left / 1000.0);
                    plus.setText(Texts.get(store, "btn.plus.wait", s));
                    breath.setText(Texts.get(store, ((wait - s) / 4) % 2 == 0 ? "breath.in" : "breath.out"));
                }
                @Override public void onFinish() {
                    plus.setText(Texts.get(store, "btn.plus")); plus.setTextColor(Color.WHITE); plus.setEnabled(true);
                    breath.setVisibility(View.GONE);
                }
            }.start();
            box.addView(plus);
        }
        box.addView(button(Texts.get(store, "btn.open"), Color.TRANSPARENT, moreSets ? blue : muted, 0, v -> {
            if (leaving[0]) return;
            leaving[0] = true;
            if (first) finishActiveFirstSession();
            dismissCoverThen(() -> startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        }));

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.BLACK);
        scroll.addView(box, new android.widget.FrameLayout.LayoutParams(-1, -1));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE);
        getSystemService(WindowManager.class).addView(scroll, params);
        cover = scroll;
        coverKey = key;

        // Taking audio focus makes the video underneath pause.
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setOnAudioFocusChangeListener(change -> { })
                .build();
        getSystemService(AudioManager.class).requestAudioFocus(focus);
        muteMedia();
    }

    /**
     * Turns the music stream down while a block screen is up. TikTok ignores audio focus and keeps playing,
     * so this is what actually silences it. It needs no permission, and is only undone if this app did it.
     */
    private void muteMedia() {
        try {
            AudioManager am = getSystemService(AudioManager.class);
            boolean alreadyMuted = am.isStreamMute(AudioManager.STREAM_MUSIC);
            if (!mutedByUs && alreadyMuted) return; // Do not claim a mute set by the user.
            if (!alreadyMuted) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
            mutedByUs = true;
            store.setMutedByUs(true);
        } catch (RuntimeException e) { /* the block screen still covers the video */ }
    }

    private void unmuteMedia() {
        if (!mutedByUs) return;
        try { getSystemService(AudioManager.class).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0); }
        catch (RuntimeException e) { /* nothing more to do */ }
        mutedByUs = false;
        store.setMutedByUs(false);
    }

    private void dismissCoverThen(Runnable after) {
        View current = cover;
        if (current == null) {
            uncover();
            after.run();
            return;
        }
        current.animate().cancel();
        current.animate()
                .alpha(0f)
                .translationY(-dp(8))
                .setDuration(150L)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    uncover();
                    after.run();
                })
                .start();
    }

    private void uncover() {
        if (waitTimer != null) { waitTimer.cancel(); waitTimer = null; }
        View oldCover = cover;
        cover = null;
        coverKey = null;
        if (oldCover != null && oldCover.isAttachedToWindow()) {
            try {
                getSystemService(WindowManager.class).removeView(oldCover);
            } catch (IllegalArgumentException ignored) {
                // Android may already have detached the window during a task transition.
            }
        }
        unmuteMedia();
        if (focus != null) {
            try { getSystemService(AudioManager.class).abandonAudioFocusRequest(focus); }
            catch (RuntimeException ignored) { }
        }
        focus = null;
    }
}
