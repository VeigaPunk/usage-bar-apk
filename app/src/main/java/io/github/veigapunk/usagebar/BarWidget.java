package io.github.veigapunk.usagebar;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.RemoteViews;

import java.util.Date;
import java.util.List;

/**
 * One provider on the home screen: its name and hottest reading, a meter for
 * each limit and, when the widget is tall enough, which limit that is and
 * when it resets. Tapping the name opens the app; anywhere else shows the next provider.
 */
public final class BarWidget extends AppWidgetProvider {
    private static final String CYCLE = "io.github.veigapunk.usagebar.CYCLE";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (CYCLE.equals(intent.getAction())) {
            Store store = new Store(context);
            store.select(Merge.next(Sync.entries(store), shown(store)));
            updateAll(context);
            return;
        }
        super.onReceive(context, intent);
    }

    /** Until one is picked, the widget shows the first provider. */
    private static String shown(Store store) {
        List<Merge.Entry> all = Sync.entries(store);
        if (Merge.find(all, store.selected()) != null) return store.selected();
        return all.isEmpty() ? "" : all.get(0).id;
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) manager.updateAppWidget(id, views(context, manager.getAppWidgetOptions(id)));
        SyncJob.schedule(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        manager.updateAppWidget(id, views(context, options));
    }

    static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        for (int id : manager.getAppWidgetIds(new ComponentName(context, BarWidget.class))) {
            manager.updateAppWidget(id, views(context, manager.getAppWidgetOptions(id)));
        }
    }

    private static RemoteViews views(Context context, Bundle options) {
        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.bar_widget);
        PendingIntent open = PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Store store = new Store(context);
        Merge.Entry e = Merge.find(Sync.entries(store), shown(store));
        if (e == null) {
            v.setViewVisibility(R.id.empty, View.VISIBLE);
            v.setViewVisibility(R.id.top, View.GONE);
            v.setViewVisibility(R.id.meters, View.GONE);
            v.setViewVisibility(R.id.foot, View.GONE);
            v.setOnClickPendingIntent(android.R.id.background, open);
            return v;
        }
        Summary s = Summary.of(e.id, e.rec);
        long now = System.currentTimeMillis();
        boolean stale = e.stale(now);
        int wide = Math.max(110, Math.min(400, size(options, AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)));
        int tall = size(options, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 48);
        v.setViewVisibility(R.id.empty, View.GONE);
        v.setViewVisibility(R.id.top, View.VISIBLE);
        v.setTextViewText(R.id.logo, s.logo);
        v.setTextViewText(R.id.name, s.name);
        v.setTextViewText(R.id.figure, s.figure());
        v.setTextColor(R.id.figure, stale ? Ui.FAINT : s.top != null ? Ui.heat(s.level) : Ui.FG);
        v.setTextColor(R.id.name, stale ? Ui.MUTED : Ui.FG);
        v.setViewVisibility(R.id.meters, View.VISIBLE);
        v.setImageViewBitmap(R.id.meters, meters(context, s, wide - 32));
        v.setInt(R.id.meters, "setImageAlpha", stale ? 120 : 255);
        v.setContentDescription(R.id.meters, s.spoken + ". Tap for the next provider");
        // Clock times, not countdowns: the launcher may keep this picture for a while.
        java.text.DateFormat clock = DateFormat.getTimeFormat(context);
        v.setViewVisibility(R.id.foot, tall >= 72 ? View.VISIBLE : View.GONE);
        v.setTextViewText(R.id.caption, s.captionAt(clock, now));
        v.setTextViewText(R.id.time, e.at > 0 ? clock.format(new Date(e.at)) : "");
        PendingIntent cycle = PendingIntent.getBroadcast(context, 1, new Intent(context, BarWidget.class).setAction(CYCLE),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(android.R.id.background, cycle);
        v.setOnClickPendingIntent(R.id.top, open);
        return v;
    }

    private static int size(Bundle options, String key, int fallback) {
        int value = options == null ? 0 : options.getInt(key, 0);
        return value > 0 ? value : fallback;
    }

    /** The provider's limits side by side, up to four, sharing the widget's width. */
    private static Bitmap meters(Context context, Summary s, int wideDp) {
        float d = context.getResources().getDisplayMetrics().density;
        int w = Math.round(wideDp * d), h = Math.round(12 * d);
        Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        Paint paint = new Paint();
        Double[] levels = s.levels(4);
        float gap = 8 * d, each = (w - gap * (levels.length - 1)) / levels.length;
        for (int i = 0; i < levels.length; i++) Meter.draw(canvas, paint, i * (each + gap), 0, each, h, levels[i], false, d);
        return image;
    }
}
