package id.pintasan.ikon;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public class MainActivity extends Activity {

    private static final int REQ_GALLERY = 11;
    private static final int ICON_PX = 192;

    static class AppItem {
        String label, pkg, cls;
        Drawable icon;          // ikon asli
        Drawable packIcon;      // ikon dari icon pack (cache)
        boolean packChecked;
    }

    private final List<AppItem> all = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private final List<IconPack> packs = new ArrayList<>();
    private IconPack current;

    private TextView packBtn;
    private EditText search;
    private AppAdapter adapter;
    private Consumer<Bitmap> galleryCallback;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        packBtn = findViewById(R.id.packBtn);
        search = findViewById(R.id.search);
        ListView list = findViewById(R.id.list);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> showEdit(shown.get(pos)));

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) { applyFilter(); }
            public void afterTextChanged(Editable s) { }
        });
        packBtn.setOnClickListener(v -> choosePack());
        updatePackLabel();

        new Thread(this::loadData).start();
    }

    /* ---------- Data ---------- */

    private void loadData() {
        PackageManager pm = getPackageManager();

        List<AppItem> apps = new ArrayList<>();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(main, 0)) {
            if (ri.activityInfo.packageName.equals(getPackageName())) continue;
            AppItem it = new AppItem();
            it.label = String.valueOf(ri.loadLabel(pm));
            it.pkg = ri.activityInfo.packageName;
            it.cls = ri.activityInfo.name;
            it.icon = ri.loadIcon(pm);
            apps.add(it);
        }
        Collections.sort(apps, (a, c) -> a.label.compareToIgnoreCase(c.label));

        Map<String, String> found = new LinkedHashMap<>();
        String[] actions = {"org.adw.launcher.THEMES", "com.novalauncher.THEME",
                "com.anddoes.launcher.THEME", "com.gau.go.launcherex.theme"};
        for (String act : actions) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(act), 0)) {
                found.putIfAbsent(ri.activityInfo.packageName, String.valueOf(ri.loadLabel(pm)));
            }
        }
        List<IconPack> loaded = new ArrayList<>();
        for (Map.Entry<String, String> e : found.entrySet()) {
            try { loaded.add(new IconPack(pm, e.getKey(), e.getValue())); } catch (Exception ignored) { }
        }

        runOnUiThread(() -> {
            all.clear(); all.addAll(apps);
            packs.clear(); packs.addAll(loaded);
            String saved = getPrefs().getString("pack", null);
            current = null;
            for (IconPack p : packs) if (p.pkg.equals(saved)) current = p;
            updatePackLabel();
            applyFilter();
        });
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences("prefs", Context.MODE_PRIVATE);
    }

    private void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (AppItem it : all) {
            if (q.isEmpty() || it.label.toLowerCase(Locale.ROOT).contains(q)) shown.add(it);
        }
        adapter.notifyDataSetChanged();
    }

    private void updatePackLabel() {
        packBtn.setText("Icon pack:  " + (current == null ? "tidak dipakai (ketuk untuk pilih)" : current.label));
    }

    private Drawable iconFor(AppItem it) {
        if (current != null) {
            if (!it.packChecked) {
                it.packChecked = true;
                String name = current.match(it.pkg, it.cls);
                it.packIcon = name == null ? null : current.drawable(name);
            }
            if (it.packIcon != null) return it.packIcon;
        }
        return it.icon;
    }

    private void choosePack() {
        if (packs.isEmpty()) {
            Toast.makeText(this, "Belum ada icon pack terpasang di HP ini", Toast.LENGTH_LONG).show();
            return;
        }
        String[] items = new String[packs.size() + 1];
        items[0] = "Tanpa icon pack";
        for (int i = 0; i < packs.size(); i++) items[i + 1] = packs.get(i).label;
        new AlertDialog.Builder(this).setTitle("Pilih icon pack")
                .setItems(items, (d, which) -> {
                    current = which == 0 ? null : packs.get(which - 1);
                    getPrefs().edit().putString("pack", current == null ? null : current.pkg).apply();
                    for (AppItem it : all) { it.packChecked = false; it.packIcon = null; }
                    updatePackLabel();
                    adapter.notifyDataSetChanged();
                }).show();
    }

    /* ---------- Dialog edit & buat pintasan ---------- */

    private void showEdit(AppItem it) {
        View v = getLayoutInflater().inflate(R.layout.dialog_edit, null);
        ImageView preview = v.findViewById(R.id.preview);
        EditText name = v.findViewById(R.id.name);
        Button btnPack = v.findViewById(R.id.btnPack);
        Button btnGallery = v.findViewById(R.id.btnGallery);

        name.setText(it.label);
        Bitmap[] chosen = {IconPack.toBitmap(iconFor(it), ICON_PX)};
        preview.setImageBitmap(chosen[0]);

        Consumer<Bitmap> setIcon = bmp -> { chosen[0] = bmp; preview.setImageBitmap(bmp); };

        btnPack.setOnClickListener(x -> {
            if (current == null) {
                Toast.makeText(this, "Pilih icon pack dulu di halaman utama", Toast.LENGTH_SHORT).show();
            } else {
                pickFromPack(setIcon);
            }
        });
        btnGallery.setOnClickListener(x -> {
            galleryCallback = setIcon;
            Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
            startActivityForResult(Intent.createChooser(i, "Pilih gambar"), REQ_GALLERY);
        });

        new AlertDialog.Builder(this).setTitle(it.label).setView(v)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Buat pintasan", (d, w) -> {
                    String n = name.getText().toString().trim();
                    createShortcut(it, n.isEmpty() ? it.label : n, chosen[0]);
                }).show();
    }

    private void pickFromPack(Consumer<Bitmap> cb) {
        final List<String> filtered = new ArrayList<>(current.names());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        box.setPadding(pad, pad, pad, 0);

        EditText filter = new EditText(this);
        filter.setHint("Cari ikon…");
        filter.setSingleLine(true);
        box.addView(filter, new LinearLayout.LayoutParams(-1, -2));

        GridView grid = new GridView(this);
        grid.setNumColumns(4);
        grid.setVerticalSpacing(dp(6));
        box.addView(grid, new LinearLayout.LayoutParams(-1, dp(360)));

        BaseAdapter ga = new BaseAdapter() {
            public int getCount() { return filtered.size(); }
            public Object getItem(int i) { return filtered.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) {
                ImageView iv = cv instanceof ImageView ? (ImageView) cv : new ImageView(MainActivity.this);
                iv.setLayoutParams(new GridView.LayoutParams(dp(64), dp(64)));
                iv.setPadding(dp(6), dp(6), dp(6), dp(6));
                iv.setImageDrawable(current.drawable(filtered.get(i)));
                return iv;
            }
        };
        grid.setAdapter(ga);

        filter.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
            public void onTextChanged(CharSequence s, int a, int c, int d) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                filtered.clear();
                for (String n : current.names()) if (q.isEmpty() || n.toLowerCase(Locale.ROOT).contains(q)) filtered.add(n);
                ga.notifyDataSetChanged();
            }
            public void afterTextChanged(Editable s) { }
        });

        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Pilih ikon").setView(box)
                .setNegativeButton("Tutup", null).create();
        grid.setOnItemClickListener((p, view, pos, id) -> {
            Drawable d = current.drawable(filtered.get(pos));
            if (d != null) cb.accept(IconPack.toBitmap(d, ICON_PX));
            dlg.dismiss();
        });
        dlg.show();
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_GALLERY || result != RESULT_OK || data == null || data.getData() == null || galleryCallback == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            Bitmap src = BitmapFactory.decodeStream(in);
            if (src == null) throw new Exception("decode gagal");
            int side = Math.min(src.getWidth(), src.getHeight());
            Bitmap sq = Bitmap.createBitmap(src, (src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
            galleryCallback.accept(Bitmap.createScaledBitmap(sq, ICON_PX, ICON_PX, true));
        } catch (Exception e) {
            Toast.makeText(this, "Gagal membuka gambar", Toast.LENGTH_SHORT).show();
        }
    }

    private void createShortcut(AppItem it, String label, Bitmap icon) {
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            Toast.makeText(this, "Launcher kamu belum mendukung pintasan", Toast.LENGTH_LONG).show();
            return;
        }
        Intent launch = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(it.pkg, it.cls)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ShortcutInfo info = new ShortcutInfo.Builder(this, "s_" + System.currentTimeMillis())
                .setShortLabel(label)
                .setIcon(Icon.createWithBitmap(icon))
                .setIntent(launch)
                .build();
        sm.requestPinShortcut(info, null);
        Toast.makeText(this, "Konfirmasi penambahan di layar utama. Di MIUI/Oppo/Vivo, aktifkan izin \"Pintasan layar utama\" bila gagal.", Toast.LENGTH_LONG).show();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /* ---------- Adapter daftar app ---------- */

    private class AppAdapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View cv, ViewGroup parent) {
            if (cv == null) cv = getLayoutInflater().inflate(R.layout.item_app, parent, false);
            AppItem it = shown.get(i);
            ((ImageView) cv.findViewById(R.id.icon)).setImageDrawable(iconFor(it));
            ((TextView) cv.findViewById(R.id.label)).setText(it.label);
            return cv;
        }
    }
}
