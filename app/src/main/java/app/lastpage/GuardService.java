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
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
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
import android.widget.Toast;

/**
 * Asks Android which app is in front (Usage access) and covers your locked apps once the limit is
 * used up (Display over other apps). It never sees what is on screen.
 */
public class GuardService extends Service {
    private static final long TICK = 500, MESSAGE_PASS = 3 * 60_000L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Store store;
    private String front;
    private long queriedUntil, lastTick, passUntil;
    private String countingApp, coverKey, passApp;
    private View cover;
    private AudioFocusRequest focus;

    static boolean hasUsageAccess(Context c) {
        AppOpsManager ops = (AppOpsManager) c.getSystemService(APP_OPS_SERVICE);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                == AppOpsManager.MODE_ALLOWED;
    }

    static void startIfAllowed(Context c) {
        if (hasUsageAccess(c) && Settings.canDrawOverlays(c)) c.startForegroundService(new Intent(c, GuardService.class));
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try { check(); } finally { handler.postDelayed(this, TICK); }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        store = new Store(this);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("guard", "Counting", NotificationManager.IMPORTANCE_MIN));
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

    @Override public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }
    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        uncover();
        super.onDestroy();
    }

    /** The package of the most recently resumed screen. */
    private String frontPackage() {
        long now = System.currentTimeMillis();
        long from = queriedUntil == 0 ? now - 6 * 60 * 60 * 1000L : queriedUntil - 3000;
        UsageEvents events = getSystemService(UsageStatsManager.class).queryEvents(from, now);
        UsageEvents.Event e = new UsageEvents.Event();
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) front = e.getPackageName();
        }
        queriedUntil = now;
        return front;
    }

    private void check() {
        long now = SystemClock.elapsedRealtime();
        long elapsed = Math.min(now - lastTick, 2 * TICK);
        lastTick = now;

        if (!hasUsageAccess(this) || !Settings.canDrawOverlays(this)) { stopSelf(); return; }
        boolean screenOn = getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
        String pkg = screenOn ? frontPackage() : null;
        String app = pkg != null && store.locked().contains(pkg) ? Rules.idFor(pkg) : null;
        if (app == null) { endSession(); uncover(); return; }
        if (countingApp != null && !app.equals(countingApp)) endSession();

        // "See messages" opens the app for a few minutes without counting.
        if (app.equals(passApp) && now < passUntil) { endSession(); uncover(); return; }

        if (store.limitReached()) {
            endSession();
            cover(app, false);
            return;
        }
        if (store.firstCapReached(app)) { cover(app, true); return; } // countingApp stays, so leaving ends the session
        uncover();
        if (app.equals(countingApp)) store.add(app, elapsed);
        countingApp = app;
    }

    private void endSession() {
        if (countingApp != null) store.endSession(countingApp);
        countingApp = null;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private Button button(String label, int bg, int fg, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(fg);
        b.setBackgroundColor(bg);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(16));
        return t;
    }

    private void cover(String app, boolean first) {
        int sets = store.sets(), unlocked = store.unlocked();
        boolean moreSets = !first && unlocked < sets;
        String key = app + "|" + unlocked + "/" + sets + "|" + store.lang() + "|" + first;
        if (cover != null && key.equals(coverKey)) return;
        uncover();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.BLACK);
        box.setPadding(dp(28), dp(28), dp(28), dp(28));
        String title = first ? Texts.get(store, "cover.first.title", store.label(app))
                : moreSets ? Texts.get(store, "cover.set.title", unlocked, sets) : Texts.get(store, "cover.done.title");
        String body = first ? Texts.get(store, "cover.first.body")
                : moreSets ? Texts.get(store, "cover.set.body", unlocked + 1) : Texts.get(store, "cover.done.body");
        box.addView(text(title, 28, Color.WHITE));
        box.addView(text(body, 16, 0xFFA9A9AD));

        box.addView(button(Texts.get(store, "btn.close"), 0xFFFE2C55, Color.WHITE, v -> startActivity(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))));
        if (!app.equals("YOUTUBE")) {
            box.addView(button(Texts.get(store, "btn.messages"), 0xFF1C1C1E, 0xFF25F4EE, v -> seeMessages(app)));
        }
        if (!first) box.addView(button(Texts.get(store, "btn.plus"), 0xFF1C1C1E, 0xFF25F4EE, v -> { store.extend(app); uncover(); }));
        box.addView(button(Texts.get(store, "btn.open"), Color.BLACK, moreSets ? 0xFF25F4EE : 0xFFA9A9AD, v -> startActivity(
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE);
        getSystemService(WindowManager.class).addView(box, params);
        cover = box;
        coverKey = key;

        // Taking audio focus makes the video underneath pause.
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setOnAudioFocusChangeListener(change -> { })
                .build();
        getSystemService(AudioManager.class).requestAudioFocus(focus);
    }

    /** Opens the app for 3 minutes. Instagram goes straight to the inbox, other apps open where you left them. */
    private void seeMessages(String app) {
        store.logMessages(app);
        passApp = app;
        passUntil = SystemClock.elapsedRealtime() + MESSAGE_PASS;
        uncover();
        Intent open = null;
        if (app.equals("INSTAGRAM")) {
            open = new Intent(Intent.ACTION_VIEW, Uri.parse("instagram://direct_inbox")).setPackage("com.instagram.android");
        } else if (front != null) {
            open = getPackageManager().getLaunchIntentForPackage(front);
        }
        try {
            if (open != null) startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            Intent launch = getPackageManager().getLaunchIntentForPackage("com.instagram.android");
            if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        if (app.equals("TIKTOK")) Toast.makeText(this, Texts.get(store, "toast.tiktok"), Toast.LENGTH_LONG).show();
    }

    private void uncover() {
        if (cover == null) return;
        getSystemService(WindowManager.class).removeView(cover);
        cover = null;
        coverKey = null;
        if (focus != null) getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        focus = null;
    }
}
