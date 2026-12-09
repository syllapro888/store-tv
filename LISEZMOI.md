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
- Les APK des applications sont stockés dans la Release `apps`. Le workflow **Publier le store** lit chaque APK (nom, version, icône), garde uniquement la version la plus récente de chaque application, écrit `catalog.json` et met le site en ligne.
- Les box lisent `catalog.json` toutes les 6 h et à chaque ouverture du Store.

## Ajouter / mettre à jour une application
- **Depuis l'admin** : bouton « Ajouter ou mettre à jour un APK ».
- **Ou depuis GitHub** : Releases → `apps` → ✏ Edit → glissez l'APK → *Update release*.

Une nouvelle version d'une application existante remplace automatiquement l'ancienne.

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

Depuis le téléphone, sans passer par GitHub :
- ajouter / mettre à jour / supprimer un APK, renommer, masquer, changer la photo ;
- **annonce / publicité** (titre, texte, image, bouton) affichée à l'ouverture du Store ;
- **bandeau défilant** en haut du Store ;
- **blocage temporaire** du Store (message + numéros) ;
- nom du store et numéros.

Tout est enregistré dans `store/annonces.json`, `store/apps.json`, `store/config.json` et `store/icons/`.
