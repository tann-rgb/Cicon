package id.pintasan.ikon;

import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Membaca icon pack standar (appfilter.xml) dari app lain. Hanya baca gambar, tidak ada kode dari pack yang dijalankan. */
public class IconPack {
    public final String pkg;
    public final String label;
    private final Resources res;
    private final Map<String, String> byComponent = new HashMap<>();
    private final Map<String, String> byPackage = new HashMap<>();
    private final List<String> names = new ArrayList<>();

    public IconPack(PackageManager pm, String pkg, String label) throws Exception {
        this.pkg = pkg;
        this.label = label;
        this.res = pm.getResourcesForApplication(pkg);
        parse();
    }

    private void parse() {
        try (InputStream in = res.getAssets().open("appfilter.xml")) {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(in, "UTF-8");
            read(p);
            return;
        } catch (Exception ignored) { }
        try {
            int id = res.getIdentifier("appfilter", "xml", pkg);
            if (id != 0) read(res.getXml(id));
        } catch (Exception ignored) { }
    }

    private void read(XmlPullParser p) throws Exception {
        Set<String> seen = new LinkedHashSet<>();
        int ev;
        while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
            if (ev != XmlPullParser.START_TAG || !"item".equals(p.getName())) continue;
            String comp = p.getAttributeValue(null, "component");
            String d = p.getAttributeValue(null, "drawable");
            if (d == null || d.isEmpty()) continue;
            seen.add(d);
            if (comp == null) continue;
            int a = comp.indexOf('{'), b = comp.indexOf('}');
            if (a >= 0 && b > a) comp = comp.substring(a + 1, b);
            int slash = comp.indexOf('/');
            if (slash <= 0) continue;
            byComponent.putIfAbsent(comp, d);
            byPackage.putIfAbsent(comp.substring(0, slash), d);
        }
        names.addAll(seen);
    }

    public List<String> names() { return names; }

    public String match(String appPkg, String appCls) {
        String d = byComponent.get(appPkg + "/" + appCls);
        return d != null ? d : byPackage.get(appPkg);
    }

    public Drawable drawable(String name) {
        for (String type : new String[]{"drawable", "mipmap"}) {
            int id = res.getIdentifier(name, type, pkg);
            if (id != 0) {
                try { return res.getDrawable(id, null); } catch (Exception ignored) { }
            }
        }
        return null;
    }

    public static Bitmap toBitmap(Drawable d, int size) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        d.setBounds(0, 0, size, size);
        d.draw(c);
        return bmp;
    }
}
