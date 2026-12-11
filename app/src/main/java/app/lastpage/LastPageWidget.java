package app.lastpage;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import java.util.List;
import org.json.JSONObject;

/** Home screen widget: time left until the next block, and the current quest. */
public class LastPageWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) m.updateAppWidget(id, views(c));
    }

    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, LastPageWidget.class));
        if (ids.length == 0) return;
        RemoteViews v = views(c);
        for (int id : ids) m.updateAppWidget(id, v);
    }

    private static RemoteViews views(Context c) {
        Store s = new Store(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        String left;
        if (s.limit() <= 0) left = Texts.get(s, "widget.setup");
        else if (s.breakNow() || s.bedtimeNow()) left = Texts.get(s, "widget.lock");
        else left = Texts.get(s, "widget.left", Texts.dur(s, Math.max(0, s.baseMillis() + s.bonus() * 60_000L - s.usedToday())));
        List<JSONObject> quests = s.openToday();
        String quest = Texts.get(s, "widget.noquest");
        if (!quests.isEmpty()) {
            String time = quests.get(0).optString("time");
            quest = (time.isEmpty() ? "" : time + "  ") + quests.get(0).optString("text");
        }
        v.setTextViewText(R.id.w_left, left);
        v.setTextViewText(R.id.w_quest, quest);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 2, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        return v;
    }
}
