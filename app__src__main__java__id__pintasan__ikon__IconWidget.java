package id.pintasan.ikon;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.RemoteViews;

import java.io.File;
import java.io.FileOutputStream;

/** Widget 1x1: menampilkan ikon pilihan, kalau diketuk membuka app tujuan. Tanpa badge launcher. */
public class IconWidget extends AppWidgetProvider {

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("widgets", Context.MODE_PRIVATE);
    }

    /** Dipanggil dari MainActivity sebelum meminta launcher menaruh widget. */
    public static void savePending(Context c, String pkg, String cls, Bitmap bmp) {
        try (FileOutputStream o = new FileOutputStream(new File(c.getFilesDir(), "w_pending.png"))) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, o);
        } catch (Exception ignored) { }
        prefs(c).edit().putString("pending_pkg", pkg).putString("pending_cls", cls).apply();
    }

    @Override
    public void onUpdate(Context ctx, AppWidgetManager awm, int[] ids) {
        SharedPreferences p = prefs(ctx);
        for (int id : ids) {
            if (p.getString("pkg_" + id, null) == null && p.getString("pending_pkg", null) != null) {
                File pending = new File(ctx.getFilesDir(), "w_pending.png");
                File target = new File(ctx.getFilesDir(), "w_" + id + ".png");
                if (pending.exists() && pending.renameTo(target)) {
                    p.edit().putString("pkg_" + id, p.getString("pending_pkg", null))
                            .putString("cls_" + id, p.getString("pending_cls", null))
                            .remove("pending_pkg").remove("pending_cls").apply();
                }
            }
            render(ctx, awm, id);
        }
    }

    private void render(Context ctx, AppWidgetManager awm, int id) {
        SharedPreferences p = prefs(ctx);
        String pkg = p.getString("pkg_" + id, null);
        String cls = p.getString("cls_" + id, null);
        if (pkg == null || cls == null) return;
        Bitmap bmp = BitmapFactory.decodeFile(new File(ctx.getFilesDir(), "w_" + id + ".png").getPath());
        if (bmp == null) return;

        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_icon);
        rv.setImageViewBitmap(R.id.w_icon, bmp);
        Intent launch = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(pkg, cls)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        rv.setOnClickPendingIntent(R.id.w_root,
                PendingIntent.getActivity(ctx, id, launch, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        awm.updateAppWidget(id, rv);
    }

    @Override
    public void onDeleted(Context ctx, int[] ids) {
        SharedPreferences.Editor e = prefs(ctx).edit();
        for (int id : ids) {
            new File(ctx.getFilesDir(), "w_" + id + ".png").delete();
            e.remove("pkg_" + id).remove("cls_" + id);
        }
        e.apply();
    }
}
