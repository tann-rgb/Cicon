package id.pintasan.ikon;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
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
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

public class MainActivity extends Activity {

    private static final int REQ_GALLERY = 11;
    private static final int REQ_BG = 12;
    private static final int ICON_PX = 192;
    private static final String UNSET = "__unset__";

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

    private TextView langBtn, iconsMsg;
    private EditText search;
    private View searchBar, searchClear;
    private LinearLayout chipsApps, chipsIcons;
    private AppAdapter adapter;
    private GridView iconGrid;
    private BaseAdapter iconAdapter;
    private final List<String> iconNames = new ArrayList<>();

    private final View[] pages = new View[3];
    private LiquidBar bar;
    private GlassButton searchBtn;
    private View bottomRow;          // bar tab + tombol bulat
    private boolean searchOpen;      // kolom cari di pojok kanan sedang terbuka
    private final List<Animator> aurora = new ArrayList<>();
    private int tabIndex = 1; // 0 = Ikon, 1 = App, 2 = Galeri
    private View scrim;
    private ImageView bgImage;

    private ImageView galleryPreview;
    private View galleryUse;
    private TextView galleryRemoveBg;
    private Bitmap galleryOriginal;
    private boolean galleryNoBg;
    private Bitmap galleryBitmap;
    private Consumer<Bitmap> galleryCallback;
    private Runnable dialogRefresh;

    /* ---------- Bahasa & mode warna ---------- */

    @Override
    protected void attachBaseContext(Context base) {
        SharedPreferences sp = base.getSharedPreferences("prefs", Context.MODE_PRIVATE);
        String lang = sp.getString("lang", null);
        boolean light = "light".equals(sp.getString("theme", "dark"));
        Configuration c = new Configuration(base.getResources().getConfiguration());
        // Mode warna dipaksa sesuai pilihan di menu Tema (bukan mengikuti pengaturan sistem).
        // Gelap = resource biasa; Terang = resource berkualifier -notnight.
        c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (light ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
        if (lang != null) c.setLocale(new Locale(lang));
        super.attachBaseContext(base.createConfigurationContext(c));
    }

    /* ---------- Siklus hidup ---------- */

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        tabIndex = b != null ? b.getInt("tab", 1) : 1;

        scrim = findViewById(R.id.scrim);
        bgImage = findViewById(R.id.bgImage);
        applySystemBars();
        loadBackground(); // sekalian memanggil applyBlur()
        langBtn = findViewById(R.id.langBtn);
        iconsMsg = findViewById(R.id.iconsMsg);
        search = findViewById(R.id.search);
        searchBar = findViewById(R.id.searchBar);
        searchClear = findViewById(R.id.searchClear);
        iconGrid = findViewById(R.id.iconGrid);
        chipsApps = findViewById(R.id.chipsApps);
        chipsIcons = findViewById(R.id.chipsIcons);
        galleryPreview = findViewById(R.id.galleryPreview);
        galleryUse = findViewById(R.id.btnGalleryUse);

        // Tombol bahasa
        langBtn.setText(R.string.lang_switch_label);
        langBtn.setOnClickListener(v -> {
            String cur = getResources().getConfiguration().getLocales().get(0).getLanguage();
            String next = "en".equals(cur) ? "id" : "en";
            getPrefs().edit().putString("lang", next).apply();
            recreate();
        });

        // Tombol Tema: mode hitam/putih + gambar latar
        findViewById(R.id.themeBtn).setOnClickListener(v -> showLookMenu());

        // Halaman App: ketuk = edit, tekan lama = pintasan cepat
        ListView list = findViewById(R.id.list);
        adapter = new AppAdapter(shown);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> showEdit(shown.get(pos), null));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            AppItem it = shown.get(pos);
            createShortcut(it, it.label, IconPack.toBitmap(iconFor(it), ICON_PX));
            return true;
        });
        // Kolom cari tersendiri: dipakai oleh tab Ikon dan tab App
        search.addTextChangedListener(new SimpleWatcher(() -> {
            applyFilter();
            refreshIcons();
        }));
        bottomRow = findViewById(R.id.bottomRow);
        // tombol X: tutup kolom cari (teks ikut dikosongkan)
        searchClear.setOnClickListener(v -> collapseSearch(true));
        findViewById(R.id.btnShuffle).setOnClickListener(v -> shuffleIcon());
        search.setOnEditorActionListener((tv, actionId, ev) -> {
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.clearFocus();
            return true;
        });

        // Halaman Ikon: ketuk ikon = pilih app untuk ikon itu
        iconAdapter = iconGridAdapter(iconNames, 64);
        iconGrid.setAdapter(iconAdapter);
        iconGrid.setOnItemClickListener((p, v, pos, id) -> {
            if (current == null) return;
            Drawable d = current.drawable(iconNames.get(pos));
            if (d != null) pickAppThen(IconPack.toBitmap(d, ICON_PX));
        });

        // Halaman Galeri
        galleryPreview.setColorFilter(getColor(R.color.muted));
        galleryPreview.setImageResource(R.drawable.ic_tab_gallery);
        galleryUse.setAlpha(0.5f);
        findViewById(R.id.btnGalleryPick).setOnClickListener(v -> pickGalleryImage());
        galleryUse.setOnClickListener(v -> {
            if (galleryBitmap != null) pickAppThen(galleryBitmap);
        });
        galleryRemoveBg = findViewById(R.id.btnGalleryRemoveBg);
        galleryRemoveBg.setOnClickListener(v -> toggleGalleryBg());
        findViewById(R.id.btnGalleryWeb).setOnClickListener(v -> openWebSearch(getString(R.string.web_query_default)));

        // Bar liquid glass + tombol kaca
        pages[0] = findViewById(R.id.pageIcons);
        pages[1] = findViewById(R.id.pageApps);
        pages[2] = findViewById(R.id.pageGallery);
        bar = findViewById(R.id.bar);
        bar.setTabs(
                new int[]{R.drawable.ic_tab_icons, R.drawable.ic_tab_apps, R.drawable.ic_tab_gallery},
                new int[]{R.string.tab_icons, R.string.tab_apps, R.string.tab_gallery});
        bar.setListener(this::onTabSelected);
        bar.select(tabIndex, false);
        searchBtn = findViewById(R.id.searchBtn);
        searchBtn.setOnClickListener(v -> onSearchPressed());
        onTabSelected(tabIndex);

        startAurora();
        new Thread(this::loadData).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyBlur();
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
        if (scrim != null) {
            float a = blur ? 0.5f : 0.93f;
            // Kalau ada gambar latar, selubung diatur lewat penggeser di menu Tema.
            if (hasBg()) a = getPrefs().getInt("bg_dim", 40) / 100f;
            scrim.setAlpha(a);
        }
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

    /* ---------- Tema (hitam/putih) & gambar latar ---------- */

    private boolean isLight() {
        return "light".equals(getPrefs().getString("theme", "dark"));
    }

    /** Ikon status bar & navigasi: gelap di mode terang, putih di mode gelap. */
    private void applySystemBars() {
        View d = getWindow().getDecorView();
        int flags = d.getSystemUiVisibility();
        int m = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        d.setSystemUiVisibility(isLight() ? (flags | m) : (flags & ~m));
    }

    private File bgFile() { return new File(getFilesDir(), "bg.jpg"); }

    private boolean hasBg() { return bgImage != null && bgImage.getVisibility() == View.VISIBLE; }

    /** Muat gambar latar yang tersimpan (kalau ada), lalu sesuaikan selubung. */
    private void loadBackground() {
        Bitmap b = null;
        File f = bgFile();
        if (f.exists()) {
            try { b = BitmapFactory.decodeFile(f.getAbsolutePath()); }
            catch (Exception | OutOfMemoryError ignored) { }
        }
        if (bgImage != null) {
            bgImage.setImageBitmap(b);
            bgImage.setVisibility(b != null ? View.VISIBLE : View.GONE);
        }
        applyBlur();
    }

    private void pickBackground() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(i, getString(R.string.choose_image)), REQ_BG);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.image_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /** Perkecil sesuai layar, putar sesuai EXIF, simpan ke penyimpanan app (tetap ada setelah app ditutup). */
    private void saveBackground(Uri uri) {
        final int max = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        new Thread(() -> {
            boolean ok = false;
            try {
                int rot = 0;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    int orient = new ExifInterface(in).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                    if (orient == ExifInterface.ORIENTATION_ROTATE_90) rot = 90;
                    else if (orient == ExifInterface.ORIENTATION_ROTATE_180) rot = 180;
                    else if (orient == ExifInterface.ORIENTATION_ROTATE_270) rot = 270;
                } catch (Exception ignored) { }

                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    BitmapFactory.decodeStream(in, null, o);
                }
                int sample = 1;
                while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= max) sample *= 2;
                o.inJustDecodeBounds = false;
                o.inSampleSize = sample;
                Bitmap bmp;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    bmp = BitmapFactory.decodeStream(in, null, o);
                }
                if (bmp != null) {
                    if (rot != 0) {
                        Matrix m = new Matrix();
                        m.postRotate(rot);
                        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                    }
                    File tmp = new File(getFilesDir(), "bg.tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        ok = bmp.compress(Bitmap.CompressFormat.JPEG, 90, out);
                    }
                    if (ok) ok = tmp.renameTo(bgFile());
                }
            } catch (Exception | OutOfMemoryError e) {
                ok = false;
            }
            final boolean res = ok;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (res) {
                    loadBackground();
                    Toast.makeText(this, R.string.bg_saved, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, R.string.bg_failed, Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void clearBackground() {
        bgFile().delete();
        loadBackground();
    }

    /** Ganti mode warna lalu bangun ulang halaman supaya semua resource ikut berganti. */
    private void chooseMode(String mode, AlertDialog dlg) {
        if (mode.equals(isLight() ? "light" : "dark")) return;
        getPrefs().edit().putString("theme", mode).apply();
        if (dlg != null) dlg.dismiss();
        recreate();
    }

    private TextView sectionLabel(int textRes) {
        TextView t = new TextView(this);
        t.setText(textRes);
        t.setTextSize(13);
        t.setTextColor(getColor(R.color.muted));
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(14), 0, dp(8));
        return t;
    }

    private Button menuButton(int textRes, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(textRes);
        b.setAllCaps(false);
        b.setTypeface(null, Typeface.BOLD);
        b.setBackgroundResource(primary ? R.drawable.bg_button_glow : R.drawable.bg_chip);
        b.setTextColor(getColor(primary ? R.color.on_accent : R.color.accent));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.setMargins(0, 0, 0, dp(8));
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    /** Menu Tema: pilih mode hitam/putih, ganti/hapus gambar latar, atur selubung. */
    private void showLookMenu() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), dp(8));
        final AlertDialog[] dlg = new AlertDialog[1];

        box.addView(sectionLabel(R.string.mode_title));
        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        boolean light = isLight();
        modes.addView(chip(getString(R.string.mode_dark), !light, v -> chooseMode("dark", dlg[0])));
        modes.addView(chip(getString(R.string.mode_light), light, v -> chooseMode("light", dlg[0])));
        box.addView(modes);

        box.addView(sectionLabel(R.string.bg_title));
        box.addView(menuButton(R.string.bg_pick, true, v -> { dlg[0].dismiss(); pickBackground(); }));
        if (bgFile().exists()) {
            box.addView(menuButton(R.string.bg_clear, false, v -> { dlg[0].dismiss(); clearBackground(); }));
            box.addView(sectionLabel(R.string.bg_dim));
            SeekBar sb = new SeekBar(this);
            sb.setMax(85);
            sb.setProgress(getPrefs().getInt("bg_dim", 40));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    getPrefs().edit().putInt("bg_dim", p).apply();
                    applyBlur();
                }
                public void onStartTrackingTouch(SeekBar s) { }
                public void onStopTrackingTouch(SeekBar s) { }
            });
            box.addView(sb);
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dlg[0] = new GlassBuilder(this).setTitle(R.string.menu_title).setView(sv)
                .setNegativeButton(R.string.close, null).create();
        dlg[0].show();
    }

    /* ---------- Tab & tombol bulat ---------- */

    private void onTabSelected(int idx) {
        tabIndex = idx;
        // kolom cari ditutup & dikosongkan tiap pindah tab; hint mengikuti tab
        collapseSearch(false);
        search.setText("");
        search.setHint(idx == 0 ? R.string.search_icons : R.string.search_apps);
        for (int i = 0; i < pages.length; i++) {
            View p = pages[i];
            p.animate().cancel();
            if (i == idx) {
                p.setAlpha(0f);
                p.setTranslationY(dp(10));
                p.setVisibility(View.VISIBLE);
                p.animate().alpha(1f).translationY(0f).setDuration(240).start();
            } else {
                p.setVisibility(View.GONE);
            }
        }
        if (searchBtn != null) {
            int[] actIcons = {R.drawable.ic_search, R.drawable.ic_search, R.drawable.ic_add};
            int[] actDesc = {R.string.desc_search, R.string.desc_search, R.string.desc_add_image};
            searchBtn.setIcon(actIcons[idx]);
            searchBtn.setContentDescription(getString(actDesc[idx]));
        }
        if (idx == 0) refreshIcons();
    }

    /** Tombol bulat di pojok kanan: cari (tab Ikon & App, kolom cari melebar), tambah gambar (tab Galeri). */
    private void onSearchPressed() {
        if (tabIndex == 2) {
            pickGalleryImage();
        } else {
            expandSearch();
        }
    }

    /** Acak ikon dari icon pack, lalu pilih app untuk ikon itu (dulu di tombol bulat, kini tombol "Acak" di tab Ikon). */
    private void shuffleIcon() {
        if (current == null || iconNames.isEmpty()) {
            Toast.makeText(this, R.string.icons_pick_pack, Toast.LENGTH_SHORT).show();
            return;
        }
        String n = iconNames.get(new Random().nextInt(iconNames.size()));
        Drawable d = current.drawable(n);
        if (d != null) pickAppThen(IconPack.toBitmap(d, ICON_PX));
    }

    /** Kolom cari melebar dari pojok kanan ke kiri, menutupi bar tab. */
    private void expandSearch() {
        if (searchOpen) { focusKeyboard(search); return; }
        searchOpen = true;
        searchBar.animate().cancel();
        bottomRow.animate().cancel();
        searchBar.setAlpha(0f);
        searchBar.setScaleX(0.25f);
        searchBar.setVisibility(View.VISIBLE);
        searchBar.post(() -> {
            searchBar.setPivotX(searchBar.getWidth());
            searchBar.setPivotY(searchBar.getHeight() / 2f);
            searchBar.animate().alpha(1f).scaleX(1f).setDuration(240).start();
            focusKeyboard(search);
        });
        bottomRow.animate().alpha(0f).setDuration(160)
                .withEndAction(() -> { if (searchOpen) bottomRow.setVisibility(View.INVISIBLE); })
                .start();
    }

    /** Tutup kolom cari, kosongkan teksnya, dan kembalikan bar tab. */
    private void collapseSearch(boolean animate) {
        if (!searchOpen) return;
        searchOpen = false;
        search.setText("");
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
        searchBar.animate().cancel();
        bottomRow.animate().cancel();
        bottomRow.setVisibility(View.VISIBLE);
        if (!animate) {
            searchBar.setVisibility(View.GONE);
            bottomRow.setAlpha(1f);
            return;
        }
        bottomRow.animate().alpha(1f).setDuration(200).start();
        searchBar.animate().alpha(0f).scaleX(0.25f).setDuration(180)
                .withEndAction(() -> { if (!searchOpen) searchBar.setVisibility(View.GONE); })
                .start();
    }

    @Override
    public void onBackPressed() {
        if (searchOpen) { collapseSearch(true); return; }
        super.onBackPressed();
    }

    /** Hapus latar gambar di halaman galeri; tekan lagi untuk mengembalikan. */
    private void toggleGalleryBg() {
        if (galleryBitmap == null) {
            Toast.makeText(this, R.string.gallery_hint, Toast.LENGTH_SHORT).show();
            return;
        }
        if (galleryNoBg) {
            galleryBitmap = galleryOriginal;
            galleryNoBg = false;
            galleryRemoveBg.setText(R.string.remove_bg);
        } else {
            Bitmap nb = BgRemover.remove(galleryBitmap);
            if (nb == null) {
                Toast.makeText(this, R.string.bg_remove_failed, Toast.LENGTH_LONG).show();
                return;
            }
            galleryBitmap = nb;
            galleryNoBg = true;
            galleryRemoveBg.setText(R.string.restore_bg);
        }
        galleryPreview.setImageBitmap(galleryBitmap);
    }

    /** Buka pencarian gambar di browser, lalu hasil unduhan bisa dipilih lewat galeri. */
    private void openWebSearch(String query) {
        try {
            Uri u = Uri.parse("https://www.google.com/search?tbm=isch&q=" + Uri.encode(query));
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.web_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void focusKeyboard(EditText e) {
        e.requestFocus();
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
    }

    private void pickGalleryImage() {
        galleryCallback = bmp -> {
            galleryBitmap = bmp;
            galleryOriginal = bmp;
            galleryNoBg = false;
            galleryRemoveBg.setText(R.string.remove_bg);
            galleryPreview.clearColorFilter();
            galleryPreview.setImageBitmap(bmp);
            galleryUse.setAlpha(1f);
        };
        openGallery();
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
            // Pertama kali: langsung pakai icon pack pertama supaya ikon langsung tampil.
            String saved = getPrefs().getString("pack", UNSET);
            current = null;
            if (UNSET.equals(saved)) {
                if (!packs.isEmpty()) current = packs.get(0);
            } else {
                for (IconPack p : packs) if (p.pkg.equals(saved)) current = p;
            }
            resetPackIcons();
            rebuildChips();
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
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (String n : current.names()) {
                if (q.isEmpty() || n.toLowerCase(Locale.ROOT).contains(q)) iconNames.add(n);
            }
        } else {
            iconsMsg.setText(packs.isEmpty() ? R.string.no_pack_installed : R.string.icons_pick_pack);
        }
        iconsMsg.setVisibility(has ? View.GONE : View.VISIBLE);
        iconGrid.setVisibility(has ? View.VISIBLE : View.GONE);
        iconAdapter.notifyDataSetChanged();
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

    private void resetPackIcons() {
        for (AppItem it : all) { it.packChecked = false; it.packIcon = null; }
    }

    /* ---------- Pilihan icon pack (chip langsung tampil) ---------- */

    private void setPack(IconPack p) {
        current = p;
        getPrefs().edit().putString("pack", p == null ? "" : p.pkg).apply();
        resetPackIcons();
        adapter.notifyDataSetChanged();
        rebuildChips();
        refreshIcons();
        if (dialogRefresh != null) dialogRefresh.run();
    }

    private void rebuildChips() {
        fillChips(chipsApps);
        fillChips(chipsIcons);
    }

    private void fillChips(ViewGroup container) {
        container.removeAllViews();
        if (packs.isEmpty()) {
            container.setVisibility(View.GONE);
            return;
        }
        container.setVisibility(View.VISIBLE);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(chip(getString(R.string.chip_none), current == null, v -> setPack(null)));
        for (IconPack p : packs) {
            row.addView(chip(p.label, p == current, v -> setPack(p)));
        }
        hs.addView(row);
        container.addView(hs, new ViewGroup.LayoutParams(-1, -2));
    }

    private TextView chip(String text, boolean on, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setSingleLine(true);
        t.setPadding(dp(16), dp(9), dp(16), dp(9));
        t.setBackgroundResource(on ? R.drawable.bg_chip_on : R.drawable.bg_chip);
        t.setTextColor(on ? getColor(R.color.on_accent) : getColor(R.color.text));
        if (on) t.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(8), 0);
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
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

    /* ---------- Dialog edit: pilihan ikon langsung tampil ---------- */

    private void showEdit(AppItem it, Bitmap preset) {
        View v = getLayoutInflater().inflate(R.layout.dialog_edit, null);
        ImageView preview = v.findViewById(R.id.preview);
        EditText name = v.findViewById(R.id.name);
        LinearLayout chips = v.findViewById(R.id.dialogChips);
        EditText filter = v.findViewById(R.id.iconFilter);
        GridView grid = v.findViewById(R.id.choiceGrid);
        TextView btnRemoveBg = v.findViewById(R.id.btnRemoveBg);
        TextView btnWeb = v.findViewById(R.id.btnWeb);

        name.setText(it.label);
        Bitmap[] chosen = {preset != null ? preset : IconPack.toBitmap(iconFor(it), ICON_PX)};
        preview.setImageBitmap(chosen[0]);
        Consumer<Bitmap> setIcon = bmp -> { chosen[0] = bmp; preview.setImageBitmap(bmp); };
        final Bitmap[] before = {null};
        // memilih ikon baru membatalkan status "latar dihapus"
        Consumer<Bitmap> pick = bmp -> {
            before[0] = null;
            btnRemoveBg.setText(R.string.remove_bg);
            setIcon.accept(bmp);
        };
        btnRemoveBg.setOnClickListener(x -> {
            if (before[0] != null) {
                setIcon.accept(before[0]);
                before[0] = null;
                btnRemoveBg.setText(R.string.remove_bg);
                return;
            }
            Bitmap nb = BgRemover.remove(chosen[0]);
            if (nb == null) {
                Toast.makeText(this, R.string.bg_remove_failed, Toast.LENGTH_LONG).show();
            } else {
                before[0] = chosen[0];
                setIcon.accept(nb);
                btnRemoveBg.setText(R.string.restore_bg);
            }
        });
        btnWeb.setOnClickListener(x -> {
            String n = name.getText().toString().trim();
            openWebSearch((n.isEmpty() ? it.label : n) + " " + getString(R.string.web_query_default));
        });

        final List<String> names = new ArrayList<>();
        BaseAdapter ga = new BaseAdapter() {
            public int getCount() { return 2 + names.size(); }
            public Object getItem(int i) { return i; }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) {
                ImageView iv = cv instanceof ImageView ? (ImageView) cv : new ImageView(MainActivity.this);
                iv.setLayoutParams(new GridView.LayoutParams(dp(52), dp(52)));
                iv.setPadding(dp(6), dp(6), dp(6), dp(6));
                iv.clearColorFilter();
                if (i == 0) {
                    iv.setBackgroundResource(R.drawable.bg_chip);
                    iv.setImageDrawable(it.icon);
                } else if (i == 1) {
                    iv.setBackgroundResource(R.drawable.bg_chip);
                    iv.setImageResource(R.drawable.ic_add);
                    iv.setColorFilter(0xFF4DA3FF);
                } else {
                    iv.setBackground(null);
                    iv.setImageDrawable(current == null ? null : current.drawable(names.get(i - 2)));
                }
                return iv;
            }
        };
        grid.setAdapter(ga);

        Runnable refresh = () -> {
            fillChips(chips);
            boolean has = current != null;
            filter.setVisibility(has ? View.VISIBLE : View.GONE);
            names.clear();
            if (has) {
                String q = filter.getText().toString().trim().toLowerCase(Locale.ROOT);
                for (String n : current.names()) {
                    if (q.isEmpty() || n.toLowerCase(Locale.ROOT).contains(q)) names.add(n);
                }
            }
            ga.notifyDataSetChanged();
        };
        filter.addTextChangedListener(new SimpleWatcher(refresh));

        grid.setOnItemClickListener((p, view, pos, id) -> {
            if (pos == 0) {
                pick.accept(IconPack.toBitmap(it.icon, ICON_PX));
            } else if (pos == 1) {
                galleryCallback = pick;
                openGallery();
            } else if (current != null) {
                Drawable d = current.drawable(names.get(pos - 2));
                if (d != null) pick.accept(IconPack.toBitmap(d, ICON_PX));
            }
        });

        dialogRefresh = refresh;
        refresh.run();

        AlertDialog dlg = new GlassBuilder(this).setTitle(it.label).setView(v)
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.make_widget, (d, w) -> createWidget(it, chosen[0]))
                .setPositiveButton(R.string.make_shortcut, (d, w) -> {
                    String n = name.getText().toString().trim();
                    createShortcut(it, n.isEmpty() ? it.label : n, chosen[0]);
                }).create();
        dlg.setOnDismissListener(d -> dialogRefresh = null);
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
        if (req == REQ_BG) {
            if (result == RESULT_OK && data != null && data.getData() != null) saveBackground(data.getData());
            return;
        }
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
