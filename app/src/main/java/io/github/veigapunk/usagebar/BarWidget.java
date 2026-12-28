package io.github.veigapunk.usagebar;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.util.Date;
import java.util.List;

/** The bar on the home screen. Tapping the meters cycles providers; the caption opens the app. */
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

    /** With nothing expanded in the app, the bar shows the first provider. */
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
        v.setOnClickPendingIntent(R.id.caption, open);
        Store store = new Store(context);
        List<Merge.Entry> all = Sync.entries(store);
        Merge.Entry e = Merge.find(all, shown(store));
        if (e == null) {
            v.setViewVisibility(R.id.chip, View.GONE);
            v.setTextViewText(R.id.caption, context.getString(R.string.widget_empty));
            v.setOnClickPendingIntent(android.R.id.background, open);
            return v;
        }
        Chip chip = Chip.of(e.id, e.rec);
        long now = System.currentTimeMillis();
        float density = context.getResources().getDisplayMetrics().density;
        int wide = Math.max(110, Math.min(400, options == null ? 180 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)));
        int w = Math.round((wide - 28) * density), h = Math.round(26 * density);
        Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        new ChipDrawing(context, 15).draw(new Canvas(image), chip, true, true, w, h, false);
        v.setViewVisibility(R.id.chip, View.VISIBLE);
        v.setImageViewBitmap(R.id.chip, image);
        v.setInt(R.id.chip, "setImageAlpha", e.stale(now) ? 140 : 255);
        v.setContentDescription(R.id.chip, chip.describe(Rec.name(e.id)) + ". Tap for the next provider");
        v.setTextViewText(R.id.caption, caption(context, e, chip));
        PendingIntent cycle = PendingIntent.getBroadcast(context, 1, new Intent(context, BarWidget.class).setAction(CYCLE),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(R.id.chip, cycle);
        return v;
    }

    /** Clock times, not countdowns: the launcher may keep this picture for a while. */
    private static String caption(Context context, Merge.Entry e, Chip chip) {
        StringBuilder out = new StringBuilder(Rec.name(e.id));
        if (chip.hottest() != null) out.append(' ').append(Fmt.pct(chip.hottest()));
        if (e.at > 0) out.append(" · ").append(DateFormat.getTimeFormat(context).format(new Date(e.at)));
        return out.toString();
    }
}
