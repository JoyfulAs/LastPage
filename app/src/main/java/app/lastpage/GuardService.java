package app.lastpage;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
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

/**
 * Asks Android which app is in front (Usage access) and covers TikTok, Instagram and YouTube
 * once the daily limit is used up (Display over other apps). It never sees what is on screen.
 */
public class GuardService extends Service {
    private static final long TICK = 500;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Store store;
    private String front;
    private long queriedUntil, lastTick;
    private Rules.App countingApp;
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
                .setContentTitle("Last Page is counting")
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
                && !getSystemService(android.app.KeyguardManager.class).isKeyguardLocked();
        Rules.App app = screenOn ? Rules.appFor(frontPackage()) : null;
        if (app == null) { countingApp = null; uncover(); return; }

        if (Rules.limitReached(store.usedToday(), store.limit())) {
            countingApp = null;
            cover();
            return;
        }
        uncover();
        if (countingApp == app) store.add(app, elapsed);
        countingApp = app;
    }

    private void cover() {
        if (cover != null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.BLACK);
        int pad = (int) (28 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        box.addView(text("That is your last page.", 28, Color.WHITE));
        box.addView(text("Your scrolling time is used up. It resets at midnight.", 16, 0xFFA9A9AD));

        Button close = new Button(this);
        close.setText("Close");
        close.setTextColor(Color.WHITE);
        close.setBackgroundColor(0xFFFE2C55);
        close.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        box.addView(close, new LinearLayout.LayoutParams(-1, -2));

        Button open = new Button(this);
        open.setText("Open Last Page");
        open.setTextColor(0xFF25F4EE);
        open.setBackgroundColor(Color.BLACK);
        open.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        box.addView(open, new LinearLayout.LayoutParams(-1, -2));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE);
        getSystemService(WindowManager.class).addView(box, params);
        cover = box;

        // Taking audio focus makes the video underneath pause.
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setOnAudioFocusChangeListener(change -> { })
                .build();
        getSystemService(AudioManager.class).requestAudioFocus(focus);
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, 40);
        return t;
    }

    private void uncover() {
        if (cover == null) return;
        getSystemService(WindowManager.class).removeView(cover);
        cover = null;
        if (focus != null) getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        focus = null;
    }
}
