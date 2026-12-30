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
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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

/**
 * Uses UsageEvents and visible-app UsageStats to identify the open app, then covers locked apps after
 * the user's limit.
 */
public class GuardService extends Service {
    private static final String ACTION_MAIN_ACTIVITY_VISIBILITY = "app.lastpage.MAIN_ACTIVITY_VISIBILITY";
    private static final String EXTRA_MAIN_ACTIVITY_VISIBLE = "main_activity_visible";
    private static final long TICK = 1_000, SCREEN_OFF_TICK = 30_000L, USAGE_EVENT_OVERLAP = 60_000L;
    private static final long EXIT_CONFIRM_MS = 1_200L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Store store;
    private final ForegroundTracker foregroundTracker = new ForegroundTracker();
    private final OverlayHandoff overlayHandoff = new OverlayHandoff();
    private static final long OVERLAY_HANDOFF_GRACE_MS = 3_000L;
    private long queriedUntil, lastTick, pendingExitSince;
    private String pendingExitPackage;
    private String countingApp, coverKey, reasonPromptApp, firstCapApp;
    private boolean mainActivityVisible, screenActive, screenReceiverRegistered;
    private View cover;
    private android.os.CountDownTimer waitTimer;
    private long lastReminderCheck, lastWidget, lastHeartbeat;
    private AudioFocusRequest focus;
    private boolean mutedByUs;
    private android.graphics.Typeface kufiTypeface;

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
            try { check(); }
            finally { handler.postDelayed(this, screenActive ? TICK : SCREEN_OFF_TICK); }
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            // Re-evaluate immediately on screen transitions and after the user unlocks.
            handler.removeCallbacks(tick);
            handler.post(tick);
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

        IntentFilter screenFilter = new IntentFilter();
        screenFilter.addAction(Intent.ACTION_SCREEN_ON);
        screenFilter.addAction(Intent.ACTION_SCREEN_OFF);
        screenFilter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33)
            registerReceiver(screenReceiver, screenFilter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenReceiver, screenFilter);
        screenReceiverRegistered = true;
        handler.post(tick);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_MAIN_ACTIVITY_VISIBILITY.equals(intent.getAction())) {
            mainActivityVisible = intent.getBooleanExtra(EXTRA_MAIN_ACTIVITY_VISIBLE, false);
            if (mainActivityVisible) {
                // The activity can be visible beside a locked app in split-screen.
                // The regular guard tick decides whether it is safe to uncover.
                pendingExitPackage = null;
                pendingExitSince = 0;
            }
        }
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver); }
            catch (IllegalArgumentException ignored) { /* Already unregistered during shutdown. */ }
            screenReceiverRegistered = false;
        }
        uncover();
        super.onDestroy();
    }

    /**
     * Read activity visibility transitions. On Android 10+, PAUSED is not proof that
     * an activity is invisible (for example, it may remain visible in split-screen or PiP).
     * Keep it in the visible set until ACTIVITY_STOPPED confirms it is no longer visible.
     */
    private String frontPackage() {
        long now = System.currentTimeMillis();
        if (queriedUntil != 0 && now < queriedUntil) {
            // UsageEvents timestamps use wall time too; a clock rollback must not freeze tracking.
            foregroundTracker.resetEventTimestamp();
        }
        long from = queriedUntil == 0 ? now - 6 * 60 * 60 * 1000L : now - USAGE_EVENT_OVERLAP;
        UsageEvents events = getSystemService(UsageStatsManager.class).queryEvents(from, now);
        UsageEvents.Event e = new UsageEvents.Event();

        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e);
            int type = e.getEventType();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                boolean resumed = type == UsageEvents.Event.ACTIVITY_RESUMED;
                boolean paused = type == UsageEvents.Event.ACTIVITY_PAUSED;
                boolean stopped = type == UsageEvents.Event.ACTIVITY_STOPPED;
                if (resumed || paused || stopped) {
                    foregroundTracker.accept(e.getPackageName(), e.getClassName(),
                            e.getTimeStamp(), resumed, paused, stopped, false);
                }
            } else {
                boolean resumed = type == UsageEvents.Event.MOVE_TO_FOREGROUND;
                boolean background = type == UsageEvents.Event.MOVE_TO_BACKGROUND;
                if (resumed || background) {
                    foregroundTracker.accept(e.getPackageName(), e.getClassName(),
                            e.getTimeStamp(), resumed, false, false, background);
                }
            }
        }
        queriedUntil = now;
        return foregroundTracker.packageName();
    }

    private void check() {
        if (SystemClock.elapsedRealtime() - lastHeartbeat >= 30_000L) {
            lastHeartbeat = SystemClock.elapsedRealtime();
            getSharedPreferences("guard_health", MODE_PRIVATE).edit()
                    .putLong("heartbeat", System.currentTimeMillis()).apply();
        }
        long now = SystemClock.elapsedRealtime();
        long elapsed = Math.min(now - lastTick, 2 * TICK);
        lastTick = now;

        if (!hasUsageAccess(this) || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        if (now - lastReminderCheck > 30_000) { lastReminderCheck = now; remind(); }
        if (now - lastWidget > 60_000) { lastWidget = now; LastPageWidget.refresh(this); }
        boolean screenOn = getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
        if (!screenOn) {
            if (screenActive) {
                // Clear session and overlay once on the transition, not on every background tick.
                foregroundTracker.clear();
                endSession();
                pendingExitPackage = null;
                pendingExitSince = 0;
                uncover();
            }
            screenActive = false;
            return;
        }
        screenActive = true;
        String pkg = frontPackage();
        java.util.Set<String> lockedPackages = store.locked();
        String lockedPkg = screenOn ? foregroundTracker.lockedPackage(lockedPackages) : null;
        String app = lockedPkg == null ? null : Rules.idFor(lockedPkg);

        // An explicit Close/Open press removes the overlay immediately and gives Android
        // a short handoff window before the foreground usage event catches up.
        if (overlayHandoff.shouldSuppress(app, now)) {
            endSession();
            uncover();
            return;
        }

        // Last Page may be open in split-screen while a locked app remains visible.
        // Only suspend the guard when no locked package is visible anywhere on screen.
        if (mainActivityVisible && screenOn && app == null) {
            finishActiveFirstSession();
            pendingExitPackage = null;
            pendingExitSince = 0;
            uncover();
            return;
        }
        if (app == null) {
            // Keep an existing cover through transient launcher/system-window transitions.
            if (screenOn && cover != null && holdCoverForExit(pkg, now)) return;
            pendingExitPackage = null;
            pendingExitSince = 0;
            // Leaving the app is not an answer; keep the prompt pending.
            endSession();
            uncover();
            return;
        }
        if (reasonPromptApp != null && !reasonPromptApp.equals(app)) {
            uncover();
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

    /** Drop stale references when Android detaches an application-overlay window. */
    private void discardDetachedCover() {
        if (cover == null || (cover.isAttachedToWindow() && cover.isShown())) return;
        if (waitTimer != null) { waitTimer.cancel(); waitTimer = null; }
        View staleCover = cover;
        cover = null;
        coverKey = null;
        if (staleCover.isAttachedToWindow()) {
            try {
                getSystemService(WindowManager.class).removeView(staleCover);
            } catch (IllegalArgumentException ignored) {
                // The system may detach it between the visibility check and removal.
            }
        }
    }

    /** A small question on the first opening of each app each day. Answers are only counted. */
    private void coverReason(String app) {
        reasonPromptApp = app;
        String key = "reason|" + app + "|" + store.lang();
        discardDetachedCover();
        if (cover != null && key.equals(coverKey)) return;
        uncover();
        boolean ar = "ar".equals(store.lang());
        int muted = 0xFFA2A49E, blue = 0xFF9AAFC6, surface = 0xFF141719, line = 0xFF2B302E, canvas = 0xFF101214, choice = 0xFF17232E, confirm = 0xFF744149, confirmBorder = 0xFF8A535C;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.TOP | Gravity.START);
        box.setPadding(dp(22), dp(38), dp(22), dp(30));
        box.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        addAppHeader(box, 30);
        box.addView(label(Texts.get(store, "why.kicker"), 10, blue, true, 9));
        box.addView(label(Texts.get(store, "why.title", store.label(app)), 26, Color.WHITE, true, 21));
        addReasonGrid(box, app, choice, blue);
        box.addView(button(Texts.get(store, "why.skip"), Color.TRANSPARENT, muted, blue, v -> { store.answerReason(app, "skip"); reasonPromptApp = null; uncover(); }));
        android.widget.ScrollView scroll = popupScroll(box, canvas);
        getSystemService(WindowManager.class).addView(scroll, new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE));
        scroll.requestFocus();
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

    private void endSession() {
        if (firstCapApp != null) store.endSession(firstCapApp);
        if (countingApp != null && !countingApp.equals(firstCapApp)) store.endSession(countingApp);
        countingApp = null;
        firstCapApp = null;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private android.widget.ImageView appIcon(int bottomDp) {
        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageResource(R.drawable.icon);
        icon.setContentDescription("Last Page");
        icon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        lp.bottomMargin = dp(bottomDp);
        icon.setLayoutParams(lp);
        return icon;
    }

    private void addAppHeader(LinearLayout parent, int bottomDp) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutDirection(parent.getLayoutDirection());

        android.widget.ImageView icon = appIcon(0);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        iconLp.setMarginEnd(dp(11));
        header.addView(icon, iconLp);

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setLayoutDirection(parent.getLayoutDirection());
        copy.addView(label("LAST PAGE", 11, 0xFFA2A49E, true, 2));
        copy.addView(label(Texts.get(store, "cover.brand.sub"), 10, 0xFF9AAFC6, false, 0));
        header.addView(copy);

        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(-1, -2);
        headerLp.bottomMargin = dp(bottomDp);
        parent.addView(header, headerLp);
    }

    private android.widget.ScrollView popupScroll(LinearLayout content, int background) {
        android.widget.ScrollView scroll = new android.widget.ScrollView(this) {
            @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
                // Back must not silently dismiss the blocking surface.
                if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) return true;
                return super.dispatchKeyEvent(event);
            }
        };
        scroll.setFocusableInTouchMode(true);
        scroll.setDescendantFocusability(android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(background);

        android.widget.FrameLayout stage = new android.widget.FrameLayout(this);
        stage.setMinimumHeight(getResources().getDisplayMetrics().heightPixels);
        int available = getResources().getDisplayMetrics().widthPixels - dp(36);
        int width = Math.max(dp(280), Math.min(dp(460), available));
        android.widget.FrameLayout.LayoutParams contentLp =
                new android.widget.FrameLayout.LayoutParams(width, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        stage.addView(content, contentLp);
        scroll.addView(stage, new android.widget.FrameLayout.LayoutParams(-1, -2));
        return scroll;
    }

    private void addReasonGrid(LinearLayout parent, String app, int choice, int blue) {
        String[] reasons = {"bored", "stressed", "notification", "habit"};
        for (int i = 0; i < reasons.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setLayoutDirection(parent.getLayoutDirection());
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            rowLp.bottomMargin = dp(2);
            parent.addView(row, rowLp);

            for (int j = 0; j < 2; j++) {
                String reason = reasons[i + j];
                Button option = button(Texts.get(store, "why." + reason), choice, Color.WHITE, blue,
                        v -> { store.answerReason(app, reason); reasonPromptApp = null; uncover(); });
                option.setTextSize(13);
                LinearLayout.LayoutParams optionLp = new LinearLayout.LayoutParams(0, dp(50), 1f);
                optionLp.bottomMargin = dp(7);
                if (j == 0) optionLp.setMarginEnd(dp(7));
                option.setLayoutParams(optionLp);
                row.addView(option);
            }
        }
    }

    private void divider(LinearLayout parent, int topDp, int bottomDp, int color) {
        View rule = new View(this);
        rule.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        parent.addView(rule, lp);
    }

    private android.graphics.drawable.GradientDrawable shape(int fill, int radiusDp, int strokeColor) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private android.graphics.Typeface textTypeface(boolean bold, boolean italic) {
        int style = italic ? android.graphics.Typeface.ITALIC
                : bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL;
        if ("ar".equals(store.lang())) {
            try {
                if (kufiTypeface == null)
                    kufiTypeface = android.graphics.Typeface.createFromAsset(getAssets(), "fonts/NotoKufiArabic.ttf");
                return android.graphics.Typeface.create(kufiTypeface, style);
            } catch (RuntimeException ignored) {
                // Fall back to the platform Arabic font if the bundled asset cannot be loaded.
            }
        }
        // Michael is the only English style; preserve the requested text weight.
        return android.graphics.Typeface.create(android.graphics.Typeface.SERIF, style);
    }

    private Button button(String label, int bg, int fg, int stroke, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(textTypeface(true, false));
        b.setTextColor(fg);
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setBackground(shape(bg, 6, stroke));
        b.setStateListAnimator(null);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.bottomMargin = dp(7);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView label(String s, float size, int color, boolean bold, int bottomDp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.START);
        t.setTypeface(textTypeface(bold, false));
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
        discardDetachedCover();
        if (cover != null && key.equals(coverKey)) {
            muteMedia();
            return;
        }
        uncover();

        boolean ar = "ar".equals(store.lang());
        int muted = 0xFFA2A49E, blue = 0xFF9AAFC6, surface = 0xFF141719, line = 0xFF2B302E, canvas = 0xFF101214, choice = 0xFF17232E, confirm = 0xFF744149, confirmBorder = 0xFF8A535C;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.TOP | Gravity.START);
        box.setPadding(dp(22), dp(38), dp(22), dp(30));
        box.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        addAppHeader(box, 27);
        box.addView(label(Texts.get(store, "cover.kicker"), 10, blue, true, 9));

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
        box.addView(label(title, 27, Color.WHITE, true, 8));
        box.addView(label(body, 15, muted, false, 16));

        // One calm line of numbers.
        String stat = first ? Texts.get(store, "cover.first.stat", Texts.dur(store, store.firstCap() * 60_000L))
                : Texts.get(store, "cover.stat", Texts.dur(store, store.usedToday()),
                        Texts.dur(store, Rules.budgetMillis(store.limit(), sets, unlocked, store.bonus())));
        if (special == null) {
            divider(box, 2, 12, line);
            box.addView(label(stat, 13, muted, false, 8));
        }

        // A personal reminder, shown as text rather than a nested card.
        if (!store.note().isEmpty()) {
            divider(box, 6, 12, line);
            box.addView(label(Texts.get(store, "cover.note.h"), 11, blue, true, 5));
            LinearLayout noteOutput = new LinearLayout(this);
            noteOutput.setOrientation(LinearLayout.VERTICAL);
            noteOutput.setPadding(dp(12), dp(10), dp(12), dp(10));
            noteOutput.setBackground(shape(0xFF542E34, 8, 0xFF8A535C));
            TextView noteText = label("\u201C" + store.note() + "\u201D", 15, Color.WHITE, false, 0);
            noteText.setTypeface(textTypeface(false, false));
            noteOutput.addView(noteText);
            LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(-1, -2);
            noteLp.bottomMargin = dp(8);
            box.addView(noteOutput, noteLp);
        }

        // Current quest: plain text with one clear completion action.
        divider(box, 4, 12, line);
        box.addView(label(Texts.get(store, "cover.quest.h"), 11, blue, true, 7));
        if (quests.isEmpty()) {
            box.addView(label(Texts.get(store, "cover.quest.none"), 14, muted, false, 8));
        } else {
            org.json.JSONObject cur = quests.get(0);
            String time = cur.optString("time");
            box.addView(label(cur.optString("text"), 18, Color.WHITE, true, time.isEmpty() ? 10 : 2));
            if (!time.isEmpty()) box.addView(label(time, 13, blue, false, 8));
            final boolean[] questConfirming = {false};
            Button done = button(Texts.get(store, "btn.quest.done"), surface, Color.WHITE, line, v -> {
                if (!questConfirming[0]) {
                    questConfirming[0] = true;
                    Button confirmButton = (Button) v;
                    confirmButton.setText(Texts.get(store, "btn.quest.confirm"));
                    confirmButton.setTextColor(blue);
                    confirmButton.setBackground(shape(0xFF273544, 14, blue));
                    return;
                }
                store.setQuestDone(cur.optLong("id"), true);
                LastPageWidget.refresh(this);
                uncover();
            });
            done.setTextSize(13);
            box.addView(done);
            if (quests.size() > 1) {
                box.addView(label(Texts.get(store, "cover.quest.also"), 11, muted, true, 5));
                for (int i = 1; i < Math.min(4, quests.size()); i++) {
                    String t = quests.get(i).optString("time");
                    box.addView(label((t.isEmpty() ? "" : t + "  ") + quests.get(i).optString("text"),
                            13, Color.WHITE, false, 4));
                }
                if (quests.size() > 4) box.addView(label(
                        Texts.get(store, "cover.quest.more", quests.size() - 4), 12, muted, false, 4));
            }
        }

        final boolean[] leaving = {false};
        box.addView(button(Texts.get(store, "btn.close"), confirm, Color.WHITE, confirmBorder, v -> {
            if (leaving[0]) return;
            leaving[0] = true;
            if (first) finishFirstSession(app);
            overlayHandoff.begin(app, SystemClock.elapsedRealtime(), OVERLAY_HANDOFF_GRACE_MS);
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
                    plus.setText(Texts.get(store, "btn.plus")); plus.setTextColor(Color.WHITE); plus.setBackground(shape(confirm, 6, confirmBorder)); plus.setEnabled(true);
                    breath.setVisibility(View.GONE);
                }
            }.start();
            box.addView(plus);
        }
        box.addView(button(Texts.get(store, "btn.open"), Color.TRANSPARENT, moreSets ? blue : muted, blue, v -> {
            if (leaving[0]) return;
            leaving[0] = true;
            if (first) finishActiveFirstSession();
            overlayHandoff.begin(app, SystemClock.elapsedRealtime(), OVERLAY_HANDOFF_GRACE_MS);
            dismissCoverThen(() -> startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        }));

        android.widget.ScrollView scroll = popupScroll(box, canvas);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE);
        getSystemService(WindowManager.class).addView(scroll, params);
        scroll.requestFocus();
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
        if (current == null) { uncover(); after.run(); return; }
        current.animate().cancel();
        current.animate().alpha(0f).translationY(-dp(8)).setDuration(300L)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> { uncover(); after.run(); }).start();
    }

    private void uncover() {
        if (waitTimer != null) { waitTimer.cancel(); waitTimer = null; }
        View oldCover = cover;
        cover = null;
        coverKey = null;
        if (oldCover != null && oldCover.isAttachedToWindow()) {
            try {
                getSystemService(WindowManager.class).removeViewImmediate(oldCover);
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
