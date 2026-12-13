package com.syllapro.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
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
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SYLLAPRO ADMIN : gère le store depuis le téléphone
 * (applications, photos, annonces, bandeau, blocage, textes).
 */
public class AdminActivity extends Activity {
    private static final int BG = 0xFF0B1020, CARD = 0xFF151B2E, LINE = 0xFF263049, ACC = 0xFF3B82F6, MUT = 0xFF8B94AD;
    private static final int PICK_APK = 1, PICK_AD_IMAGE = 2, PICK_ICON = 3;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private Gh gh;

    // données chargées
    private JSONObject annonces = new JSONObject();
    private String annoncesSha;
    private JSONObject appsOverrides = new JSONObject();
    private String appsSha;
    private JSONObject config = new JSONObject();
    private String configSha;
    private JSONArray catalogApps = new JSONArray();
    private JSONArray assets = new JSONArray();

    // écran
    private TextView status;
    private Switch blockSwitch, annSwitch, bannerSwitch;
    private EditText blockTitle, blockMsg, annTitle, annText, annButton, annLink, bannerText, storeName, phone1, wa1, phone2, wa2;
    private CheckBox annAlways;
    private ImageView annPreview;
    private Uri annNewImage;
    private boolean annRemoveImage;
    private LinearLayout appsList;
    private String iconForPackage;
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
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setStateListAnimator(null);
        return b;
    }

    private EditText input(String hint, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(0xFF5D6787);
        e.setTextSize(16);
        e.setBackground(round(0xFF0E1427, 10));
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
        c.addView(text(title, 17, Color.WHITE, true));
        parent.addView(c, fill(14));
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

    private void copyLink(String url) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("lien", url));
        toast("Lien copié : collez-le dans la barre d'adresse de Chrome");
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ================================================================ tâches en arrière-plan

    interface Work { void run() throws Exception; }

    private void task(final String waitText, final Work work, final Runnable after) {
        showProgress(waitText, false);
        bg.execute(new Runnable() {
            @Override public void run() {
                try {
                    work.run();
                    main.post(new Runnable() { @Override public void run() { hideProgress(); if (after != null) after.run(); } });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            hideProgress();
                            new AlertDialog.Builder(AdminActivity.this).setTitle("Erreur")
                                    .setMessage(e.getMessage() == null ? e.toString() : e.getMessage())
                                    .setPositiveButton("OK", null).show();
                        }
                    });
                }
            }
        });
    }

    private void showProgress(String s, boolean bar) {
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
        toast(what + " — visible sur les box et le site dans 2 à 3 minutes");
        refreshStatus();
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

    // ================================================================ écran principal

    private void showMain() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(14), dp(18), dp(14), dp(40));
        sv.addView(l);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(getApplicationInfo().icon);
        head.addView(logo, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView h = text("SYLLAPRO ADMIN", 21, Color.WHITE, true);
        h.setPadding(dp(10), 0, 0, 0);
        head.addView(h, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button reload = button("⟳", LINE);
        reload.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadAll(); } });
        head.addView(reload);
        l.addView(head);
        status = text("", 13, MUT, false);
        l.addView(status, fill(6));

        // ---------- Applications
        LinearLayout ca = card(l, "📱 Applications");
        Button add = button("＋ Ajouter / mettre à jour un APK", ACC);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pick(PICK_APK, "*/*"); }
        });
        ca.addView(add, fill(10));
        ca.addView(text("Une nouvelle version s'ajoute aux précédentes : les box peuvent choisir parmi les 5 dernières (réglage « versionsMax » dans store/config.json). Touchez une application pour la renommer, changer sa photo, la masquer ou la supprimer.", 12, MUT, false), fill(6));
        appsList = new LinearLayout(this);
        appsList.setOrientation(LinearLayout.VERTICAL);
        ca.addView(appsList, fill(6));

        // ---------- Annonce / publicité
        LinearLayout cn = card(l, "📢 Annonce / Publicité");
        cn.addView(text("S'affiche en grand à l'ouverture de SYLLAPRO STORE (box et téléphone).", 12, MUT, false), fill(4));
        annSwitch = toggle(cn, "Afficher l'annonce");
        label(cn, "Titre");
        annTitle = input("Ex. : Promo de Noël", false);
        cn.addView(annTitle, fill(4));
        label(cn, "Texte");
        annText = input("Votre message…", true);
        cn.addView(annText, fill(4));
        label(cn, "Image (facultatif)");
        annPreview = new ImageView(this);
        annPreview.setAdjustViewBounds(true);
        annPreview.setMaxHeight(dp(220));
        annPreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cn.addView(annPreview, fill(4));
        LinearLayout imgRow = new LinearLayout(this);
        Button choose = button("Choisir une image", LINE);
        choose.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { pick(PICK_AD_IMAGE, "image/*"); } });
        imgRow.addView(choose, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button remove = button("Retirer", LINE);
        remove.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { annNewImage = null; annRemoveImage = true; annPreview.setImageDrawable(null); }
        });
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.leftMargin = dp(8);
        imgRow.addView(remove, rl);
        cn.addView(imgRow, fill(6));
        label(cn, "Bouton (facultatif) : texte et lien ou numéro WhatsApp");
        annButton = input("Ex. : Contactez-nous", false);
        cn.addView(annButton, fill(4));
        annLink = input("Ex. : 242069981616 ou https://…", false);
        annLink.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        cn.addView(annLink, fill(6));
        annAlways = new CheckBox(this);
        annAlways.setText("Afficher à chaque ouverture (sinon une seule fois par appareil)");
        annAlways.setTextColor(Color.WHITE);
        cn.addView(annAlways, fill(6));
        Button saveAnn = button("Publier l'annonce", ACC);
        saveAnn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveAnnonce(); } });
        cn.addView(saveAnn, fill(10));

        // ---------- Bandeau
        LinearLayout cb = card(l, "📜 Bandeau défilant");
        cb.addView(text("Texte qui défile en rouge en haut de SYLLAPRO STORE.", 12, MUT, false), fill(4));
        bannerSwitch = toggle(cb, "Afficher le bandeau");
        bannerText = input("Ex. : Abonnement 1 an à 15 000 F — appelez le 06 998 16 16", true);
        cb.addView(bannerText, fill(6));
        Button saveBanner = button("Enregistrer le bandeau", ACC);
        saveBanner.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveBanner(); } });
        cb.addView(saveBanner, fill(10));

        // ---------- Blocage
        LinearLayout ck = card(l, "🔒 Blocage temporaire");
        ck.addView(text("Quand c'est activé, SYLLAPRO STORE affiche seulement ce message et vos numéros sur toutes les box et téléphones. Les applications déjà installées continuent de marcher.", 12, MUT, false), fill(4));
        blockSwitch = toggle(ck, "Bloquer SYLLAPRO STORE");
        label(ck, "Titre");
        blockTitle = input("Application temporairement indisponible", false);
        ck.addView(blockTitle, fill(4));
        label(ck, "Message");
        blockMsg = input("Ex. : Maintenance jusqu'à 18 h. Merci de votre patience.", true);
        ck.addView(blockMsg, fill(4));
        Button saveBlock = button("Enregistrer le blocage", 0xFFB91C1C);
        saveBlock.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveBlock(); } });
        ck.addView(saveBlock, fill(10));

        // ---------- Textes
        LinearLayout ct = card(l, "✏️ Nom et numéros");
        label(ct, "Nom du store");
        storeName = input("SYLLAPRO STORE", false);
        ct.addView(storeName, fill(4));
        label(ct, "Numéro 1 (affiché) et son WhatsApp (avec indicatif, sans +)");
        phone1 = input("06 998 16 16", false);
        phone1.setInputType(InputType.TYPE_CLASS_PHONE);
        ct.addView(phone1, fill(4));
        wa1 = input("242069981616", false);
        wa1.setInputType(InputType.TYPE_CLASS_PHONE);
        ct.addView(wa1, fill(4));
        label(ct, "Numéro 2 (affiché) et son WhatsApp");
        phone2 = input("05 692 62 62", false);
        phone2.setInputType(InputType.TYPE_CLASS_PHONE);
        ct.addView(phone2, fill(4));
        wa2 = input("242056926262", false);
        wa2.setInputType(InputType.TYPE_CLASS_PHONE);
        ct.addView(wa2, fill(4));
        Button saveCfg = button("Enregistrer", ACC);
        saveCfg.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveConfig(); } });
        ct.addView(saveCfg, fill(10));

        // ---------- Divers
        LinearLayout cd = card(l, "⚙️ Divers");
        Button site = button("Ouvrir le site du store", LINE);
        site.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openInChrome(Gh.SITE); }
        });
        cd.addView(site, fill(10));
        Button pub = button("Forcer la publication", LINE);
        pub.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                task("Publication…", new Work() { @Override public void run() throws Exception { gh.publish(); } },
                        new Runnable() { @Override public void run() { published("Publication lancée"); } });
            }
        });
        cd.addView(pub, fill(8));
        Button out = button("Se déconnecter de cet appareil", LINE);
        out.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.edit().remove("token").apply();
                gh = null;
                showLogin();
            }
        });
        cd.addView(out, fill(8));

        setContentView(sv);
        loadAll();
    }

    // ================================================================ chargement

    private void loadAll() {
        task("Chargement…", new Work() {
            @Override public void run() throws Exception {
                Gh.FileData a = gh.getFile("store/annonces.json");
                annonces = a != null && a.bytes.length > 0 ? new JSONObject(a.text()) : new JSONObject();
                annoncesSha = a != null ? a.sha : null;
                Gh.FileData o = gh.getFile("store/apps.json");
                appsOverrides = o != null && o.bytes.length > 0 ? new JSONObject(o.text()) : new JSONObject();
                appsSha = o != null ? o.sha : null;
                Gh.FileData c = gh.getFile("store/config.json");
                config = c != null && c.bytes.length > 0 ? new JSONObject(c.text()) : new JSONObject();
                configSha = c != null ? c.sha : null;
                try {
                    JSONObject cat = new JSONObject(Gh.publicGet(Gh.SITE + "catalog.json?t=" + System.currentTimeMillis()));
                    catalogApps = cat.optJSONArray("apps");
                    if (catalogApps == null) catalogApps = new JSONArray();
                } catch (Exception e) {
                    catalogApps = new JSONArray();
                }
                assets = gh.appsRelease().optJSONArray("assets");
                if (assets == null) assets = new JSONArray();
            }
        }, new Runnable() { @Override public void run() { fillForm(); refreshStatus(); } });
    }

    private void refreshStatus() {
        bg.execute(new Runnable() {
            @Override public void run() {
                final String s = gh == null ? "" : gh.lastRun();
                main.post(new Runnable() { @Override public void run() { if (status != null) status.setText(s); } });
            }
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

    private void fillForm() {
        JSONObject b = sub(annonces, "blocage");
        blockSwitch.setChecked(b.optBoolean("actif"));
        blockTitle.setText(b.optString("titre"));
        blockMsg.setText(b.optString("message"));
        JSONObject a = sub(annonces, "annonce");
        annSwitch.setChecked(a.optBoolean("actif"));
        annTitle.setText(a.optString("titre"));
        annText.setText(a.optString("texte"));
        annButton.setText(a.optString("bouton"));
        annLink.setText(a.optString("lien"));
        annAlways.setChecked(a.optBoolean("toujours"));
        annNewImage = null;
        annRemoveImage = false;
        annPreview.setImageDrawable(null);
        final String img = a.optString("image");
        if (!img.isEmpty()) loadPreview(img.startsWith("http") ? img : Gh.SITE + img);
        JSONObject ba = sub(annonces, "bandeau");
        bannerSwitch.setChecked(ba.optBoolean("actif"));
        bannerText.setText(ba.optString("texte"));

        storeName.setText(config.optString("name", "SYLLAPRO STORE"));
        JSONArray cs = config.optJSONArray("contacts");
        EditText[][] f = {{phone1, wa1}, {phone2, wa2}};
        for (int i = 0; i < 2; i++) {
            JSONObject x = cs != null ? cs.optJSONObject(i) : null;
            f[i][0].setText(x != null ? x.optString("numero") : "");
            f[i][1].setText(x != null ? x.optString("whatsapp") : "");
        }
        renderApps();
    }

    private void loadPreview(final String url) {
        bg.execute(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    final Bitmap bm = BitmapFactory.decodeStream(c.getInputStream());
                    c.disconnect();
                    main.post(new Runnable() { @Override public void run() { if (bm != null && annNewImage == null) annPreview.setImageBitmap(bm); } });
                } catch (Exception ignored) { }
            }
        });
    }

    // ================================================================ liste des applications

    private void renderApps() {
        appsList.removeAllViews();
        List<String> shown = new ArrayList<>();
        for (int i = 0; i < catalogApps.length(); i++) {
            JSONObject a = catalogApps.optJSONObject(i);
            if (a == null) continue;
            shown.add(a.optString("package"));
            // toutes les versions gardées (une URL par ligne) : « Supprimer » les efface toutes
            StringBuilder urls = new StringBuilder(a.optString("url"));
            JSONArray vs = a.optJSONArray("versions");
            int nv = vs != null ? vs.length() : 1;
            for (int k = 0; vs != null && k < vs.length(); k++) {
                JSONObject v = vs.optJSONObject(k);
                if (v != null && !v.optString("url").isEmpty()) urls.append('\n').append(v.optString("url"));
            }
            appRow(a.optString("package"), a.optString("name"), "v" + a.optString("versionName") + " · " + (a.optLong("size") / 1048576) + " Mo"
                            + (nv > 1 ? " · " + nv + " versions" : ""),
                    a.optString("icon"), urls.toString(), false);
        }
        Iterator<String> it = appsOverrides.keys();
        while (it.hasNext()) {
            String pkg = it.next();
            JSONObject o = appsOverrides.optJSONObject(pkg);
            if (o != null && o.optBoolean("hidden") && !shown.contains(pkg))
                appRow(pkg, o.optString("name", pkg), "masquée", "", "", true);
        }
        if (appsList.getChildCount() == 0)
            appsList.addView(text("Aucune application pour le moment.", 14, MUT, false));
    }

    private void appRow(final String pkg, final String name, String sub, String icon, final String url, final boolean hidden) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(8), dp(8), dp(8), dp(8));
        r.setBackground(round(0xFF0E1427, 12));
        final ImageView iv = new ImageView(this);
        iv.setBackground(round(LINE, 10));
        r.addView(iv, new LinearLayout.LayoutParams(dp(44), dp(44)));
        if (!icon.isEmpty()) {
            final String u = icon;
            bg.execute(new Runnable() {
                @Override public void run() {
                    try {
                        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
                        final Bitmap bm = BitmapFactory.decodeStream(c.getInputStream());
                        c.disconnect();
                        main.post(new Runnable() { @Override public void run() { iv.setImageBitmap(bm); } });
                    } catch (Exception ignored) { }
                }
            });
        }
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(10), 0, 0, 0);
        tx.addView(text(name, 15, Color.WHITE, true));
        tx.addView(text(sub, 12, hidden ? 0xFFFBBF24 : MUT, false));
        r.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { appMenu(pkg, name, url, hidden); }
        });
        appsList.addView(r, fill(6));
    }

    private void appMenu(final String pkg, final String name, final String url, final boolean hidden) {
        String[] items = {"Renommer", "Changer la photo", hidden ? "Afficher sur les box" : "Masquer sur les box", "Supprimer du store"};
        new AlertDialog.Builder(this).setTitle(name).setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (w == 0) rename(pkg, name);
                else if (w == 1) { iconForPackage = pkg; pick(PICK_ICON, "image/*"); }
                else if (w == 2) setOverride(pkg, "hidden", !hidden, hidden ? name + " affichée" : name + " masquée");
                else confirmDelete(pkg, name, url);
            }
        }).show();
    }

    private void rename(final String pkg, String current) {
        final EditText e = new EditText(this);
        e.setText(current);
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("Nouveau nom").setView(e)
                .setPositiveButton("Enregistrer", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        setOverride(pkg, "name", e.getText().toString().trim(), "Nom enregistré");
                    }
                }).setNegativeButton("Annuler", null).show();
    }

    private void setOverride(final String pkg, final String key, final Object value, final String done) {
        task("Enregistrement…", new Work() {
            @Override public void run() throws Exception {
                JSONObject o = appsOverrides.optJSONObject(pkg);
                if (o == null) { o = new JSONObject(); appsOverrides.put(pkg, o); }
                if (value instanceof String && ((String) value).isEmpty()) o.remove(key); else o.put(key, value);
                appsSha = gh.putFile("store/apps.json", (appsOverrides.toString(2) + "\n").getBytes("UTF-8"), appsSha, "Admin : " + pkg);
            }
        }, new Runnable() { @Override public void run() { published(done); renderApps(); } });
    }

    private void confirmDelete(final String pkg, final String name, final String url) {
        new AlertDialog.Builder(this).setTitle("Supprimer " + name + " ?")
                .setMessage("Elle disparaît du store. Elle reste installée sur les box qui l'ont déjà.")
                .setPositiveButton("Supprimer", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        task("Suppression…", new Work() {
                            @Override public void run() throws Exception {
                                boolean found = false;
                                List<String> urls = new ArrayList<>();
                                if (url != null) for (String u : url.split("\n")) if (!u.trim().isEmpty()) urls.add(u.trim());
                                for (int i = 0; i < assets.length(); i++) {
                                    JSONObject a = assets.getJSONObject(i);
                                    if (urls.contains(a.optString("browser_download_url"))) {
                                        gh.deleteAsset(a.getLong("id"));
                                        found = true;
                                    }
                                }
                                if (!found) throw new Exception("Fichier introuvable : utilisez plutôt « Masquer ».");
                                gh.publish();
                            }
                        }, new Runnable() { @Override public void run() { published(name + " supprimée"); loadAll(); } });
                    }
                }).setNegativeButton("Annuler", null).show();
    }

    // ================================================================ choix de fichiers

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
        if (req == PICK_APK) uploadApk(u);
        else if (req == PICK_AD_IMAGE) {
            annNewImage = u;
            annRemoveImage = false;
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

    private void uploadApk(final Uri u) {
        final String[] ns = nameAndSize(u);
        final String name = ns[0];
        final long size = Long.parseLong(ns[1]);
        if (!name.toLowerCase().endsWith(".apk")) { toast("Choisissez un fichier .apk"); return; }
        if (size <= 0) { toast("Taille du fichier inconnue : choisissez-le depuis « Fichiers » ou « Téléchargements »"); return; }
        showProgress("Envoi de " + name + "…", true);
        bg.execute(new Runnable() {
            @Override public void run() {
                try {
                    JSONObject rel = gh.appsRelease();
                    String safe = System.currentTimeMillis() + "-" + name.replaceAll("[^A-Za-z0-9._-]+", "_");
                    InputStream in = getContentResolver().openInputStream(u);
                    gh.uploadAsset(rel, safe, in, size, new Gh.Progress() {
                        int last = -1;
                        @Override public void on(final long done, final long total) {
                            final int pct = (int) (done * 100 / Math.max(1, total));
                            if (pct == last) return;
                            last = pct;
                            main.post(new Runnable() {
                                @Override public void run() {
                                    progressBar.setProgress(pct);
                                    progressText.setText("Envoi de " + name + "… " + pct + " % (" + done / 1048576 + " / " + total / 1048576 + " Mo)");
                                }
                            });
                        }
                    });
                    gh.publish();
                    main.post(new Runnable() { @Override public void run() { hideProgress(); published(name + " envoyé"); loadAll(); } });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            hideProgress();
                            new AlertDialog.Builder(AdminActivity.this).setTitle("Erreur d'envoi")
                                    .setMessage(e.getMessage() == null ? e.toString() : e.getMessage())
                                    .setPositiveButton("OK", null).show();
                        }
                    });
                }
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

    private void uploadIcon(final String pkg, final Uri u) {
        task("Envoi de la photo…", new Work() {
            @Override public void run() throws Exception {
                byte[] data = encode(scaled(u, 512), true);
                String path = "store/icons/" + pkg + ".png";
                Gh.FileData old = gh.getFile(path);
                gh.putFile(path, data, old != null ? old.sha : null, "Admin : photo " + pkg);
            }
        }, new Runnable() { @Override public void run() { published("Photo enregistrée"); } });
    }

    // ================================================================ enregistrements

    private void saveAnnonces(final String msg, final Work prepare, final String done) {
        task("Enregistrement…", new Work() {
            @Override public void run() throws Exception {
                if (prepare != null) prepare.run();
                annoncesSha = gh.putFile("store/annonces.json", (annonces.toString(2) + "\n").getBytes("UTF-8"), annoncesSha, msg);
            }
        }, new Runnable() { @Override public void run() { published(done); } });
    }

    private void saveAnnonce() {
        final boolean on = annSwitch.isChecked();
        final String t = annTitle.getText().toString().trim(), x = annText.getText().toString().trim();
        if (on && t.isEmpty() && x.isEmpty() && annNewImage == null) { toast("Ajoutez un titre, un texte ou une image"); return; }
        saveAnnonces("Admin : annonce", new Work() {
            @Override public void run() throws Exception {
                JSONObject a = sub(annonces, "annonce");
                if (annNewImage != null) {
                    byte[] data = encode(scaled(annNewImage, 1280), false);
                    String file = "annonce-" + System.currentTimeMillis() + ".jpg";
                    gh.putFile("store/annonces/" + file, data, null, "Admin : image d'annonce");
                    a.put("image", "annonces/" + file);
                    annNewImage = null;
                } else if (annRemoveImage) {
                    a.put("image", "");
                }
                a.put("actif", on);
                a.put("titre", t);
                a.put("texte", x);
                a.put("bouton", annButton.getText().toString().trim());
                a.put("lien", annLink.getText().toString().trim());
                a.put("toujours", annAlways.isChecked());
                a.put("id", String.valueOf(System.currentTimeMillis())); // nouvelle annonce = réaffichée une fois
            }
        }, on ? "Annonce publiée" : "Annonce désactivée");
    }

    private void saveBanner() {
        final boolean on = bannerSwitch.isChecked();
        final String t = bannerText.getText().toString().trim().replace('\n', ' ');
        if (on && t.isEmpty()) { toast("Écrivez le texte du bandeau"); return; }
        saveAnnonces("Admin : bandeau", new Work() {
            @Override public void run() throws Exception {
                JSONObject b = sub(annonces, "bandeau");
                b.put("actif", on);
                b.put("texte", t);
            }
        }, on ? "Bandeau publié" : "Bandeau désactivé");
    }

    private void saveBlock() {
        final boolean on = blockSwitch.isChecked();
        Runnable go = new Runnable() {
            @Override public void run() {
                saveAnnonces("Admin : blocage", new Work() {
                    @Override public void run() throws Exception {
                        JSONObject b = sub(annonces, "blocage");
                        b.put("actif", on);
                        b.put("titre", blockTitle.getText().toString().trim());
                        b.put("message", blockMsg.getText().toString().trim());
                    }
                }, on ? "Store BLOQUÉ" : "Store débloqué");
            }
        };
        if (!on) { go.run(); return; }
        final Runnable confirmGo = go;
        new AlertDialog.Builder(this).setTitle("Bloquer SYLLAPRO STORE ?")
                .setMessage("Toutes les box et tous les téléphones verront seulement votre message jusqu'à ce que vous débloquiez.")
                .setPositiveButton("Bloquer", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { confirmGo.run(); }
                }).setNegativeButton("Annuler", null).show();
    }

    private void saveConfig() {
        final String n = storeName.getText().toString().trim();
        if (n.isEmpty()) { toast("Le nom ne peut pas être vide"); return; }
        task("Enregistrement…", new Work() {
            @Override public void run() throws Exception {
                config.put("name", n);
                JSONArray cs = new JSONArray();
                EditText[][] f = {{phone1, wa1}, {phone2, wa2}};
                for (EditText[] p : f) {
                    String num = p[0].getText().toString().trim();
                    if (num.isEmpty()) continue;
                    String wa = p[1].getText().toString().replaceAll("[^0-9]", "");
                    JSONObject x = new JSONObject();
                    x.put("numero", num);
                    x.put("whatsapp", wa);
                    cs.put(x);
                }
                config.put("contacts", cs);
                configSha = gh.putFile("store/config.json", (config.toString(2) + "\n").getBytes("UTF-8"), configSha, "Admin : nom et numéros");
            }
        }, new Runnable() { @Override public void run() { published("Nom et numéros enregistrés"); } });
    }
}
