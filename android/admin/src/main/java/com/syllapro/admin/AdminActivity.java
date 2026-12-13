package com.syllapro.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.DateFormat;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SYLLAPRO ADMIN — gère le store comme un gestionnaire de fichiers :
 * chaque application est un dossier, chaque version (APK) est un fichier.
 * Les réglages du store (annonce, bandeau, blocage, nom et numéros) sont aussi des dossiers.
 */
public class AdminActivity extends Activity {
    private static final int BG = 0xFF0B1020, CARD = 0xFF151B2E, ROW = 0xFF0E1427, LINE = 0xFF263049,
            ACC = 0xFF3B82F6, MUT = 0xFF8B94AD, GOLD = 0xFFFBBF24, RED = 0xFFB91C1C, GREEN = 0xFF4ADE80;
    private static final int PICK_APK = 1, PICK_AD_IMAGE = 2, PICK_ICON = 3;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final ExecutorService images = Executors.newFixedThreadPool(3);
    private final Map<String, Bitmap> imageCache = new HashMap<>();
    private final Map<String, Bitmap> newPhotos = new HashMap<>(); // photos changées, en attente de publication
    private SharedPreferences prefs;
    private Gh gh;

    // données chargées
    private JSONObject annonces = new JSONObject();
    private String annoncesSha;
    private JSONObject appsOverrides = new JSONObject();
    private String appsSha;
    private JSONObject config = new JSONObject();
    private String configSha;
    private JSONArray adminApps = new JSONArray();   // applications (dossiers) et leurs versions (fichiers)
    private JSONArray assets = new JSONArray();      // fichiers APK réellement présents sur GitHub
    private boolean loaded;

    // navigation
    private static final String HOME = "home";
    private String screen = "";
    private String curPkg;

    // écran
    private TextView status;
    private ScrollView scroll;
    private String iconForPackage, uploadForPackage;
    private ImageView annPreview;
    private Uri annNewImage;
    private boolean annRemoveImage;
    private AlertDialog progressDialog;
    private ProgressBar progressBar;
    private TextView progressText;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("admin", MODE_PRIVATE);
        String t = prefs.getString("token", "");
        if (t.isEmpty()) showLogin(); else { gh = new Gh(t); showMain(); }
    }

    @Override
    public void onBackPressed() {
        if (screen.startsWith("app:") || screen.startsWith("set:")) showHome();
        else super.onBackPressed();
    }

    // ================================================================ outils d'interface

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button button(String s, int color) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(round(color, 12));
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        b.setStateListAnimator(null);
        return b;
    }

    private EditText input(String hint, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(0xFF5D6787);
        e.setTextSize(16);
        e.setBackground(round(ROW, 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setSingleLine(true);
        }
        return e;
    }

    private LinearLayout.LayoutParams fill(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 16));
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        if (title != null) c.addView(text(title, 17, Color.WHITE, true));
        parent.addView(c, fill(12));
        return c;
    }

    private void label(LinearLayout c, String s) {
        c.addView(text(s, 13, MUT, false), fill(10));
    }

    private Switch toggle(LinearLayout c, String s) {
        Switch sw = new Switch(this);
        sw.setText(s);
        sw.setTextColor(Color.WHITE);
        sw.setTextSize(16);
        c.addView(sw, fill(10));
        return sw;
    }

    private void section(LinearLayout parent, String title) {
        TextView t = text(title, 14, MUT, true);
        t.setPadding(dp(4), 0, 0, 0);
        parent.addView(t, fill(20));
    }

    /** Ouvre un lien dans Chrome si installé, sinon dans le navigateur par défaut */
    private void openInChrome(String url) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String[] chromes = {"com.android.chrome", "com.chrome.beta", "com.chrome.dev"};
        for (String pkg : chromes) {
            try {
                i.setPackage(pkg);
                startActivity(i);
                return;
            } catch (Exception ignored) { }
        }
        i.setPackage(null);
        try { startActivity(i); } catch (Exception e) { toast("Aucun navigateur trouvé"); }
    }

    private void copy(String what, String s) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText(what, s));
    }

    private void copyLink(String url) {
        copy("lien", url);
        toast("Lien copié : collez-le dans la barre d'adresse de Chrome");
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private static String size(long b) {
        if (b <= 0) return "";
        if (b < 1048576) return Math.max(1, b / 1024) + " Ko";
        return String.format(Locale.FRANCE, "%.1f Mo", b / 1048576.0);
    }

    private static String date(long seconds) {
        if (seconds <= 0) return "";
        return DateFormat.getDateInstance(DateFormat.SHORT, Locale.FRANCE).format(new Date(seconds * 1000L));
    }

    /** Charge une image du web (avec cache) dans un ImageView */
    private void loadImage(final String url, final ImageView iv) {
        if (url == null || url.isEmpty()) return;
        Bitmap c = imageCache.get(url);
        if (c != null) { iv.setImageBitmap(c); return; }
        iv.setTag(url);
        images.execute(() -> {
            try {
                HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
                con.setConnectTimeout(15000);
                con.setReadTimeout(20000);
                final Bitmap bm = BitmapFactory.decodeStream(con.getInputStream());
                con.disconnect();
                if (bm == null) return;
                main.post(() -> {
                    imageCache.put(url, bm);
                    if (url.equals(iv.getTag())) iv.setImageBitmap(bm);
                });
            } catch (Exception ignored) { }
        });
    }

    // ================================================================ tâches en arrière-plan

    interface Work { void run() throws Exception; }

    private void task(final String waitText, final Work work, final Runnable after) {
        showProgress(waitText, false);
        bg.execute(() -> {
            try {
                work.run();
                main.post(() -> { hideProgress(); if (after != null) after.run(); });
            } catch (final Exception e) {
                main.post(() -> {
                    hideProgress();
                    new AlertDialog.Builder(AdminActivity.this).setTitle("Erreur")
                            .setMessage(e.getMessage() == null ? e.toString() : e.getMessage())
                            .setPositiveButton("OK", null).show();
                });
            }
        });
    }

    private void showProgress(String s, boolean bar) {
        hideProgress();
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(22), dp(22), dp(22), dp(16));
        progressText = new TextView(this);
        progressText.setText(s);
        progressText.setTextSize(16);
        l.addView(progressText);
        progressBar = new ProgressBar(this, null, bar ? android.R.attr.progressBarStyleHorizontal : android.R.attr.progressBarStyle);
        if (bar) progressBar.setMax(100);
        l.addView(progressBar, fill(12));
        progressDialog = new AlertDialog.Builder(this).setView(l).setCancelable(false).show();
    }

    private void hideProgress() {
        if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
    }

    private void published(String what) {
        toast(what + " — visible sur les box dans 2 à 3 minutes");
        refreshStatus();
    }

    /** Demande de confirmation simple */
    private void confirm(String title, String msg, String yes, int yesColor, final Runnable go) {
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
                .setPositiveButton(yes, (x, w) -> go.run())
                .setNegativeButton("Annuler", null).show();
        if (yesColor == RED) d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xFFEF4444);
    }

    /** Fenêtre avec une zone de texte */
    interface TextDone { void done(String s); }

    private void ask(String title, String help, String current, boolean multi, int inputType, final TextDone done) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        if (help != null) l.addView(text(help, 13, MUT, false));
        final EditText e = input("", multi);
        if (inputType != 0) e.setInputType(inputType);
        e.setTextColor(Color.WHITE);
        e.setText(current);
        e.setSelectAllOnFocus(true);
        l.addView(e, fill(10));
        new AlertDialog.Builder(this).setTitle(title).setView(l)
                .setPositiveButton("Enregistrer", (x, w) -> done.done(e.getText().toString().trim()))
                .setNegativeButton("Annuler", null).show();
        e.requestFocus();
    }

    /** Menu (liste d'actions) */
    private void menu(String title, List<String> labels, final List<Runnable> actions) {
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Fermer", null).show();
    }

    // ================================================================ connexion

    private void showLogin() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(18), dp(28), dp(18), dp(28));
        sv.addView(l);

        ImageView logo = new ImageView(this);
        logo.setImageResource(getApplicationInfo().icon);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(72), dp(72));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        l.addView(logo, lp);
        TextView h = text("SYLLAPRO ADMIN", 24, Color.WHITE, true);
        h.setGravity(Gravity.CENTER);
        l.addView(h, fill(10));

        LinearLayout c = card(l, "Connexion (une seule fois)");
        c.addView(text("1. Appuyez sur « Créer ma clé GitHub » ci-dessous (connectez-vous à GitHub si demandé).\n"
                + "2. Token name : SYLLAPRO ADMIN · Expiration : No expiration\n"
                + "3. Repository access : Only select repositories → store-tv\n"
                + "4. Permissions → Contents : Read and write · Actions : Read and write\n"
                + "5. Generate token → copiez la clé (github_pat_…) et collez-la ici.", 14, 0xFFC7CDE0, false), fill(8));
        Button create = button("Créer ma clé GitHub (ouvre Chrome)", LINE);
        create.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openInChrome("https://github.com/settings/personal-access-tokens/new");
            }
        });
        c.addView(create, fill(12));
        Button copy = button("Copier le lien (si Chrome ne s'ouvre pas)", LINE);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { copyLink("https://github.com/settings/personal-access-tokens/new"); }
        });
        c.addView(copy, fill(8));
        final EditText tok = input("github_pat_…", false);
        tok.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        c.addView(tok, fill(12));
        Button paste = button("📋 Coller la clé copiée", LINE);
        paste.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(AdminActivity.this);
                    tok.setText(t == null ? "" : t.toString().trim());
                } else {
                    toast("Rien à coller : copiez d'abord la clé dans GitHub");
                }
            }
        });
        c.addView(paste, fill(8));
        Button go = button("Se connecter", ACC);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String t = tok.getText().toString().trim();
                if (t.length() < 20) { toast("Collez la clé GitHub complète"); return; }
                final Gh g = new Gh(t);
                final boolean[] okay = {false};
                task("Vérification de la clé…", new Work() {
                    @Override public void run() throws Exception { okay[0] = g.canWrite(); }
                }, new Runnable() {
                    @Override public void run() {
                        if (!okay[0]) {
                            toast("Cette clé n'a pas accès en écriture à store-tv. Vérifiez les étapes 3 et 4.");
                            return;
                        }
                        prefs.edit().putString("token", t).apply();
                        gh = g;
                        showMain();
                    }
                });
            }
        });
        c.addView(go, fill(12));
        setContentView(sv);
    }


    // ================================================================ squelette d'une page

    /** Crée une page : barre du haut (retour, titre, actualiser), chemin, état ; renvoie la zone de contenu */
    private LinearLayout page(String id, String title, String path) {
        screen = id;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(12), dp(10), dp(4));
        if (!HOME.equals(id)) {
            Button back = button("←", LINE);
            back.setTextSize(20);
            back.setPadding(dp(14), dp(2), dp(14), dp(2));
            back.setOnClickListener(v -> showHome());
            bar.addView(back);
        } else {
            ImageView logo = new ImageView(this);
            logo.setImageResource(getApplicationInfo().icon);
            bar.addView(logo, new LinearLayout.LayoutParams(dp(38), dp(38)));
        }
        TextView h = text(title, 20, Color.WHITE, true);
        h.setPadding(dp(10), 0, dp(6), 0);
        h.setSingleLine(true);
        h.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(h, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button reload = button("⟳", LINE);
        reload.setTextSize(18);
        reload.setPadding(dp(14), dp(2), dp(14), dp(2));
        reload.setOnClickListener(v -> loadAll());
        bar.addView(reload);
        root.addView(bar);

        // chemin, comme dans un gestionnaire de fichiers
        TextView crumb = text("📂 " + path, 13, 0xFFC7CDE0, false);
        crumb.setPadding(dp(14), dp(4), dp(14), 0);
        root.addView(crumb);
        status = text("", 12, MUT, false);
        status.setPadding(dp(14), dp(2), dp(14), 0);
        root.addView(status);
        refreshStatus();

        scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(2), dp(12), dp(40));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        return content;
    }

    /**
     * Une ligne de la liste (dossier ou fichier) : image ou emoji à gauche, titre, sous-titre, bouton ⋮.
     * Toucher = ouvrir ; appui long ou ⋮ = menu.
     */
    private LinearLayout row(LinearLayout parent, String emoji, String iconUrl, Bitmap iconBitmap, String title, String sub,
                             int subColor, Runnable tap, final Runnable more) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(10), dp(10), dp(6), dp(10));
        r.setBackground(round(ROW, 14));

        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setBackground(round(LINE, 12));
        TextView em = text(emoji, 24, Color.WHITE, false);
        em.setGravity(Gravity.CENTER);
        box.addView(em, new android.widget.FrameLayout.LayoutParams(dp(52), dp(52)));
        if (iconBitmap != null || (iconUrl != null && !iconUrl.isEmpty())) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setPadding(dp(3), dp(3), dp(3), dp(3));
            box.addView(iv, new android.widget.FrameLayout.LayoutParams(dp(52), dp(52)));
            if (iconBitmap != null) { iv.setImageBitmap(iconBitmap); em.setText(""); }
            else loadImage(iconUrl, iv);
        }
        r.addView(box, new LinearLayout.LayoutParams(dp(52), dp(52)));

        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(4), 0);
        TextView t = text(title, 16, Color.WHITE, true);
        tx.addView(t);
        if (sub != null && !sub.isEmpty()) tx.addView(text(sub, 12, subColor, false));
        r.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        if (more != null) {
            TextView dots = text("⋮", 26, MUT, true);
            dots.setGravity(Gravity.CENTER);
            dots.setOnClickListener(v -> more.run());
            r.addView(dots, new LinearLayout.LayoutParams(dp(40), dp(52)));
            r.setOnLongClickListener(v -> { more.run(); return true; });
        }
        if (tap != null) r.setOnClickListener(v -> tap.run());
        parent.addView(r, fill(8));
        return r;
    }

    /** Bouton d'action dans une grille de 2 colonnes */
    private void actions(LinearLayout parent, String[] labels, int[] colors, Runnable[] runs) {
        for (int i = 0; i < labels.length; i += 2) {
            LinearLayout line = new LinearLayout(this);
            for (int k = i; k < Math.min(i + 2, labels.length); k++) {
                Button b = button(labels[k], colors[k]);
                b.setTextSize(14);
                final Runnable go = runs[k];
                b.setOnClickListener(v -> go.run());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                if (k > i) lp.leftMargin = dp(8);
                line.addView(b, lp);
            }
            if (i + 1 >= labels.length) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            parent.addView(line, fill(8));
        }
    }

    // ================================================================ chargement

    private void showMain() {
        page(HOME, "SYLLAPRO ADMIN", "Store");
        loadAll();
    }

    private void loadAll() {
        task("Chargement…", () -> {
            Gh.FileData a = gh.getFile("store/annonces.json");
            annonces = a != null && a.bytes.length > 0 ? new JSONObject(a.text()) : new JSONObject();
            annoncesSha = a != null ? a.sha : null;
            Gh.FileData o = gh.getFile("store/apps.json");
            appsOverrides = o != null && o.bytes.length > 0 ? new JSONObject(o.text()) : new JSONObject();
            appsSha = o != null ? o.sha : null;
            Gh.FileData c = gh.getFile("store/config.json");
            config = c != null && c.bytes.length > 0 ? new JSONObject(c.text()) : new JSONObject();
            configSha = c != null ? c.sha : null;
            assets = gh.appsRelease().optJSONArray("assets");
            if (assets == null) assets = new JSONArray();
            JSONArray list;
            try {
                // admin.json : toutes les applications (même masquées) avec leurs fichiers
                list = new JSONObject(Gh.publicGet(Gh.SITE + "admin.json?t=" + System.currentTimeMillis())).optJSONArray("apps");
            } catch (Exception e) {
                try {
                    list = new JSONObject(Gh.publicGet(Gh.SITE + "catalog.json?t=" + System.currentTimeMillis())).optJSONArray("apps");
                } catch (Exception e2) {
                    list = null;
                }
            }
            adminApps = list != null ? list : new JSONArray();
            cleanDeleted();
            for (int i = 0; i < adminApps.length(); i++) applyOverrides(adminApps.getJSONObject(i));
        }, () -> {
            loaded = true;
            redraw();
        });
    }

    /** Réaffiche l'écran courant */
    private void redraw() {
        int y = scroll != null ? scroll.getScrollY() : 0;
        if (screen.startsWith("app:")) showApp(screen.substring(4));
        else if ("set:annonce".equals(screen)) showAnnonce();
        else if ("set:bandeau".equals(screen)) showBandeau();
        else if ("set:blocage".equals(screen)) showBlocage();
        else if ("set:infos".equals(screen)) showInfos();
        else if ("set:plus".equals(screen)) showPlus();
        else showHome();
        final int yy = y;
        if (scroll != null) scroll.post(() -> scroll.scrollTo(0, yy));
    }

    private void refreshStatus() {
        bg.execute(() -> {
            final String s = gh == null ? "" : gh.lastRun();
            main.post(() -> { if (status != null) status.setText(s); });
        });
    }

    private JSONObject sub(JSONObject o, String k) {
        JSONObject r = o.optJSONObject(k);
        if (r == null) {
            r = new JSONObject();
            try { o.put(k, r); } catch (Exception ignored) { }
        }
        return r;
    }

    // ================================================================ données des applications

    private Set<Long> assetIds() {
        Set<Long> s = new HashSet<>();
        for (int i = 0; i < assets.length(); i++) s.add(assets.optJSONObject(i).optLong("id"));
        return s;
    }

    /** Retire les fichiers déjà supprimés sur GitHub (le site met 2-3 min à se mettre à jour) */
    private void cleanDeleted() throws Exception {
        Set<Long> ids = assetIds();
        Set<String> urls = new HashSet<>();
        for (int i = 0; i < assets.length(); i++) urls.add(assets.optJSONObject(i).optString("browser_download_url"));
        JSONArray keep = new JSONArray();
        for (int i = 0; i < adminApps.length(); i++) {
            JSONObject a = adminApps.getJSONObject(i);
            JSONArray vs = versions(a), nv = new JSONArray();
            for (int k = 0; k < vs.length(); k++) {
                JSONObject v = vs.getJSONObject(k);
                boolean exists = v.has("id") ? ids.contains(v.optLong("id")) : urls.contains(v.optString("url"));
                if (exists) nv.put(v);
            }
            a.put("versions", nv);
            if (nv.length() > 0) keep.put(a);
        }
        adminApps = keep;
    }

    private JSONArray versions(JSONObject app) {
        JSONArray vs = app.optJSONArray("versions");
        if (vs == null || vs.length() == 0) {
            // ancien catalogue : une seule version
            vs = new JSONArray();
            if (!app.optString("url").isEmpty()) {
                try {
                    JSONObject v = new JSONObject();
                    v.put("versionCode", app.optLong("versionCode"));
                    v.put("versionName", app.optString("versionName"));
                    v.put("size", app.optLong("size"));
                    v.put("url", app.optString("url"));
                    v.put("updated", app.optLong("updated"));
                    vs.put(v);
                    app.put("versions", vs);
                } catch (Exception ignored) { }
            }
        }
        return vs;
    }

    private JSONObject findApp(String pkg) {
        for (int i = 0; i < adminApps.length(); i++) {
            JSONObject a = adminApps.optJSONObject(i);
            if (a != null && pkg.equals(a.optString("package"))) return a;
        }
        return null;
    }

    private JSONObject over(String pkg) {
        JSONObject o = appsOverrides.optJSONObject(pkg);
        if (o == null) {
            o = new JSONObject();
            try { appsOverrides.put(pkg, o); } catch (Exception ignored) { }
        }
        return o;
    }

    /** Applique tout de suite à l'écran les réglages de store/apps.json (nom, versions, masquée…) */
    private void applyOverrides(JSONObject app) throws Exception {
        String pkg = app.optString("package");
        JSONObject o = appsOverrides.optJSONObject(pkg);
        if (o == null) o = new JSONObject();
        String detected = app.optString("detectedName", app.optString("name"));
        if (!app.has("detectedName")) app.put("detectedName", detected);
        app.put("name", o.optString("name", "").isEmpty() ? detected : o.optString("name"));
        app.put("hidden", o.optBoolean("hidden"));
        app.put("description", o.optString("description", ""));
        JSONObject names = o.optJSONObject("versionNames");
        JSONArray vs = versions(app);
        long def = o.has("defaultVersion") ? o.optLong("defaultVersion") : -1;
        JSONObject defV = null;
        for (int k = 0; k < vs.length(); k++) {
            JSONObject v = vs.getJSONObject(k);
            if (!v.has("apkVersionName")) v.put("apkVersionName", v.optString("versionName"));
            String custom = names != null ? names.optString(String.valueOf(v.optLong("versionCode")), "").trim() : "";
            v.put("versionName", custom.isEmpty() ? v.optString("apkVersionName") : custom);
            if (v.optLong("versionCode") == def) defV = v;
        }
        if (defV == null && vs.length() > 0) defV = vs.getJSONObject(0);
        if (defV != null) {
            app.put("versionCode", defV.optLong("versionCode"));
            app.put("versionName", defV.optString("versionName"));
        }
    }

    /** Modifie store/apps.json pour une application, puis réaffiche */
    interface Edit { void apply(JSONObject o) throws Exception; }

    private void editApp(final String pkg, final Edit edit, final String done) {
        task("Enregistrement…", () -> {
            JSONObject o = over(pkg);
            edit.apply(o);
            if (o.length() == 0) appsOverrides.remove(pkg);
            appsSha = gh.putFile("store/apps.json", (appsOverrides.toString(2) + "\n").getBytes("UTF-8"), appsSha, "Admin : " + pkg);
            JSONObject a = findApp(pkg);
            if (a != null) applyOverrides(a);
        }, () -> { published(done); redraw(); });
    }

    /** Fichiers envoyés pas encore rangés dans un dossier (publication en cours) */
    private List<JSONObject> pendingFiles(String pkg) {
        Set<Long> known = new HashSet<>();
        Set<String> knownUrls = new HashSet<>();
        for (int i = 0; i < adminApps.length(); i++) {
            JSONArray vs = versions(adminApps.optJSONObject(i));
            for (int k = 0; k < vs.length(); k++) {
                known.add(vs.optJSONObject(k).optLong("id", -1));
                knownUrls.add(vs.optJSONObject(k).optString("url"));
            }
        }
        List<JSONObject> res = new ArrayList<>();
        for (int i = 0; i < assets.length(); i++) {
            JSONObject x = assets.optJSONObject(i);
            if (x == null || known.contains(x.optLong("id")) || knownUrls.contains(x.optString("browser_download_url"))) continue;
            if (!x.optString("name").toLowerCase(Locale.ROOT).endsWith(".apk")) continue;
            String owner = prefs.getString("up:" + x.optString("name"), "");
            if (pkg == null ? owner.isEmpty() || findApp(owner) == null : pkg.equals(owner)) res.add(x);
        }
        return res;
    }

    private static String fileName(String assetName) {
        return assetName.replaceFirst("^\\d{9,}-", "");
    }

    private void pendingRow(LinearLayout parent, final JSONObject x) {
        row(parent, "⏳", null, null, fileName(x.optString("name")),
                size(x.optLong("size")) + " · en cours de rangement (2 à 3 min)", GOLD, null,
                () -> {
                    List<String> l = new ArrayList<>();
                    List<Runnable> r = new ArrayList<>();
                    l.add("🗑 Supprimer ce fichier");
                    r.add(() -> confirm("Supprimer ce fichier ?", fileName(x.optString("name")), "Supprimer", RED,
                            () -> task("Suppression…", () -> { gh.deleteAsset(x.optLong("id")); gh.publish(); },
                                    () -> { published("Fichier supprimé"); loadAll(); })));
                    menu(fileName(x.optString("name")), l, r);
                });
    }

    // ================================================================ ACCUEIL : les dossiers

    private void showHome() {
        LinearLayout c = page(HOME, "SYLLAPRO ADMIN", "Store");
        if (!loaded) return;

        Button add = button("＋  Ajouter un APK", ACC);
        add.setTextSize(17);
        add.setOnClickListener(v -> pickApk(null));
        c.addView(add, fill(10));

        section(c, "📁 APPLICATIONS (" + adminApps.length() + ")");
        if (adminApps.length() == 0)
            c.addView(text("Aucune application. Appuyez sur « Ajouter un APK ».", 14, MUT, false), fill(8));
        for (int i = 0; i < adminApps.length(); i++) {
            final JSONObject a = adminApps.optJSONObject(i);
            final String pkg = a.optString("package");
            int n = versions(a).length();
            String sub = (a.optBoolean("hidden") ? "🙈 Masquée · " : "")
                    + n + (n > 1 ? " versions" : " version") + " · par défaut : v" + a.optString("versionName");
            row(c, "📁", a.optString("icon"), newPhotos.get(pkg), a.optString("name"), sub,
                    a.optBoolean("hidden") ? GOLD : MUT, () -> showApp(pkg), () -> appMenu(a));
        }
        List<JSONObject> pend = pendingFiles(null);
        if (!pend.isEmpty()) {
            section(c, "⏳ ENVOYÉS, EN COURS DE RANGEMENT");
            for (JSONObject x : pend) pendingRow(c, x);
        }

        section(c, "⚙️ RÉGLAGES DU STORE");
        JSONObject an = annonces.optJSONObject("annonce"), ba = annonces.optJSONObject("bandeau"), bl = annonces.optJSONObject("blocage");
        boolean annOn = an != null && an.optBoolean("actif"), banOn = ba != null && ba.optBoolean("actif"), blocked = bl != null && bl.optBoolean("actif");
        row(c, "📢", null, null, "Annonce / Publicité", annOn ? "Affichée : " + an.optString("titre") : "Désactivée",
                annOn ? GREEN : MUT, this::showAnnonce, null);
        row(c, "📜", null, null, "Bandeau défilant", banOn ? ba.optString("texte") : "Désactivé",
                banOn ? GREEN : MUT, this::showBandeau, null);
        row(c, "🔒", null, null, "Blocage du store", blocked ? "⛔ STORE BLOQUÉ en ce moment" : "Non bloqué",
                blocked ? 0xFFF87171 : MUT, this::showBlocage, null);
        row(c, "✏️", null, null, "Nom et numéros", config.optString("name", "SYLLAPRO STORE"), MUT, this::showInfos, null);
        row(c, "🛠", null, null, "Plus d'options", "Versions gardées, site, publication, déconnexion", MUT, this::showPlus, null);
    }

    /** Menu rapide d'une application (⋮ ou appui long sur le dossier) */
    private void appMenu(final JSONObject a) {
        final String pkg = a.optString("package");
        List<String> l = new ArrayList<>();
        List<Runnable> r = new ArrayList<>();
        l.add("📂 Ouvrir le dossier"); r.add(() -> showApp(pkg));
        l.add("🖼 Changer la photo"); r.add(() -> photoMenu(a));
        l.add("✏️ Renommer"); r.add(() -> renameApp(a));
        l.add(a.optBoolean("hidden") ? "👁 Afficher sur les box" : "🙈 Masquer sur les box"); r.add(() -> toggleHidden(a));
        l.add("🗑 Supprimer l'application"); r.add(() -> deleteApp(a));
        menu(a.optString("name"), l, r);
    }

    // ================================================================ DOSSIER D'UNE APPLICATION : ses fichiers

    private void showApp(final String pkg) {
        curPkg = pkg;
        final JSONObject a = findApp(pkg);
        if (a == null) { showHome(); return; }
        LinearLayout c = page("app:" + pkg, a.optString("name"), "Store › " + a.optString("name"));

        // en-tête : grande photo (toucher = changer), nom, état
        LinearLayout head = card(c, null);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout photoBox = new LinearLayout(this);
        photoBox.setOrientation(LinearLayout.VERTICAL);
        photoBox.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackground(round(LINE, 16));
        iv.setPadding(dp(4), dp(4), dp(4), dp(4));
        Bitmap np = newPhotos.get(pkg);
        if (np != null) iv.setImageBitmap(np); else loadImage(a.optString("icon"), iv);
        photoBox.addView(iv, new LinearLayout.LayoutParams(dp(96), dp(96)));
        TextView ph = text("🖼 Changer", 12, 0xFF60A5FA, true);
        ph.setGravity(Gravity.CENTER);
        photoBox.addView(ph);
        photoBox.setOnClickListener(v -> photoMenu(a));
        top.addView(photoBox);
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(14), 0, 0, 0);
        info.addView(text(a.optString("name"), 21, Color.WHITE, true));
        info.addView(text(a.optString("package"), 12, MUT, false));
        info.addView(text(a.optBoolean("hidden") ? "🙈 Masquée (invisible sur les box)" : "👁 Visible sur les box", 13,
                a.optBoolean("hidden") ? GOLD : GREEN, false), fill(6));
        if (!a.optString("description").isEmpty()) info.addView(text(a.optString("description"), 13, 0xFFC7CDE0, false), fill(4));
        top.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(top);
        if (np != null) head.addView(text("Nouvelle photo envoyée : elle apparaît sur les box dans 2 à 3 minutes.", 12, GOLD, false), fill(8));

        actions(head,
                new String[]{"🖼 Photo", "✏️ Renommer", "📝 Description", "↕ Position",
                        a.optBoolean("hidden") ? "👁 Afficher" : "🙈 Masquer", "🗑 Supprimer"},
                new int[]{LINE, LINE, LINE, LINE, LINE, 0xFF7F1D1D},
                new Runnable[]{() -> photoMenu(a), () -> renameApp(a), () -> editDescription(a), () -> editOrder(a),
                        () -> toggleHidden(a), () -> deleteApp(a)});

        Button add = button("＋  Ajouter une version (APK)", ACC);
        add.setTextSize(16);
        add.setOnClickListener(v -> pickApk(pkg));
        c.addView(add, fill(14));

        JSONArray vs = versions(a);
        section(c, "📄 VERSIONS (" + vs.length() + ")");
        c.addView(text("Touchez une version pour la renommer, la mettre par défaut ou la supprimer.", 12, MUT, false), fill(2));
        long def = a.optLong("versionCode");
        for (int k = 0; k < vs.length(); k++) {
            final JSONObject v = vs.optJSONObject(k);
            boolean isDef = v.optLong("versionCode") == def;
            String file = v.optString("file", "");
            if (file.isEmpty()) file = fileName(Uri.parse(v.optString("url")).getLastPathSegment() + "");
            StringBuilder sub = new StringBuilder();
            if (isDef) sub.append("★ Par défaut · ");
            if (k == 0) sub.append("la plus récente · ");
            sub.append(size(v.optLong("size")));
            String d = date(v.optLong("updated"));
            if (!d.isEmpty()) sub.append(" · ").append(d);
            sub.append("\n").append(file);
            if (!v.optString("versionName").equals(v.optString("apkVersionName")))
                sub.append("\nNom d'origine : ").append(v.optString("apkVersionName"));
            row(c, isDef ? "⭐" : "📄", null, null, "Version " + v.optString("versionName"), sub.toString(),
                    isDef ? GOLD : MUT, () -> versionMenu(a, v), () -> versionMenu(a, v));
        }
        for (JSONObject x : pendingFiles(pkg)) pendingRow(c, x);
        int max = config.optInt("versionsMax", 5);
        c.addView(text("Le store garde les " + max + " dernières versions : au-delà, les plus anciennes sont supprimées automatiquement.", 12, MUT, false), fill(12));
    }

    private void versionMenu(final JSONObject a, final JSONObject v) {
        final String pkg = a.optString("package");
        final long code = v.optLong("versionCode");
        boolean isDef = code == a.optLong("versionCode");
        List<String> l = new ArrayList<>();
        List<Runnable> r = new ArrayList<>();
        l.add("✏️ Renommer cette version");
        r.add(() -> ask("Nom de la version", "Ce nom s'affiche sur les box. Laissez vide pour remettre « "
                        + v.optString("apkVersionName") + " ».", v.optString("versionName"), false, 0,
                s -> editApp(pkg, o -> {
                    JSONObject names = o.optJSONObject("versionNames");
                    if (names == null) { names = new JSONObject(); o.put("versionNames", names); }
                    if (s.isEmpty() || s.equals(v.optString("apkVersionName"))) names.remove(String.valueOf(code));
                    else names.put(String.valueOf(code), s);
                    if (names.length() == 0) o.remove("versionNames");
                }, "Version renommée")));
        if (!isDef) {
            l.add("⭐ Mettre par défaut");
            r.add(() -> editApp(pkg, o -> {
                JSONArray vs = versions(a);
                // la plus récente par défaut = mode automatique (les nouvelles versions deviennent la version par défaut)
                if (vs.length() > 0 && vs.getJSONObject(0).optLong("versionCode") == code) o.remove("defaultVersion");
                else o.put("defaultVersion", code);
            }, "Version " + v.optString("versionName") + " par défaut"));
        }
        l.add("🔗 Copier le lien de téléchargement");
        r.add(() -> { copy("lien", v.optString("url")); toast("Lien copié"); });
        l.add("🗑 Supprimer cette version");
        r.add(() -> deleteVersion(a, v));
        String title = "Version " + v.optString("versionName") + (isDef ? "  ★ par défaut" : "");
        menu(title, l, r);
    }

    private void deleteVersion(final JSONObject a, final JSONObject v) {
        if (versions(a).length() <= 1) { deleteApp(a); return; }
        final String pkg = a.optString("package");
        final long code = v.optLong("versionCode");
        confirm("Supprimer la version " + v.optString("versionName") + " ?",
                "Le fichier est effacé du store. Les box qui l'ont déjà installée la gardent.", "Supprimer", RED,
                () -> task("Suppression…", () -> {
                    deleteAssetsOf(v);
                    JSONObject o = appsOverrides.optJSONObject(pkg);
                    if (o != null) {
                        boolean changed = false;
                        JSONObject names = o.optJSONObject("versionNames");
                        if (names != null && names.has(String.valueOf(code))) { names.remove(String.valueOf(code)); changed = true; }
                        if (names != null && names.length() == 0) o.remove("versionNames");
                        if (o.has("defaultVersion") && o.optLong("defaultVersion") == code) { o.remove("defaultVersion"); changed = true; }
                        if (changed) appsSha = gh.putFile("store/apps.json", (appsOverrides.toString(2) + "\n").getBytes("UTF-8"), appsSha, "Admin : " + pkg);
                    }
                    gh.publish();
                    JSONArray vs = versions(a), nv = new JSONArray();
                    for (int k = 0; k < vs.length(); k++) if (vs.getJSONObject(k).optLong("versionCode") != code) nv.put(vs.getJSONObject(k));
                    a.put("versions", nv);
                    applyOverrides(a);
                }, () -> { published("Version supprimée"); redraw(); }));
    }

    /** Supprime sur GitHub le fichier d'une version */
    private void deleteAssetsOf(JSONObject v) throws Exception {
        long id = v.optLong("id", -1);
        boolean done = false;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject x = assets.getJSONObject(i);
            if (x.optLong("id") == id || x.optString("browser_download_url").equals(v.optString("url"))) {
                gh.deleteAsset(x.getLong("id"));
                done = true;
            }
        }
        if (!done && id > 0) gh.deleteAsset(id);
    }

    private void renameApp(final JSONObject a) {
        final String pkg = a.optString("package");
        ask("Nom de l'application", "Laissez vide pour remettre le nom d'origine (« " + a.optString("detectedName") + " »).",
                a.optString("name"), false, 0, s -> editApp(pkg, o -> {
                    if (s.isEmpty() || s.equals(a.optString("detectedName"))) o.remove("name"); else o.put("name", s);
                }, "Nom enregistré"));
    }

    private void editDescription(final JSONObject a) {
        ask("Description", "Petit texte affiché sur les box (facultatif).", a.optString("description"), true, 0,
                s -> editApp(a.optString("package"), o -> { if (s.isEmpty()) o.remove("description"); else o.put("description", s); },
                        "Description enregistrée"));
    }

    private void editOrder(final JSONObject a) {
        JSONObject o = appsOverrides.optJSONObject(a.optString("package"));
        String cur = o != null && o.has("order") ? String.valueOf(o.optInt("order")) : "";
        ask("Position dans le store", "1 = en premier, 2 = en deuxième… Laissez vide pour l'ordre automatique.", cur, false,
                InputType.TYPE_CLASS_NUMBER, s -> editApp(a.optString("package"), x -> {
                    if (s.isEmpty()) x.remove("order"); else x.put("order", Integer.parseInt(s));
                }, "Position enregistrée"));
    }

    private void toggleHidden(final JSONObject a) {
        final boolean hide = !a.optBoolean("hidden");
        editApp(a.optString("package"), o -> { if (hide) o.put("hidden", true); else o.remove("hidden"); },
                hide ? a.optString("name") + " masquée" : a.optString("name") + " affichée");
    }

    private void deleteApp(final JSONObject a) {
        final JSONArray vs = versions(a);
        confirm("Supprimer " + a.optString("name") + " ?",
                "Tous ses fichiers (" + vs.length() + (vs.length() > 1 ? " versions" : " version")
                        + ") sont effacés du store. Elle reste installée sur les box qui l'ont déjà.\n\nPour la cacher sans rien effacer, utilisez plutôt « Masquer ».",
                "Tout supprimer", RED,
                () -> task("Suppression…", () -> {
                    for (int k = 0; k < vs.length(); k++) deleteAssetsOf(vs.getJSONObject(k));
                    for (JSONObject x : pendingFiles(a.optString("package"))) gh.deleteAsset(x.optLong("id"));
                    gh.publish();
                    JSONArray keep = new JSONArray();
                    for (int i = 0; i < adminApps.length(); i++)
                        if (adminApps.getJSONObject(i) != a) keep.put(adminApps.getJSONObject(i));
                    adminApps = keep;
                }, () -> { published(a.optString("name") + " supprimée"); showHome(); }));
    }

    // ================================================================ photos des applications

    private void photoMenu(final JSONObject a) {
        List<String> l = new ArrayList<>();
        List<Runnable> r = new ArrayList<>();
        l.add("🖼 Choisir une nouvelle photo");
        r.add(() -> { iconForPackage = a.optString("package"); pick(PICK_ICON, "image/*"); });
        l.add("↩ Remettre la photo d'origine (celle de l'APK)");
        r.add(() -> resetPhoto(a));
        menu("Photo de " + a.optString("name"), l, r);
    }

    private static String slug(String t) {
        if (t == null) return "";
        t = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Photos de store/icons/ qui correspondent à cette application (même règle que le catalogue) */
    private List<JSONObject> photoFiles(JSONObject a, JSONArray dir) {
        Set<String> keys = new HashSet<>();
        for (String k : new String[]{a.optString("package"), a.optString("name"), a.optString("detectedName")}) {
            String s = slug(k);
            if (!s.isEmpty()) keys.add(s);
        }
        List<JSONObject> res = new ArrayList<>();
        for (int i = 0; i < dir.length(); i++) {
            JSONObject f = dir.optJSONObject(i);
            String n = f.optString("name");
            int dot = n.lastIndexOf('.');
            if (dot < 0 || !n.substring(dot + 1).toLowerCase(Locale.ROOT).matches("png|jpg|jpeg|webp")) continue;
            if (keys.contains(slug(n.substring(0, dot)))) res.add(f);
        }
        return res;
    }

    private void uploadIcon(final String pkg, final Uri u) {
        final Bitmap[] preview = new Bitmap[1];
        task("Envoi de la photo…", () -> {
            Bitmap b = scaled(u, 512);
            preview[0] = b;
            byte[] data = encode(b, true);
            JSONObject a = findApp(pkg);
            // retirer les autres photos de cette application pour que la nouvelle soit bien utilisée
            if (a != null) for (JSONObject f : photoFiles(a, gh.listDir("store/icons")))
                if (!f.optString("name").equals(pkg + ".png")) gh.deleteFile(f.optString("path"), f.optString("sha"), "Admin : ancienne photo " + pkg);
            String path = "store/icons/" + pkg + ".png";
            Gh.FileData old = gh.getFile(path);
            gh.putFile(path, data, old != null ? old.sha : null, "Admin : photo " + pkg);
        }, () -> {
            newPhotos.put(pkg, preview[0]);
            published("Photo enregistrée");
            redraw();
        });
    }

    private void resetPhoto(final JSONObject a) {
        final String pkg = a.optString("package");
        confirm("Remettre la photo d'origine ?", "La photo choisie est retirée : les box affichent de nouveau l'icône de l'application.",
                "Remettre", ACC, () -> task("Suppression de la photo…", () -> {
                    List<JSONObject> files = photoFiles(a, gh.listDir("store/icons"));
                    if (files.isEmpty()) throw new Exception("Cette application utilise déjà sa photo d'origine.");
                    for (JSONObject f : files) gh.deleteFile(f.optString("path"), f.optString("sha"), "Admin : photo d'origine " + pkg);
                }, () -> { newPhotos.remove(pkg); published("Photo d'origine remise"); redraw(); }));
    }

    // ================================================================ RÉGLAGES : annonce, bandeau, blocage, nom, plus

    private void showAnnonce() {
        LinearLayout c = page("set:annonce", "Annonce / Publicité", "Store › Réglages › Annonce");
        LinearLayout cn = card(c, "📢 Annonce / Publicité");
        cn.addView(text("S'affiche en grand à l'ouverture de SYLLAPRO STORE (box et téléphone).", 12, MUT, false), fill(4));
        JSONObject a = sub(annonces, "annonce");
        final Switch on = toggle(cn, "Afficher l'annonce");
        on.setChecked(a.optBoolean("actif"));
        label(cn, "Titre");
        final EditText title = input("Ex. : Promo de Noël", false);
        title.setText(a.optString("titre"));
        cn.addView(title, fill(4));
        label(cn, "Texte");
        final EditText body = input("Votre message…", true);
        body.setText(a.optString("texte"));
        cn.addView(body, fill(4));
        label(cn, "Image (facultatif)");
        annPreview = new ImageView(this);
        annPreview.setAdjustViewBounds(true);
        annPreview.setMaxHeight(dp(220));
        annPreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cn.addView(annPreview, fill(4));
        annNewImage = null;
        annRemoveImage = false;
        String img = a.optString("image");
        if (!img.isEmpty()) loadImage(img.startsWith("http") ? img : Gh.SITE + img, annPreview);
        LinearLayout imgRow = new LinearLayout(this);
        Button choose = button("Choisir une image", LINE);
        choose.setOnClickListener(v -> pick(PICK_AD_IMAGE, "image/*"));
        imgRow.addView(choose, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button remove = button("Retirer", LINE);
        remove.setOnClickListener(v -> { annNewImage = null; annRemoveImage = true; annPreview.setTag(null); annPreview.setImageDrawable(null); });
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.leftMargin = dp(8);
        imgRow.addView(remove, rl);
        cn.addView(imgRow, fill(6));
        label(cn, "Bouton (facultatif) : texte et lien ou numéro WhatsApp");
        final EditText btn = input("Ex. : Contactez-nous", false);
        btn.setText(a.optString("bouton"));
        cn.addView(btn, fill(4));
        final EditText link = input("Ex. : 242069981616 ou https://…", false);
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        link.setText(a.optString("lien"));
        cn.addView(link, fill(6));
        final CheckBox always = new CheckBox(this);
        always.setText("Afficher à chaque ouverture (sinon une seule fois par appareil)");
        always.setTextColor(Color.WHITE);
        always.setChecked(a.optBoolean("toujours"));
        cn.addView(always, fill(6));
        Button save = button("Publier l'annonce", ACC);
        save.setOnClickListener(v -> {
            final boolean isOn = on.isChecked();
            final String t = title.getText().toString().trim(), x = body.getText().toString().trim();
            if (isOn && t.isEmpty() && x.isEmpty() && annNewImage == null) { toast("Ajoutez un titre, un texte ou une image"); return; }
            saveAnnonces("Admin : annonce", () -> {
                JSONObject an = sub(annonces, "annonce");
                if (annNewImage != null) {
                    byte[] data = encode(scaled(annNewImage, 1280), false);
                    String file = "annonce-" + System.currentTimeMillis() + ".jpg";
                    gh.putFile("store/annonces/" + file, data, null, "Admin : image d'annonce");
                    an.put("image", "annonces/" + file);
                    annNewImage = null;
                } else if (annRemoveImage) {
                    an.put("image", "");
                }
                an.put("actif", isOn);
                an.put("titre", t);
                an.put("texte", x);
                an.put("bouton", btn.getText().toString().trim());
                an.put("lien", link.getText().toString().trim());
                an.put("toujours", always.isChecked());
                an.put("id", String.valueOf(System.currentTimeMillis())); // nouvelle annonce = réaffichée une fois
            }, isOn ? "Annonce publiée" : "Annonce désactivée");
        });
        cn.addView(save, fill(10));
    }

    private void showBandeau() {
        LinearLayout c = page("set:bandeau", "Bandeau défilant", "Store › Réglages › Bandeau");
        LinearLayout cb = card(c, "📜 Bandeau défilant");
        cb.addView(text("Texte qui défile en rouge en haut de SYLLAPRO STORE.", 12, MUT, false), fill(4));
        JSONObject b = sub(annonces, "bandeau");
        final Switch on = toggle(cb, "Afficher le bandeau");
        on.setChecked(b.optBoolean("actif"));
        final EditText t = input("Ex. : Abonnement 1 an à 15 000 F — appelez le 06 998 16 16", true);
        t.setText(b.optString("texte"));
        cb.addView(t, fill(6));
        Button save = button("Enregistrer le bandeau", ACC);
        save.setOnClickListener(v -> {
            final boolean isOn = on.isChecked();
            final String s = t.getText().toString().trim().replace('\n', ' ');
            if (isOn && s.isEmpty()) { toast("Écrivez le texte du bandeau"); return; }
            saveAnnonces("Admin : bandeau", () -> {
                JSONObject x = sub(annonces, "bandeau");
                x.put("actif", isOn);
                x.put("texte", s);
            }, isOn ? "Bandeau publié" : "Bandeau désactivé");
        });
        cb.addView(save, fill(10));
    }

    private void showBlocage() {
        LinearLayout c = page("set:blocage", "Blocage du store", "Store › Réglages › Blocage");
        LinearLayout ck = card(c, "🔒 Blocage temporaire");
        ck.addView(text("Quand c'est activé, SYLLAPRO STORE affiche seulement ce message et vos numéros sur toutes les box et téléphones. Les applications déjà installées continuent de marcher.", 12, MUT, false), fill(4));
        JSONObject b = sub(annonces, "blocage");
        final Switch on = toggle(ck, "Bloquer SYLLAPRO STORE");
        on.setChecked(b.optBoolean("actif"));
        label(ck, "Titre");
        final EditText title = input("Application temporairement indisponible", false);
        title.setText(b.optString("titre"));
        ck.addView(title, fill(4));
        label(ck, "Message");
        final EditText msg = input("Ex. : Maintenance jusqu'à 18 h. Merci de votre patience.", true);
        msg.setText(b.optString("message"));
        ck.addView(msg, fill(4));
        Button save = button("Enregistrer le blocage", RED);
        save.setOnClickListener(v -> {
            final boolean isOn = on.isChecked();
            final Runnable go = () -> saveAnnonces("Admin : blocage", () -> {
                JSONObject x = sub(annonces, "blocage");
                x.put("actif", isOn);
                x.put("titre", title.getText().toString().trim());
                x.put("message", msg.getText().toString().trim());
            }, isOn ? "Store BLOQUÉ" : "Store débloqué");
            if (!isOn) go.run();
            else confirm("Bloquer SYLLAPRO STORE ?", "Toutes les box et tous les téléphones verront seulement votre message jusqu'à ce que vous débloquiez.",
                    "Bloquer", RED, go);
        });
        ck.addView(save, fill(10));
    }

    private void showInfos() {
        LinearLayout c = page("set:infos", "Nom et numéros", "Store › Réglages › Nom et numéros");
        LinearLayout ct = card(c, "✏️ Nom et numéros");
        label(ct, "Nom du store");
        final EditText name = input("SYLLAPRO STORE", false);
        name.setText(config.optString("name", "SYLLAPRO STORE"));
        ct.addView(name, fill(4));
        JSONArray cs = config.optJSONArray("contacts");
        final EditText[][] f = new EditText[2][2];
        for (int i = 0; i < 2; i++) {
            label(ct, i == 0 ? "Numéro 1 (affiché) et son WhatsApp (avec indicatif, sans +)" : "Numéro 2 (affiché) et son WhatsApp");
            JSONObject x = cs != null ? cs.optJSONObject(i) : null;
            f[i][0] = input(i == 0 ? "06 998 16 16" : "05 692 62 62", false);
            f[i][0].setInputType(InputType.TYPE_CLASS_PHONE);
            f[i][0].setText(x != null ? x.optString("numero") : "");
            ct.addView(f[i][0], fill(4));
            f[i][1] = input(i == 0 ? "242069981616" : "242056926262", false);
            f[i][1].setInputType(InputType.TYPE_CLASS_PHONE);
            f[i][1].setText(x != null ? x.optString("whatsapp") : "");
            ct.addView(f[i][1], fill(4));
        }
        Button save = button("Enregistrer", ACC);
        save.setOnClickListener(v -> {
            final String n = name.getText().toString().trim();
            if (n.isEmpty()) { toast("Le nom ne peut pas être vide"); return; }
            final JSONArray out = new JSONArray();
            try {
                for (EditText[] p : f) {
                    String num = p[0].getText().toString().trim();
                    if (num.isEmpty()) continue;
                    JSONObject x = new JSONObject();
                    x.put("numero", num);
                    x.put("whatsapp", p[1].getText().toString().replaceAll("[^0-9]", ""));
                    out.put(x);
                }
            } catch (Exception ignored) { }
            saveConfig("Admin : nom et numéros", () -> { config.put("name", n); config.put("contacts", out); }, "Nom et numéros enregistrés");
        });
        ct.addView(save, fill(10));
    }

    private void showPlus() {
        LinearLayout c = page("set:plus", "Plus d'options", "Store › Réglages › Plus d'options");
        LinearLayout cv = card(c, "📄 Versions gardées par application");
        cv.addView(text("Nombre de versions que les box peuvent choisir. Au-delà, les plus anciennes sont supprimées automatiquement.", 12, MUT, false), fill(4));
        final EditText max = input("5", false);
        max.setInputType(InputType.TYPE_CLASS_NUMBER);
        max.setText(String.valueOf(config.optInt("versionsMax", 5)));
        cv.addView(max, fill(8));
        Button saveMax = button("Enregistrer", ACC);
        saveMax.setOnClickListener(v -> {
            int n;
            try { n = Integer.parseInt(max.getText().toString().trim()); } catch (Exception e) { n = 0; }
            if (n < 1 || n > 20) { toast("Choisissez un nombre entre 1 et 20"); return; }
            final int nn = n;
            saveConfig("Admin : versions gardées", () -> config.put("versionsMax", nn), nn + " versions gardées");
        });
        cv.addView(saveMax, fill(8));

        LinearLayout cd = card(c, "🛠 Divers");
        Button site = button("🌐 Ouvrir le site du store", LINE);
        site.setOnClickListener(v -> openInChrome(Gh.SITE));
        cd.addView(site, fill(10));
        Button storeApk = button("🔗 Copier le lien de l'APK du Store", LINE);
        storeApk.setOnClickListener(v -> copyLink("https://github.com/" + Gh.REPO + "/releases/download/store/SyllaProStore.apk"));
        cd.addView(storeApk, fill(8));
        Button pub = button("🔄 Forcer la publication", LINE);
        pub.setOnClickListener(v -> task("Publication…", () -> gh.publish(), () -> published("Publication lancée")));
        cd.addView(pub, fill(8));
        Button out = button("🚪 Se déconnecter de cet appareil", 0xFF7F1D1D);
        out.setOnClickListener(v -> confirm("Se déconnecter ?", "Il faudra recoller la clé GitHub pour revenir.", "Se déconnecter", RED, () -> {
            prefs.edit().remove("token").apply();
            gh = null;
            loaded = false;
            screen = "";
            showLogin();
        }));
        cd.addView(out, fill(8));
    }

    private void saveAnnonces(final String msg, final Work prepare, final String done) {
        task("Enregistrement…", () -> {
            if (prepare != null) prepare.run();
            annoncesSha = gh.putFile("store/annonces.json", (annonces.toString(2) + "\n").getBytes("UTF-8"), annoncesSha, msg);
        }, () -> { published(done); showHome(); });
    }

    private void saveConfig(final String msg, final Work prepare, final String done) {
        task("Enregistrement…", () -> {
            prepare.run();
            configSha = gh.putFile("store/config.json", (config.toString(2) + "\n").getBytes("UTF-8"), configSha, msg);
        }, () -> { published(done); showHome(); });
    }

    // ================================================================ choix de fichiers et envois

    private void pickApk(String pkg) {
        uploadForPackage = pkg;
        pick(PICK_APK, "*/*");
    }

    private void pick(int code, String type) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType(type);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Choisir un fichier"), code);
        } catch (Exception e) {
            toast("Aucun gestionnaire de fichiers sur ce téléphone");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (req == PICK_APK) uploadApk(u, uploadForPackage);
        else if (req == PICK_AD_IMAGE && annPreview != null) {
            annNewImage = u;
            annRemoveImage = false;
            annPreview.setTag(null);
            try { annPreview.setImageBitmap(scaled(u, 900)); } catch (Exception ignored) { }
        } else if (req == PICK_ICON && iconForPackage != null) uploadIcon(iconForPackage, u);
    }

    private String[] nameAndSize(Uri u) {
        String name = "fichier.apk";
        long size = -1;
        Cursor c = getContentResolver().query(u, null, null, null, null);
        if (c != null) {
            if (c.moveToFirst()) {
                int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int s = c.getColumnIndex(OpenableColumns.SIZE);
                if (n >= 0 && !c.isNull(n)) name = c.getString(n);
                if (s >= 0 && !c.isNull(s)) size = c.getLong(s);
            }
            c.close();
        }
        return new String[]{name, String.valueOf(size)};
    }

    private void uploadApk(final Uri u, final String forPkg) {
        final String[] ns = nameAndSize(u);
        final String name = ns[0];
        final long size = Long.parseLong(ns[1]);
        if (!name.toLowerCase(Locale.ROOT).endsWith(".apk")) { toast("Choisissez un fichier .apk"); return; }
        if (size <= 0) { toast("Taille du fichier inconnue : choisissez-le depuis « Fichiers » ou « Téléchargements »"); return; }
        final String safe = System.currentTimeMillis() + "-" + name.replaceAll("[^A-Za-z0-9._-]+", "_");
        showProgress("Envoi de " + name + "…", true);
        bg.execute(() -> {
            try {
                JSONObject rel = gh.appsRelease();
                InputStream in = getContentResolver().openInputStream(u);
                gh.uploadAsset(rel, safe, in, size, new Gh.Progress() {
                    int last = -1;
                    @Override public void on(final long done, final long total) {
                        final int pct = (int) (done * 100 / Math.max(1, total));
                        if (pct == last) return;
                        last = pct;
                        main.post(() -> {
                            progressBar.setProgress(pct);
                            progressText.setText("Envoi de " + name + "… " + pct + " % (" + done / 1048576 + " / " + total / 1048576 + " Mo)");
                        });
                    }
                });
                if (forPkg != null) prefs.edit().putString("up:" + safe, forPkg).apply();
                gh.publish();
                main.post(() -> {
                    hideProgress();
                    published(name + " envoyé");
                    loadAll();
                });
            } catch (final Exception e) {
                main.post(() -> {
                    hideProgress();
                    new AlertDialog.Builder(AdminActivity.this).setTitle("Erreur d'envoi")
                            .setMessage(e.getMessage() == null ? e.toString() : e.getMessage())
                            .setPositiveButton("OK", null).show();
                });
            }
        });
    }

    private Bitmap scaled(Uri u, int max) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream in = getContentResolver().openInputStream(u);
        BitmapFactory.decodeStream(in, null, o);
        in.close();
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= max) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        in = getContentResolver().openInputStream(u);
        Bitmap b = BitmapFactory.decodeStream(in, null, o);
        in.close();
        if (b == null) throw new Exception("Image illisible");
        float k = Math.min(1f, (float) max / Math.max(b.getWidth(), b.getHeight()));
        if (k < 1f) b = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true);
        return b;
    }

    private static byte[] encode(Bitmap b, boolean png) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, png ? 100 : 85, o);
        return o.toByteArray();
    }
}
