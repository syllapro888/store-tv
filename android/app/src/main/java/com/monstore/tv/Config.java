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

    private Config() {}
}
