package com.monstore.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements StoreManager.Listener {
    private static final int BG = 0xFF0B1020;
    private static final int CARD = 0xFF151B2E;
    private static final int ACCENT = 0xFF3B82F6;
    private static final int MUTED = 0xFF8B94AD;

    private StoreManager store;
    private TextView title, status, empty;
    private Button btnUpdateAll, btnRefresh, selfBanner;
    private GridView grid;
    private Adapter adapter;
    private AppItem pendingInstall;
    private AppItem.Version pendingVersion;
    // retour à une version plus ancienne : désinstallation puis installation
    private AppItem downgradeApp;
    private AppItem.Version downgradeVersion;
    private boolean pendingUpdateAll;
    private boolean promptedUpdates;
    private boolean promptedSelf;
    private AlertDialog dialog;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = StoreManager.get(this);
        buildUi();
        UpdateJob.schedule(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        store.refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        store.addListener(this);
        store.refreshInstalled();
        onStoreChanged();
        store.refreshIfOld();
        if (pendingInstall != null && store.canInstall()) {
            AppItem a = pendingInstall;
            AppItem.Version v = pendingVersion;
            pendingInstall = null;
            pendingVersion = null;
            store.enqueue(a, v);
        }
        if (downgradeApp != null) {
            AppItem a = store.find(downgradeApp.pkg); // le catalogue a pu être rechargé entre-temps
            if (a == null) a = downgradeApp;
            AppItem.Version v = downgradeVersion;
            downgradeApp = null;
            downgradeVersion = null;
            if (store.getInstalledVersion(a.pkg) < 0) install(a, v); // désinstallée : on installe la version choisie
            else Toast.makeText(this, "Désinstallation annulée : " + a.name + " reste en v" + a.versionNameInstalled(store), Toast.LENGTH_LONG).show();
        }
        if (pendingUpdateAll && store.canInstall()) {
            pendingUpdateAll = false;
            store.updateAll();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        store.removeListener(this);
    }

    // ------------------------------------------------------------------ interface

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private Drawable rounded(int color, int strokeColor, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(3), strokeColor);
        return g;
    }

    private Button makeButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(20), dp(10), dp(20), dp(10));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, rounded(lighten(color), Color.WHITE, 12));
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(lighten(color), 0, 12));
        s.addState(new int[]{}, rounded(color, 0, 12));
        b.setBackground(s);
        b.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        return b;
    }

    private static int lighten(int c) {
        int r = Math.min(255, Color.red(c) + 40), g = Math.min(255, Color.green(c) + 40), b = Math.min(255, Color.blue(c) + 40);
        return Color.rgb(r, g, b);
    }

    private TextView bannerView;
    private LinearLayout contactHolder;
    private LinearLayout blockOverlay;
    private LinearLayout mainRoot;
    private TextView blockTitleView, blockMsgView;
    private LinearLayout blockContacts;
    private Button blockRefresh;
    private String contactsKey = "";
    private boolean annShownThisSession;

    /** Contacts : ceux du serveur, sinon ceux de Config */
    private List<String[]> contacts() {
        List<String[]> l = new ArrayList<>();
        if (store.catalog != null && !store.catalog.contacts.isEmpty()) return store.catalog.contacts;
        for (int i = 0; i < Config.PHONES.length; i++) l.add(new String[]{Config.PHONES[i], Config.WHATSAPP[i]});
        return l;
    }

    /** true sur un téléphone ou une tablette tactile, false sur une box / TV */
    private boolean phone;

    private boolean detectPhone() {
        android.app.UiModeManager ui = (android.app.UiModeManager) getSystemService(UI_MODE_SERVICE);
        if (ui != null && ui.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION) return false;
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) return false;
        return getResources().getConfiguration().smallestScreenWidthDp < 600;
    }

    private void openWhatsApp(String number) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + number + "?text=" + Uri.encode("Bonjour SYLLAPRO STORE"))));
        } catch (Exception e) {
            Toast.makeText(this, "WhatsApp introuvable", Toast.LENGTH_SHORT).show();
        }
    }

    private void callNumber(String number) {
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:+" + number)));
        } catch (Exception ignored) {
        }
    }

    private View contactBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        if (!phone) {
            // Box / TV : numéros en texte, bien visibles
            TextView t = new TextView(this);
            t.setTextColor(0xFFE8ECF5);
            t.setTextSize(18);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            List<String> nums = new ArrayList<>();
            for (String[] c : contacts()) nums.add(c[0]);
            t.setText("📞 " + TextUtils.join("   ·   ", nums) + "   (appel / WhatsApp)");
            bar.addView(t);
            return bar;
        }
        // Téléphone : un bouton WhatsApp par numéro, appui long = appeler
        List<String[]> cs = contacts();
        for (int i = 0; i < cs.size(); i++) {
            final String wa = cs.get(i)[1].isEmpty() ? cs.get(i)[0].replaceAll("[^0-9]", "") : cs.get(i)[1];
            Button b = makeButton("WhatsApp " + cs.get(i)[0], 0xFF1DA851);
            b.setTextSize(13);
            b.setPadding(dp(10), dp(6), dp(10), dp(6));
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openWhatsApp(wa); }
            });
            b.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { callNumber(wa); return true; }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) lp.leftMargin = dp(8);
            bar.addView(b, lp);
        }
        return bar;
    }

    private View makeBanner() {
        bannerView = new TextView(this);
        bannerView.setTextColor(Color.WHITE);
        bannerView.setTextSize(phone ? 14 : 18);
        bannerView.setTypeface(Typeface.DEFAULT_BOLD);
        bannerView.setBackground(rounded(0xFFB91C1C, 0, 10));
        bannerView.setPadding(dp(12), dp(8), dp(12), dp(8));
        bannerView.setSingleLine(true);
        bannerView.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        bannerView.setMarqueeRepeatLimit(-1);
        bannerView.setHorizontallyScrolling(true);
        bannerView.setFocusable(false);
        bannerView.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(phone ? 8 : 12);
        bannerView.setLayoutParams(lp);
        return bannerView;
    }

    private View makeBlockOverlay() {
        blockOverlay = new LinearLayout(this);
        blockOverlay.setOrientation(LinearLayout.VERTICAL);
        blockOverlay.setGravity(Gravity.CENTER);
        blockOverlay.setBackgroundColor(0xF20B1020);
        blockOverlay.setPadding(dp(32), dp(32), dp(32), dp(32));
        blockOverlay.setClickable(true); // bloque les clics vers la liste
        blockOverlay.setVisibility(View.GONE);

        ImageView lock = new ImageView(this);
        lock.setImageResource(getApplicationInfo().icon);
        blockOverlay.addView(lock, new LinearLayout.LayoutParams(dp(72), dp(72)));

        blockTitleView = new TextView(this);
        blockTitleView.setTextColor(Color.WHITE);
        blockTitleView.setTextSize(phone ? 22 : 30);
        blockTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        blockTitleView.setGravity(Gravity.CENTER);
        blockTitleView.setPadding(0, dp(18), 0, dp(10));
        blockOverlay.addView(blockTitleView);

        blockMsgView = new TextView(this);
        blockMsgView.setTextColor(0xFFC7CDE0);
        blockMsgView.setTextSize(phone ? 16 : 20);
        blockMsgView.setGravity(Gravity.CENTER);
        blockMsgView.setPadding(0, 0, 0, dp(22));
        blockOverlay.addView(blockMsgView);

        blockContacts = new LinearLayout(this);
        blockContacts.setGravity(Gravity.CENTER);
        blockOverlay.addView(blockContacts, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        blockRefresh = makeButton("⟳  Réessayer", 0xFF263049);
        blockRefresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.refresh(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(22);
        blockOverlay.addView(blockRefresh, lp);
        return blockOverlay;
    }

    private void showAnnouncement(final Catalog c) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(6));
        if (!c.annImage.isEmpty()) {
            ImageView img = new ImageView(this);
            img.setAdjustViewBounds(true);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int maxH = (int) (getResources().getDisplayMetrics().heightPixels * (phone ? 0.45 : 0.55));
            img.setMaxHeight(maxH);
            IconLoader.load(this, c.annImage, img, 900);
            box.addView(img, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (!c.annText.isEmpty()) {
            TextView t = new TextView(this);
            t.setText(c.annText);
            t.setTextSize(phone ? 15 : 18);
            t.setPadding(0, dp(12), 0, 0);
            box.addView(t);
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setView(sv)
                .setNegativeButton("Fermer", null);
        if (!c.annTitle.isEmpty()) b.setTitle(c.annTitle);
        if (!c.annLink.isEmpty()) {
            b.setPositiveButton(c.annButton.isEmpty() ? "Voir" : c.annButton, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    String link = c.annLink.trim();
                    if (link.matches("^[0-9 +]{8,}$")) link = "https://wa.me/" + link.replaceAll("[^0-9]", "");
                    else if (!link.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")) link = "https://" + link;
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link))); } catch (Exception ignored) { }
                }
            });
        }
        dialog = b.show();
    }

    private void buildUi() {
        phone = detectPhone();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        if (phone) root.setPadding(dp(14), dp(14), dp(14), dp(6));
        else root.setPadding(dp(48), dp(24), dp(48), dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(getApplicationInfo().icon);
        int ls = phone ? 36 : 44;
        header.addView(logo, new LinearLayout.LayoutParams(dp(ls), dp(ls)));

        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(phone ? 20 : 26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(phone ? 10 : 14), 0, dp(phone ? 6 : 14), 0);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setText(getApplicationInfo().loadLabel(getPackageManager()));
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        status = new TextView(this);
        status.setTextColor(MUTED);
        status.setTextSize(phone ? 12 : 14);
        status.setPadding(0, 0, dp(phone ? 6 : 16), 0);
        header.addView(status);

        btnUpdateAll = makeButton("Tout mettre à jour", 0xFFB45309);
        btnUpdateAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { updateAll(); }
        });
        btnRefresh = makeButton(phone ? "⟳" : "⟳  Actualiser", 0xFF263049);
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.refresh(); }
        });

        if (phone) {
            btnRefresh.setTextSize(20);
            btnRefresh.setPadding(dp(14), dp(4), dp(14), dp(4));
            header.addView(btnRefresh);
            root.addView(header);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = dp(10);
            contactHolder = new LinearLayout(this);
            contactHolder.addView(contactBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(contactHolder, cl);
            root.addView(makeBanner());
            btnUpdateAll.setTextSize(14);
            LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ul.topMargin = dp(8);
            root.addView(btnUpdateAll, ul);
        } else {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(12);
            header.addView(btnUpdateAll, lp);
            header.addView(btnRefresh);
            root.addView(header);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = dp(8);
            cl.leftMargin = dp(58);
            contactHolder = new LinearLayout(this);
            contactHolder.addView(contactBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(contactHolder, cl);
            root.addView(makeBanner());
        }

        selfBanner = makeButton("", ACCENT);
        if (phone) selfBanner.setTextSize(14);
        selfBanner.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { installSelf(); }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = dp(phone ? 8 : 16);
        root.addView(selfBanner, bl);

        FrameLayout frame = new FrameLayout(this);
        grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(phone ? 100 : 170));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(phone ? 8 : 18));
        grid.setVerticalSpacing(dp(phone ? 8 : 18));
        grid.setPadding(0, dp(phone ? 12 : 20), 0, dp(phone ? 12 : 20));
        grid.setClipToPadding(false);
        grid.setSelector(phone ? new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT) : rounded(0xFF26355F, Color.WHITE, 18));
        grid.setDrawSelectorOnTop(false);
        grid.setCacheColorHint(Color.TRANSPARENT);
        adapter = new Adapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { onAppClick(adapter.get(pos)); }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                showOptions(adapter.get(pos));
                return true;
            }
        });
        frame.addView(grid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        empty = new TextView(this);
        empty.setTextColor(MUTED);
        empty.setTextSize(phone ? 16 : 20);
        empty.setGravity(Gravity.CENTER);
        frame.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        TextView hint = new TextView(this);
        hint.setTextColor(MUTED);
        hint.setTextSize(phone ? 11 : 13);
        hint.setGravity(phone ? Gravity.CENTER : Gravity.START);
        hint.setText(phone ? "Toucher : installer / ouvrir · Appui long : plus d'options (choix de version…)"
                : "OK : installer / ouvrir · Appui long sur OK : plus d'options (choix de version…)");
        root.addView(hint);

        mainRoot = root;
        FrameLayout outer = new FrameLayout(this);
        outer.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        outer.addView(makeBlockOverlay(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(outer);
        if (!phone) grid.requestFocus();
    }

    // ------------------------------------------------------------------ mises à jour de l'écran

    @Override
    public void onStoreChanged() {
        if (!TextUtils.isEmpty(store.storeName)) title.setText(store.storeName);
        int n = store.updatesCount();
        btnUpdateAll.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        btnUpdateAll.setText(n == 1 ? "Mettre à jour (1)" : "Tout mettre à jour (" + n + ")");

        if (store.loading) status.setText("Chargement…");
        else if (store.offline) status.setText("Hors ligne");
        else status.setText("");

        AppItem self = store.selfUpdate;
        if (self != null) {
            selfBanner.setVisibility(View.VISIBLE);
            if (self.state == AppItem.State.DOWNLOADING) selfBanner.setText("Téléchargement de la nouvelle version du Store… " + self.progress + "%");
            else if (self.state == AppItem.State.INSTALLING || self.state == AppItem.State.QUEUED) selfBanner.setText("Installation de la nouvelle version du Store…");
            else selfBanner.setText("★  Nouvelle version du Store disponible (v" + self.versionName + ") — appuyez pour l'installer");
        } else {
            selfBanner.setVisibility(View.GONE);
        }

        if (store.items.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            if (store.loading) empty.setText("Chargement des applications…");
            else if (store.loadError != null) empty.setText(store.loadError + "\n\nAppuyez sur « Actualiser » pour réessayer.");
            else empty.setText("Aucune application pour le moment.");
        } else {
            empty.setVisibility(View.GONE);
        }
        adapter.setItems(store.items);

        Catalog c = store.catalog;
        // bandeau défilant
        if (c != null && !c.banner.isEmpty()) {
            if (!c.banner.contentEquals(bannerView.getText())) bannerView.setText(c.banner + "          ");
            bannerView.setVisibility(View.VISIBLE);
            bannerView.setSelected(true);
        } else {
            bannerView.setVisibility(View.GONE);
        }
        // contacts envoyés par le serveur
        StringBuilder key = new StringBuilder();
        for (String[] x : contacts()) key.append(x[0]).append(x[1]);
        if (!key.toString().equals(contactsKey)) {
            contactsKey = key.toString();
            contactHolder.removeAllViews();
            contactHolder.addView(contactBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            blockContacts.removeAllViews();
            blockContacts.addView(contactBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        // blocage temporaire
        boolean blocked = c != null && c.blocked && (store.selfUpdate == null);
        if (blocked) {
            blockTitleView.setText(c.blockTitle.isEmpty() ? "Application temporairement indisponible" : c.blockTitle);
            blockMsgView.setText(c.blockMessage);
            if (blockOverlay.getVisibility() != View.VISIBLE) {
                blockOverlay.setVisibility(View.VISIBLE);
                mainRoot.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                if (dialog != null && dialog.isShowing()) dialog.dismiss();
                blockRefresh.requestFocus();
            }
            return;
        } else if (blockOverlay.getVisibility() == View.VISIBLE) {
            blockOverlay.setVisibility(View.GONE);
            mainRoot.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (!phone) grid.requestFocus();
        }

        if (!store.loading && store.loadError == null && !store.items.isEmpty()) maybePrompt();
    }

    @Override
    public void onStoreMessage(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    private void maybePrompt() {
        if (dialog != null && dialog.isShowing()) return;
        Catalog c = store.catalog;
        if (c != null && c.annActive && !c.offline && !annShownThisSession) {
            android.content.SharedPreferences p = getSharedPreferences("store", MODE_PRIVATE);
            if (c.annAlways || !c.annId.equals(p.getString("annSeen", ""))) {
                annShownThisSession = true;
                p.edit().putString("annSeen", c.annId).apply();
                showAnnouncement(c);
                return;
            }
        }
        if (store.selfUpdate != null && !store.selfUpdate.isBusy() && !promptedSelf) {
            promptedSelf = true;
            dialog = new AlertDialog.Builder(this)
                    .setTitle("Nouvelle version du Store")
                    .setMessage("La version " + store.selfUpdate.versionName + " est disponible. L'installer maintenant ?")
                    .setPositiveButton("Installer", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { installSelf(); }
                    })
                    .setNegativeButton("Plus tard", null)
                    .show();
            return;
        }
        int n = store.updatesCount();
        if (n > 0 && !promptedUpdates && !store.isWorking()) {
            promptedUpdates = true;
            StringBuilder sb = new StringBuilder();
            for (AppItem a : store.items) if (a.state == AppItem.State.UPDATE)
                sb.append("• ").append(a.name).append("  v").append(a.versionName).append("\n");
            dialog = new AlertDialog.Builder(this)
                    .setTitle(n == 1 ? "1 mise à jour disponible" : n + " mises à jour disponibles")
                    .setMessage(sb.toString().trim())
                    .setPositiveButton("Tout mettre à jour", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { updateAll(); }
                    })
                    .setNegativeButton("Plus tard", null)
                    .show();
        }
    }

    // ------------------------------------------------------------------ actions

    private void onAppClick(AppItem a) {
        if (a.isBusy()) {
            Toast.makeText(this, a.name + " : opération en cours…", Toast.LENGTH_SHORT).show();
            return;
        }
        if (a.state == AppItem.State.INSTALLED) launch(a);
        else install(a);
    }

    private void install(AppItem a) {
        install(a, null);
    }

    /** Installe une version précise (null = la plus récente) */
    private void install(AppItem a, AppItem.Version v) {
        if (!store.canInstall()) {
            pendingInstall = a;
            pendingVersion = v;
            askInstallPermission();
            return;
        }
        store.enqueue(a, v);
    }

    private void installSelf() {
        AppItem s = store.selfUpdate;
        if (s == null || s.isBusy()) return;
        install(s);
    }

    private void updateAll() {
        if (!store.canInstall()) {
            pendingUpdateAll = true;
            askInstallPermission();
            return;
        }
        store.updateAll();
    }

    private void launch(AppItem a) {
        PackageManager pm = getPackageManager();
        Intent i = null;
        if (Build.VERSION.SDK_INT >= 21) i = pm.getLeanbackLaunchIntentForPackage(a.pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(a.pkg);
        if (i == null) {
            Toast.makeText(this, "Impossible d'ouvrir " + a.name, Toast.LENGTH_SHORT).show();
            return;
        }
        try { startActivity(i); } catch (Exception e) {
            Toast.makeText(this, "Impossible d'ouvrir " + a.name, Toast.LENGTH_SHORT).show();
        }
    }

    private void uninstall(AppItem a) {
        try {
            Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Désinstallation impossible", Toast.LENGTH_SHORT).show();
        }
    }

    private void showOptions(final AppItem a) {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        if (a.isInstalled()) {
            labels.add("Ouvrir");
            actions.add(new Runnable() { @Override public void run() { launch(a); } });
            labels.add(a.hasUpdate() ? "Mettre à jour (v" + a.versionName + ")" : "Réinstaller");
            actions.add(new Runnable() { @Override public void run() { install(a); } });
            labels.add("Désinstaller");
            actions.add(new Runnable() { @Override public void run() { uninstall(a); } });
        } else {
            labels.add("Installer (v" + a.versionName + ")");
            actions.add(new Runnable() { @Override public void run() { install(a); } });
        }
        if (a.versions.size() > 1) {
            labels.add("Choisir une version… (" + a.versions.size() + " disponibles)");
            actions.add(new Runnable() { @Override public void run() { chooseVersion(a); } });
        }
        String sub = "Disponible : v" + a.versionName + " · " + (a.size / 1048576) + " Mo";
        if (a.isInstalled()) sub += "\nInstallée : v" + a.versionNameInstalled(store);
        new AlertDialog.Builder(this)
                .setTitle(a.name + "\n" + sub + (TextUtils.isEmpty(a.description) ? "" : "\n" + a.description))
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (a.isBusy()) return;
                        actions.get(which).run();
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------ choix de version

    private static String sizeText(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1048576) return Math.max(1, bytes / 1024) + " Ko";
        return String.format(java.util.Locale.FRANCE, "%.1f Mo", bytes / 1048576.0);
    }

    /** Liste des versions disponibles : l'utilisateur choisit celle à installer */
    private void chooseVersion(final AppItem a) {
        final List<AppItem.Version> vs = new ArrayList<>(a.versions);
        java.text.DateFormat df = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, java.util.Locale.FRANCE);
        String[] labels = new String[vs.size()];
        int checked = -1;
        for (int i = 0; i < vs.size(); i++) {
            AppItem.Version v = vs.get(i);
            StringBuilder t = new StringBuilder("Version ").append(v.versionName);
            String size = sizeText(v.size);
            if (!size.isEmpty()) t.append("  ·  ").append(size);
            if (v.updated > 0) t.append("  ·  ").append(df.format(new java.util.Date(v.updated * 1000L)));
            if (v.versionCode == a.versionCode) t.append("\n   ★ recommandée");
            else if (i == 0) t.append("\n   la plus récente");
            if (a.isInstalled() && v.versionCode == a.installedVersion) {
                t.append(i == 0 ? "  ·  ✔ installée" : "\n   ✔ installée");
                checked = i;
            }
            labels[i] = t.toString();
        }
        dialog = new AlertDialog.Builder(this)
                .setTitle(a.name + " — choisir une version")
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        AppItem.Version v = vs.get(which);
                        onVersionChosen(a, v, v.versionCode == a.versionCode);
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void onVersionChosen(final AppItem a, final AppItem.Version v, boolean latest) {
        if (a.isBusy()) {
            Toast.makeText(this, a.name + " : opération en cours…", Toast.LENGTH_SHORT).show();
            return;
        }
        final AppItem.Version target = latest ? null : v;
        if (!a.isInstalled() || v.versionCode > a.installedVersion) {
            install(a, target);
        } else if (v.versionCode == a.installedVersion) {
            dialog = new AlertDialog.Builder(this)
                    .setTitle(a.name + " v" + v.versionName)
                    .setMessage("Cette version est déjà installée. La réinstaller ?")
                    .setPositiveButton("Réinstaller", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { install(a, target); }
                    })
                    .setNegativeButton("Annuler", null)
                    .show();
        } else {
            // Android refuse d'installer une version plus ancienne par-dessus une plus récente
            dialog = new AlertDialog.Builder(this)
                    .setTitle("Revenir à la version " + v.versionName + " ?")
                    .setMessage("Pour installer une version plus ancienne, Android oblige à désinstaller d'abord la version "
                            + a.versionNameInstalled(store) + " installée.\n\n⚠ Les réglages et les données de " + a.name
                            + " (comptes, listes, favoris…) seront effacés.\n\nConfirmez la désinstallation dans l'écran suivant : "
                            + "la version " + v.versionName + " s'installera ensuite automatiquement.")
                    .setPositiveButton("Continuer", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            downgradeApp = a;
                            downgradeVersion = target;
                            uninstall(a);
                        }
                    })
                    .setNegativeButton("Annuler", null)
                    .show();
        }
    }

    private void askInstallPermission() {
        new AlertDialog.Builder(this)
                .setTitle("Autorisation nécessaire")
                .setMessage("Pour installer les applications, autorisez « " + getApplicationInfo().loadLabel(getPackageManager())
                        + " » à installer des applications inconnues.\n\nDans l'écran suivant, activez l'option puis revenez avec la touche Retour.")
                .setPositiveButton("Ouvrir les réglages", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { openInstallSettings(); }
                })
                .setNegativeButton("Annuler", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { pendingInstall = null; pendingVersion = null; pendingUpdateAll = false; }
                })
                .show();
    }

    private void openInstallSettings() {
        String[] actions = Build.VERSION.SDK_INT >= 26
                ? new String[]{Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS}
                : new String[]{Settings.ACTION_SECURITY_SETTINGS, Settings.ACTION_SETTINGS};
        for (String act : actions) {
            try {
                Intent i = new Intent(act);
                if (Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES.equals(act)) i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        Toast.makeText(this, "Ouvrez Paramètres > Sécurité > Sources inconnues", Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------------ grille

    private class Adapter extends BaseAdapter {
        private final List<AppItem> list = new ArrayList<>();

        void setItems(List<AppItem> items) {
            list.clear();
            list.addAll(items);
            notifyDataSetChanged();
        }

        AppItem get(int i) { return list.get(i); }

        @Override public int getCount() { return list.size(); }
        @Override public Object getItem(int i) { return list.get(i); }
        @Override public long getItemId(int i) { return list.get(i).pkg.hashCode(); }
        @Override public boolean hasStableIds() { return true; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                h = new Holder();
                LinearLayout card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setGravity(Gravity.CENTER_HORIZONTAL);
                if (phone) card.setPadding(dp(6), dp(10), dp(6), dp(8));
                else card.setPadding(dp(12), dp(16), dp(12), dp(14));
                card.setBackground(rounded(CARD, 0, 18));

                h.icon = new ImageView(MainActivity.this);
                h.icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int is = phone ? 56 : 84;
                card.addView(h.icon, new LinearLayout.LayoutParams(dp(is), dp(is)));

                h.name = new TextView(MainActivity.this);
                h.name.setTextColor(Color.WHITE);
                h.name.setTextSize(phone ? 13 : 16);
                h.name.setTypeface(Typeface.DEFAULT_BOLD);
                h.name.setGravity(Gravity.CENTER);
                h.name.setMaxLines(1);
                h.name.setEllipsize(TextUtils.TruncateAt.END);
                h.name.setPadding(0, dp(phone ? 6 : 10), 0, dp(2));
                card.addView(h.name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                h.status = new TextView(MainActivity.this);
                h.status.setTextSize(phone ? 11 : 13);
                h.status.setGravity(Gravity.CENTER);
                h.status.setMaxLines(2);
                h.status.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(h.status, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                h.bar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
                h.bar.setMax(100);
                if (Build.VERSION.SDK_INT >= 21) h.bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
                pl.topMargin = dp(6);
                card.addView(h.bar, pl);

                // marge pour laisser voir le cadre de sélection
                FrameLayout wrap = new FrameLayout(MainActivity.this);
                int wp = phone ? 0 : 5;
                wrap.setPadding(dp(wp), dp(wp), dp(wp), dp(wp));
                wrap.addView(card);
                wrap.setTag(h);
                convert = wrap;
            } else {
                h = (Holder) convert.getTag();
            }

            AppItem a = list.get(pos);
            h.name.setText(a.name);
            IconLoader.load(MainActivity.this, a.icon, h.icon);
            h.bar.setVisibility(View.INVISIBLE);
            switch (a.state) {
                case NOT_INSTALLED:
                    h.status.setText("Installer · v" + a.versionName);
                    h.status.setTextColor(0xFF60A5FA);
                    break;
                case UPDATE:
                    h.status.setText("Mise à jour → v" + a.versionName);
                    h.status.setTextColor(0xFFFBBF24);
                    break;
                case INSTALLED:
                    h.status.setText("Ouvrir · v" + a.versionName);
                    h.status.setTextColor(0xFF4ADE80);
                    break;
                case QUEUED:
                    h.status.setText("En attente…");
                    h.status.setTextColor(MUTED);
                    break;
                case DOWNLOADING:
                    h.status.setText("Téléchargement " + a.progress + "%");
                    h.status.setTextColor(0xFF60A5FA);
                    h.bar.setVisibility(View.VISIBLE);
                    h.bar.setProgress(a.progress);
                    break;
                case INSTALLING:
                    h.status.setText("Installation…");
                    h.status.setTextColor(0xFF60A5FA);
                    break;
                case ERROR:
                    h.status.setText("Erreur — réessayer");
                    h.status.setTextColor(0xFFF87171);
                    break;
            }
            return convert;
        }
    }

    private static class Holder {
        ImageView icon;
        TextView name, status;
        ProgressBar bar;
    }
}
