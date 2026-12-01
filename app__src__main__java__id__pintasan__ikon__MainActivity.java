package id.pintasan.ikon;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.Window;
import android.view.animation.OvershootInterpolator;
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
        Drawable icon;
        Drawable packIcon;
        boolean packChecked;
    }

    private final List<AppItem> all = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private final List<IconPack> packs = new ArrayList<>();
    private IconPack current;

    private TextView packBtn, langBtn, iconsMsg;
    private EditText search, iconSearch;
    private AppAdapter adapter;
    private GridView iconGrid;
    private BaseAdapter iconAdapter;
    private final List<String> iconNames = new ArrayList<>();

    private final View[] pages = new View[3];
    private final View[] tabs = new View[3];
    private View lens, lensGlow;
    private float lensX, lensW;
    private boolean lensPlaced;
    private ValueAnimator lensAnim;
    private ObjectAnimator glowPulse;
    private View scrim;
    private final ImageView[] tabImg = new ImageView[3];
    private final TextView[] tabTxt = new TextView[3];
    private final List<Animator> aurora = new ArrayList<>();
    private int tabIndex = 1; // 0 = Ikon, 1 = App, 2 = Galeri

    private ImageView galleryPreview;
    private Button galleryUse;
    private Bitmap galleryBitmap;
    private Consumer<Bitmap> galleryCallback;

    /* ---------- Bahasa ---------- */

    @Override
    protected void attachBaseContext(Context base) {
        String lang = base.getSharedPreferences("prefs", Context.MODE_PRIVATE).getString("lang", null);
        if (lang != null) {
            Configuration c = new Configuration(base.getResources().getConfiguration());
            c.setLocale(new Locale(lang));
            base = base.createConfigurationContext(c);
        }
        super.attachBaseContext(base);
    }

    /* ---------- Siklus hidup ---------- */

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        tabIndex = b != null ? b.getInt("tab", 1) : 1;

        scrim = findViewById(R.id.scrim);
        applyBlur();
        packBtn = findViewById(R.id.packBtn);
        langBtn = findViewById(R.id.langBtn);
        iconsMsg = findViewById(R.id.iconsMsg);
        search = findViewById(R.id.search);
        iconSearch = findViewById(R.id.iconSearch);
        iconGrid = findViewById(R.id.iconGrid);
        galleryPreview = findViewById(R.id.galleryPreview);
        galleryUse = findViewById(R.id.btnGalleryUse);

        // Bahasa
        langBtn.setText(R.string.lang_switch_label);
        langBtn.setOnClickListener(v -> {
            String cur = getResources().getConfiguration().getLocales().get(0).getLanguage();
            String next = "en".equals(cur) ? "id" : "en";
            getPrefs().edit().putString("lang", next).apply();
            recreate();
        });

        // Daftar app
        ListView list = findViewById(R.id.list);
        adapter = new AppAdapter(shown);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> showEdit(shown.get(pos), null));
        search.addTextChangedListener(new SimpleWatcher(this::applyFilter));
        packBtn.setOnClickListener(v -> choosePack());
        updatePackLabel();

        // Halaman ikon
        iconAdapter = iconGridAdapter(iconNames, 64);
        iconGrid.setAdapter(iconAdapter);
        iconGrid.setOnItemClickListener((p, v, pos, id) -> {
            if (current == null) return;
            Drawable d = current.drawable(iconNames.get(pos));
            if (d != null) pickAppThen(IconPack.toBitmap(d, ICON_PX));
        });
        iconSearch.addTextChangedListener(new SimpleWatcher(this::refreshIcons));
        iconsMsg.setOnClickListener(v -> choosePack());

        // Halaman galeri
        galleryPreview.setColorFilter(getColor(R.color.muted));
        galleryPreview.setImageResource(R.drawable.ic_tab_gallery);
        galleryUse.setAlpha(0.5f);
        findViewById(R.id.btnGalleryPick).setOnClickListener(v -> {
            galleryCallback = bmp -> {
                galleryBitmap = bmp;
                galleryPreview.clearColorFilter();
                galleryPreview.setImageBitmap(bmp);
                galleryUse.setAlpha(1f);
            };
            openGallery();
        });
        galleryUse.setOnClickListener(v -> {
            if (galleryBitmap != null) pickAppThen(galleryBitmap);
        });

        // Tab bawah
        int[] pageIds = {R.id.pageIcons, R.id.pageApps, R.id.pageGallery};
        int[] tabIds = {R.id.tabIcons, R.id.tabApps, R.id.tabGallery};
        int[] imgIds = {R.id.imgIcons, R.id.imgApps, R.id.imgGallery};
        int[] txtIds = {R.id.txtIcons, R.id.txtApps, R.id.txtGallery};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            pages[i] = findViewById(pageIds[i]);
            tabs[i] = findViewById(tabIds[i]);
            tabImg[i] = findViewById(imgIds[i]);
            tabTxt[i] = findViewById(txtIds[i]);
            tabs[i].setOnClickListener(v -> selectTab(idx));
        }
        lens = findViewById(R.id.lens);
        lensGlow = findViewById(R.id.lensGlow);
        glowPulse = ObjectAnimator.ofFloat(lensGlow, "alpha", 0.5f, 1f);
        glowPulse.setDuration(1600);
        glowPulse.setRepeatCount(ValueAnimator.INFINITE);
        glowPulse.setRepeatMode(ValueAnimator.REVERSE);
        glowPulse.start();
        selectTab(tabIndex);
        startAurora();

        new Thread(this::loadData).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyBlur();
    }

    /* ---------- Blur & kaca ---------- */

    /** Android 12+: latar jendela diburamkan. Kalau blur tidak tersedia, scrim dibuat lebih pekat agar tetap terbaca. */
    private void applyBlur() {
        boolean blur = false;
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                blur = getWindowManager().isCrossWindowBlurEnabled();
                getWindow().setBackgroundBlurRadius(blur ? dp(70) : 0);
            } catch (Exception ignored) { }
        }
        if (scrim != null) scrim.setAlpha(blur ? 0.5f : 0.93f);
    }

    private void styleDialog(AlertDialog dlg) {
        Window w = dlg.getWindow();
        if (w == null) return;
        w.setBackgroundDrawableResource(R.drawable.bg_glass_dialog);
        if (Build.VERSION.SDK_INT >= 31) {
            try { w.setBackgroundBlurRadius(dp(40)); } catch (Exception ignored) { }
        }
    }

    private class GlassBuilder extends AlertDialog.Builder {
        GlassBuilder(Context c) { super(c); }
        @Override
        public AlertDialog create() {
            AlertDialog d = super.create();
            styleDialog(d);
            return d;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tabIndex);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        for (Animator a : aurora) a.cancel();
        if (glowPulse != null) glowPulse.cancel();
        if (lensAnim != null) lensAnim.cancel();
    }

    /* ---------- Efek glow ---------- */

    private void selectTab(int idx) {
        tabIndex = idx;
        int onCol = 0xFF4DA3FF, offCol = 0xCCFFFFFF, muted = getColor(R.color.muted);
        for (int i = 0; i < 3; i++) {
            boolean on = i == idx;
            pages[i].setVisibility(on ? View.VISIBLE : View.GONE);
            tabImg[i].setColorFilter(on ? onCol : offCol);
            tabTxt[i].setTextColor(on ? onCol : muted);
            tabImg[i].animate().scaleX(on ? 1.18f : 1f).scaleY(on ? 1.18f : 1f).setDuration(220).start();
        }
        moveLens(idx);
        if (idx == 0) refreshIcons();
    }

    /** Pil kaca meluncur ke tab tujuan dan melar seperti cairan di tengah perjalanan. */
    private void moveLens(int idx) {
        View t = tabs[idx];
        if (t.getWidth() == 0) {
            t.post(() -> moveLens(idx));
            return;
        }
        float inset = dp(6);
        final float x1 = t.getLeft() + inset, w1 = t.getWidth() - 2 * inset;
        if (!lensPlaced) {
            lensPlaced = true;
            applyLens(x1, w1);
            return;
        }
        if (lensAnim != null) lensAnim.cancel();
        final float x0 = lensX, w0 = lensW;
        final OvershootInterpolator ov = new OvershootInterpolator(0.9f);
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(480);
        va.addUpdateListener(a -> {
            float raw = (float) a.getAnimatedValue();
            float e = ov.getInterpolation(raw);
            float x = x0 + (x1 - x0) * e;
            float w = w0 + (w1 - w0) * e;
            float stretch = (float) Math.sin(Math.PI * raw) * Math.abs(x1 - x0) * 0.35f;
            if (x1 < x0) x -= stretch;
            w += stretch;
            applyLens(x, w);
        });
        lensAnim = va;
        va.start();
    }

    private void applyLens(float x, float w) {
        lensX = x;
        lensW = w;
        ViewGroup.LayoutParams lp = lens.getLayoutParams();
        lp.width = Math.max(1, Math.round(w));
        lens.setLayoutParams(lp);
        lens.setTranslationX(x);
        ViewGroup.LayoutParams gp = lensGlow.getLayoutParams();
        gp.width = Math.max(1, Math.round(w + dp(24)));
        lensGlow.setLayoutParams(gp);
        lensGlow.setTranslationX(x - dp(12));
    }

    private void startAurora() {
        int[] ids = {R.id.aurora1, R.id.aurora2, R.id.aurora3};
        for (int k = 0; k < ids.length; k++) {
            View v = findViewById(ids[k]);
            float dir = k % 2 == 0 ? 1f : -1f;
            ObjectAnimator ax = ObjectAnimator.ofFloat(v, "translationX", 0f, dp(40) * dir);
            ObjectAnimator ay = ObjectAnimator.ofFloat(v, "translationY", 0f, dp(30) * -dir);
            for (ObjectAnimator a : new ObjectAnimator[]{ax, ay}) {
                a.setDuration(7000 + k * 1500L);
                a.setRepeatCount(ValueAnimator.INFINITE);
                a.setRepeatMode(ValueAnimator.REVERSE);
                a.start();
                aurora.add(a);
            }
        }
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
            refreshIcons();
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

    private void refreshIcons() {
        iconNames.clear();
        boolean has = current != null;
        if (has) {
            String q = iconSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (String n : current.names()) {
                if (q.isEmpty() || n.toLowerCase(Locale.ROOT).contains(q)) iconNames.add(n);
            }
        }
        iconsMsg.setVisibility(has ? View.GONE : View.VISIBLE);
        iconSearch.setVisibility(has ? View.VISIBLE : View.GONE);
        iconGrid.setVisibility(has ? View.VISIBLE : View.GONE);
        iconAdapter.notifyDataSetChanged();
    }

    private void updatePackLabel() {
        String name = current == null ? getString(R.string.pack_none) : current.label;
        packBtn.setText(getString(R.string.pack_label, name));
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
            Toast.makeText(this, R.string.no_pack_installed, Toast.LENGTH_LONG).show();
            return;
        }
        String[] items = new String[packs.size() + 1];
        items[0] = getString(R.string.no_pack);
        for (int i = 0; i < packs.size(); i++) items[i + 1] = packs.get(i).label;
        new GlassBuilder(this).setTitle(R.string.choose_pack)
                .setItems(items, (d, which) -> {
                    current = which == 0 ? null : packs.get(which - 1);
                    getPrefs().edit().putString("pack", current == null ? null : current.pkg).apply();
                    for (AppItem it : all) { it.packChecked = false; it.packIcon = null; }
                    updatePackLabel();
                    adapter.notifyDataSetChanged();
                    refreshIcons();
                }).show();
    }

    /* ---------- Pilih app untuk sebuah ikon ---------- */

    private void pickAppThen(Bitmap bmp) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        box.setPadding(pad, pad, pad, 0);

        EditText f = new EditText(this);
        f.setHint(R.string.search_apps);
        f.setSingleLine(true);
        box.addView(f, new LinearLayout.LayoutParams(-1, -2));

        ListView lv = new ListView(this);
        box.addView(lv, new LinearLayout.LayoutParams(-1, dp(380)));

        final List<AppItem> data = new ArrayList<>(all);
        AppAdapter ad = new AppAdapter(data);
        lv.setAdapter(ad);
        f.addTextChangedListener(new SimpleWatcher(() -> {
            String q = f.getText().toString().trim().toLowerCase(Locale.ROOT);
            data.clear();
            for (AppItem it : all) if (q.isEmpty() || it.label.toLowerCase(Locale.ROOT).contains(q)) data.add(it);
            ad.notifyDataSetChanged();
        }));

        AlertDialog dlg = new GlassBuilder(this).setTitle(R.string.choose_app_title)
                .setView(box).setNegativeButton(R.string.cancel, null).create();
        lv.setOnItemClickListener((p, v, pos, id) -> {
            AppItem it = data.get(pos);
            dlg.dismiss();
            showEdit(it, bmp);
        });
        dlg.show();
    }

    /* ---------- Dialog edit & buat pintasan/widget ---------- */

    private void showEdit(AppItem it, Bitmap preset) {
        View v = getLayoutInflater().inflate(R.layout.dialog_edit, null);
        ImageView preview = v.findViewById(R.id.preview);
        EditText name = v.findViewById(R.id.name);
        Button btnPack = v.findViewById(R.id.btnPack);
        Button btnGallery = v.findViewById(R.id.btnGallery);

        name.setText(it.label);
        Bitmap[] chosen = {preset != null ? preset : IconPack.toBitmap(iconFor(it), ICON_PX)};
        preview.setImageBitmap(chosen[0]);

        Consumer<Bitmap> setIcon = bmp -> { chosen[0] = bmp; preview.setImageBitmap(bmp); };

        btnPack.setOnClickListener(x -> {
            if (current == null) {
                Toast.makeText(this, R.string.pick_pack_first, Toast.LENGTH_SHORT).show();
            } else {
                pickFromPack(setIcon);
            }
        });
        btnGallery.setOnClickListener(x -> {
            galleryCallback = setIcon;
            openGallery();
        });

        new GlassBuilder(this).setTitle(it.label).setView(v)
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.make_widget, (d, w) -> createWidget(it, chosen[0]))
                .setPositiveButton(R.string.make_shortcut, (d, w) -> {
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
        filter.setHint(R.string.search_icons);
        filter.setSingleLine(true);
        box.addView(filter, new LinearLayout.LayoutParams(-1, -2));

        GridView grid = new GridView(this);
        grid.setNumColumns(4);
        grid.setVerticalSpacing(dp(6));
        grid.setGravity(android.view.Gravity.CENTER);
        box.addView(grid, new LinearLayout.LayoutParams(-1, dp(360)));

        BaseAdapter ga = iconGridAdapter(filtered, 64);
        grid.setAdapter(ga);

        filter.addTextChangedListener(new SimpleWatcher(() -> {
            String q = filter.getText().toString().trim().toLowerCase(Locale.ROOT);
            filtered.clear();
            for (String n : current.names()) if (q.isEmpty() || n.toLowerCase(Locale.ROOT).contains(q)) filtered.add(n);
            ga.notifyDataSetChanged();
        }));

        AlertDialog dlg = new GlassBuilder(this).setTitle(R.string.pick_icon_title).setView(box)
                .setNegativeButton(R.string.close, null).create();
        grid.setOnItemClickListener((p, view, pos, id) -> {
            Drawable d = current.drawable(filtered.get(pos));
            if (d != null) cb.accept(IconPack.toBitmap(d, ICON_PX));
            dlg.dismiss();
        });
        dlg.show();
    }

    private BaseAdapter iconGridAdapter(List<String> list, int sizeDp) {
        return new BaseAdapter() {
            public int getCount() { return list.size(); }
            public Object getItem(int i) { return list.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) {
                ImageView iv = cv instanceof ImageView ? (ImageView) cv : new ImageView(MainActivity.this);
                iv.setLayoutParams(new GridView.LayoutParams(dp(sizeDp), dp(sizeDp)));
                iv.setPadding(dp(6), dp(6), dp(6), dp(6));
                iv.setImageDrawable(current == null ? null : current.drawable(list.get(i)));
                return iv;
            }
        };
    }

    /* ---------- Galeri ---------- */

    private void openGallery() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
        startActivityForResult(Intent.createChooser(i, getString(R.string.choose_image)), REQ_GALLERY);
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_GALLERY || result != RESULT_OK || data == null || data.getData() == null || galleryCallback == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            Bitmap src = BitmapFactory.decodeStream(in);
            if (src == null) throw new Exception("decode");
            int side = Math.min(src.getWidth(), src.getHeight());
            Bitmap sq = Bitmap.createBitmap(src, (src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
            galleryCallback.accept(Bitmap.createScaledBitmap(sq, ICON_PX, ICON_PX, true));
        } catch (Exception e) {
            Toast.makeText(this, R.string.image_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /* ---------- Pintasan & widget ---------- */

    private void createShortcut(AppItem it, String label, Bitmap icon) {
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            Toast.makeText(this, R.string.shortcut_unsupported, Toast.LENGTH_LONG).show();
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
        Toast.makeText(this, R.string.shortcut_hint, Toast.LENGTH_LONG).show();
    }

    /** Widget 1x1: tidak ada badge launcher di ikonnya. */
    private void createWidget(AppItem it, Bitmap icon) {
        AppWidgetManager awm = AppWidgetManager.getInstance(this);
        IconWidget.savePending(this, it.pkg, it.cls, icon);
        if (awm.isRequestPinAppWidgetSupported()) {
            awm.requestPinAppWidget(new ComponentName(this, IconWidget.class), null, null);
        } else {
            Toast.makeText(this, R.string.widget_unsupported, Toast.LENGTH_LONG).show();
        }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /* ---------- Util ---------- */

    private static class SimpleWatcher implements TextWatcher {
        private final Runnable r;
        SimpleWatcher(Runnable r) { this.r = r; }
        public void beforeTextChanged(CharSequence s, int a, int c, int d) { }
        public void onTextChanged(CharSequence s, int a, int c, int d) { r.run(); }
        public void afterTextChanged(Editable s) { }
    }

    private class AppAdapter extends BaseAdapter {
        private final List<AppItem> data;
        AppAdapter(List<AppItem> data) { this.data = data; }
        public int getCount() { return data.size(); }
        public Object getItem(int i) { return data.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View cv, ViewGroup parent) {
            if (cv == null) cv = getLayoutInflater().inflate(R.layout.item_app, parent, false);
            AppItem it = data.get(i);
            ((ImageView) cv.findViewById(R.id.icon)).setImageDrawable(iconFor(it));
            ((TextView) cv.findViewById(R.id.label)).setText(it.label);
            return cv;
        }
    }
}
