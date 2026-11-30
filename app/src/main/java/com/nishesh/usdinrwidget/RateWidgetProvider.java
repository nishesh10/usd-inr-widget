package com.nishesh.usdinrwidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.SystemClock;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class RateWidgetProvider extends AppWidgetProvider {

    private static final String ACTION_TICK = "com.nishesh.usdinrwidget.TICK";
    private static final String PREFS = "rate_prefs";
    private static final long INTERVAL = AlarmManager.INTERVAL_FIFTEEN_MINUTES;

    // ---------- lifecycle ----------

    @Override
    public void onEnabled(Context context) {
        scheduleTicks(context);
    }

    @Override
    public void onDisabled(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(tickIntent(context));
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] ids) {
        scheduleTicks(context);
        refresh(context, mgr, ids);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_TICK.equals(intent.getAction())) {
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(context, RateWidgetProvider.class));
            if (ids.length > 0) refresh(context, mgr, ids);
        } else {
            super.onReceive(context, intent);
        }
    }

    // ---------- scheduling ----------

    private static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, RateWidgetProvider.class).setAction(ACTION_TICK);
        return PendingIntent.getBroadcast(c, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void scheduleTicks(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + INTERVAL, INTERVAL, tickIntent(c));
    }

    // ---------- refresh ----------

    private void refresh(final Context ctx, final AppWidgetManager mgr, final int[] ids) {
        draw(ctx, mgr, ids, "Updating\u2026");
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                double r = fetchRate();
                if (r > 0) {
                    save(ctx, r);
                    draw(ctx, mgr, ids, null);
                } else {
                    draw(ctx, mgr, ids, "Offline \u2013 showing last value");
                }
            } catch (Throwable t) {
                draw(ctx, mgr, ids, "Offline \u2013 showing last value");
            } finally {
                pending.finish();
            }
        }).start();
    }

    // ---------- storage ----------

    private static double getD(SharedPreferences p, String key) {
        return Double.longBitsToDouble(p.getLong(key, Double.doubleToLongBits(0.0)));
    }

    private static void save(Context c, double newRate) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        double old = getD(p, "rate");
        SharedPreferences.Editor e = p.edit();
        if (old > 0 && Math.abs(newRate - old) > 1e-9) {
            e.putLong("prev", Double.doubleToLongBits(old));
        }
        e.putLong("rate", Double.doubleToLongBits(newRate));
        e.putLong("time", System.currentTimeMillis());
        e.apply();
    }

    // ---------- drawing ----------

    private static void draw(Context ctx, AppWidgetManager mgr, int[] ids, String note) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        double rate = getD(p, "rate");
        double prev = getD(p, "prev");
        long time = p.getLong("time", 0L);

        for (int id : ids) {
            RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_layout);

            if (rate > 0) {
                v.setTextViewText(R.id.rate, String.format(Locale.US, "\u20B9%.2f", rate));
                v.setTextViewText(R.id.inverse,
                        String.format(Locale.US, "1 INR = $%.5f", 1.0 / rate));
            } else {
                v.setTextViewText(R.id.rate, "--");
                v.setTextViewText(R.id.inverse, "");
            }

            if (rate > 0 && prev > 0 && Math.abs(rate - prev) > 1e-9) {
                double diff = rate - prev;
                double pct = diff / prev * 100.0;
                boolean up = diff > 0;
                v.setTextViewText(R.id.change, String.format(Locale.US, "%s %+.2f (%+.2f%%)",
                        up ? "\u25B2" : "\u25BC", diff, pct));
                v.setTextColor(R.id.change, Color.parseColor(up ? "#4ADE80" : "#F87171"));
            } else {
                v.setTextViewText(R.id.change, "Tap to refresh");
                v.setTextColor(R.id.change, Color.parseColor("#9FB3C8"));
            }

            String status;
            if (note != null) {
                status = note;
            } else if (time > 0) {
                status = "Updated " + new SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
                        .format(new Date(time));
            } else {
                status = "Loading\u2026";
            }
            v.setTextViewText(R.id.updated, status);

            Intent i = new Intent(ctx, RateWidgetProvider.class)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, new int[]{id});
            PendingIntent pi = PendingIntent.getBroadcast(ctx, id, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            v.setOnClickPendingIntent(R.id.root, pi);

            mgr.updateAppWidget(id, v);
        }
    }

    // ---------- networking ----------

    private static double fetchRate() {
        String[] urls = {
                "https://open.er-api.com/v6/latest/USD",
                "https://api.frankfurter.app/latest?from=USD&to=INR",
                "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.json"
        };
        for (int n = 0; n < urls.length; n++) {
            try {
                JSONObject j = new JSONObject(httpGet(urls[n]));
                double r;
                if (n == 2) {
                    r = j.getJSONObject("usd").getDouble("inr");
                } else {
                    r = j.getJSONObject("rates").getDouble("INR");
                }
                if (r > 1) return r;
            } catch (Exception ignored) {
                // try next source
            }
        }
        return -1;
    }

    private static String httpGet(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(4000);
        c.setRequestProperty("Accept", "application/json");
        try {
            InputStream in = c.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }
}
