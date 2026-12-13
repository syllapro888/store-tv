# SYLLAPRO STORE

Magasin d'applications privé pour box Android, hébergé à 100 % sur GitHub (gratuit).

| Quoi | Adresse |
|---|---|
| **Page de téléchargement (clients)** | https://syllapro888.github.io/store-tv/ |
| **Lien direct de l'APK** | https://github.com/syllapro888/store-tv/releases/download/store/SyllaProStore.apk |
| **Admin (votre téléphone)** | https://syllapro888.github.io/store-tv/admin.html |
| **Fichiers APK des applications** | Releases → `apps` |

## Comment ça marche
- `android/` : code source de l'app Store pour les box. Chaque modification est compilée automatiquement (onglet **Actions**) et l'APK est publié dans la Release `store`.
- Les APK des applications sont stockés dans la Release `apps`. Le workflow **Publier le store** lit chaque APK (nom, version, icône), garde les **5 dernières versions** de chaque application (les plus anciennes sont supprimées), écrit `catalog.json` et met le site en ligne.
- Les box lisent `catalog.json` toutes les 6 h et à chaque ouverture du Store.

## Ajouter / mettre à jour une application
- **Depuis l'admin** : bouton « Ajouter ou mettre à jour un APK ».
- **Ou depuis GitHub** : Releases → `apps` → ✏ Edit → glissez l'APK → *Update release*.

Une nouvelle version d'une application existante devient la version proposée par défaut ; les versions précédentes restent disponibles.

## Choisir une version (sur la box)
Appui long sur une application → **« Choisir une version… »** : la liste affiche chaque version disponible (numéro, taille, date), avec la plus récente et celle qui est installée.
- Version plus récente ou application non installée : installation directe.
- Version plus ancienne que celle installée : Android oblige à désinstaller d'abord (les réglages de l'application sont effacés). Le Store demande confirmation, lance la désinstallation, puis installe la version choisie.

Nombre de versions gardées : `"versionsMax": 5` dans `store/config.json` (mettez `1` pour revenir à « seulement la dernière »). « Supprimer » dans l'admin efface toutes les versions de l'application.

## Renommer, ordonner, masquer
Depuis l'admin (« Modifier »), ou en éditant `store/apps.json` :
```json
{ "com.nathnetwork.xciptv": { "name": "XCIPTV", "order": 1, "hidden": false, "description": "" } }
```
Le nom du store se change dans `store/config.json`.

## Mettre à jour l'app Store elle-même
Dans `android/app/build.gradle`, augmentez `versionCode` (1 → 2 → 3…) et `versionName`, puis enregistrez (commit). GitHub compile et publie : toutes les box proposent la nouvelle version.

## Clé de signature
La clé est fabriquée automatiquement à chaque compilation à partir du secret `STORE_PASSWORD` (outil `outils/cle.py`) : le même secret donne toujours la même clé. Ne modifiez et ne supprimez jamais ce secret : sinon les box ne pourront plus mettre à jour le Store. Gardez-en une copie en lieu sûr. (Le secret `STORE_KEYSTORE` n'est plus utilisé.)

## SYLLAPRO ADMIN (application du téléphone de l'administrateur)
Lien : https://github.com/syllapro888/store-tv/releases/download/admin/SyllaProAdmin.apk

L'application fonctionne comme un **gestionnaire de fichiers** :

- **Accueil** : un dossier 📁 par application (avec sa photo), puis les dossiers des réglages (annonce, bandeau, blocage, nom et numéros, plus d'options). Bouton **＋ Ajouter un APK** en haut.
- **Dossier d'une application** : grande photo (toucher pour la **changer** ou remettre celle d'origine), boutons Renommer, Description, Position, Masquer, Supprimer, et la liste des **versions** comme des fichiers 📄.
- **Toucher une version** : la renommer (nom affiché sur les box), la mettre ⭐ **par défaut** (celle installée par un simple appui sur la box), copier son lien, la supprimer.
- Touche Retour ou ← : revenir à l'accueil. ⟳ : actualiser.

Un APK envoyé apparaît d'abord en ⏳ « en cours de rangement », puis se range tout seul dans le bon dossier après la publication (2 à 3 min).

Noms de versions et version par défaut : `"versionNames"` et `"defaultVersion"` dans `store/apps.json`. Tout est enregistré dans `store/annonces.json`, `store/apps.json`, `store/config.json` et `store/icons/`.
