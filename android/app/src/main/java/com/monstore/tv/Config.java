package com.monstore.tv;

/**
 * ================================================================
 *  Adresse du site GitHub Pages du store (avec / à la fin)
 * ================================================================
 */
public final class Config {
    public static final String SERVER_URL = "https://syllapro888.github.io/store-tv/";

    public static final String CATALOG_URL = SERVER_URL + "catalog.json";

    /** Vérification automatique des mises à jour en arrière-plan (heures) */
    public static final int CHECK_INTERVAL_HOURS = 6;

    /** Numéros affichés en haut de l'application */
    public static final String[] PHONES = {"06 998 16 16", "05 692 62 62"};
    /** Mêmes numéros au format international pour WhatsApp (sans +) */
    public static final String[] WHATSAPP = {"242069981616", "242056926262"};

    private Config() {}
}
