<?php
/**
 * Construit le catalogue (site/catalog.json + icônes) à partir des APK
 * téléchargés depuis les Releases GitHub.
 *
 * Usage : php catalogue.php <dossier_apks_apps> <assets_apps.json> <dossier_store> <assets_store.json> <dossier_sortie>
 * Garde les N dernières versions de chaque application (store/config.json → "versionsMax", 5 par défaut).
 * Écrit aussi dans <dossier_sortie>/a_supprimer.txt les id d'assets en trop (doublons, versions au-delà de N).
 */
require __DIR__ . '/ApkParser.php';

[$_, $appsDir, $appsJson, $storeDir, $storeJson, $out] = $argv + array_fill(0, 6, '');
$root = dirname(__DIR__);
$config = json_decode(@file_get_contents("$root/store/config.json"), true) ?: [];
$over = json_decode(@file_get_contents("$root/store/apps.json"), true) ?: [];
@mkdir("$out/icons", 0755, true);

function assets($file)
{
    $j = json_decode(@file_get_contents($file), true);
    $res = [];
    foreach (($j['assets'] ?? []) as $a) $res[$a['name']] = $a;
    return $res;
}

// Nombre de versions gardées par application (choix de version sur les box).
// Réglable dans store/config.json : "versionsMax": 5   (1 = seulement la dernière)
$maxVersions = max(1, (int)($config['versionsMax'] ?? 5));

$byPkg = [];      // version la plus récente de chaque application
$allByPkg = [];   // toutes les versions trouvées, par application
$toDelete = [];
foreach (assets($appsJson) as $name => $asset) {
    $path = "$appsDir/$name";
    if (!preg_match('/\.apk$/i', $name) || !is_file($path)) continue;
    try {
        $p = new ApkParser($path);
    } catch (Throwable $e) {
        fwrite(STDERR, "⚠ $name ignoré : {$e->getMessage()}\n");
        continue;
    }
    $info = [
        'package' => $p->package,
        'name' => $p->getLabel(),
        'versionCode' => $p->versionCode,
        'versionName' => ($p->versionName !== '' && $p->versionName[0] !== '@') ? $p->versionName : (string)$p->versionCode,
        'size' => (int)$asset['size'],
        'url' => $asset['browser_download_url'],
        'assetId' => $asset['id'],
        'file' => preg_replace('/^\d{9,}-/', '', pathinfo($name, PATHINFO_FILENAME)),
        'updated' => strtotime($asset['updated_at'] ?? 'now'),
        'icon' => '',
    ];
    $icon = $p->getIconData();
    $p->close();
    $pkg = $info['package'];
    $vc = $info['versionCode'];
    // même numéro de version envoyé deux fois : garder le fichier le plus récent
    if (isset($allByPkg[$pkg][$vc])) {
        $old = $allByPkg[$pkg][$vc];
        if ($old['updated'] >= $info['updated']) { $toDelete[] = $info['assetId']; continue; }
        $toDelete[] = $old['assetId'];
    }
    $allByPkg[$pkg][$vc] = $info;
    if (isset($byPkg[$pkg]) && $byPkg[$pkg]['versionCode'] > $vc) {
        echo "  · {$info['name']} ($pkg) v{$info['versionName']} (ancienne version)\n";
        continue;
    }
    if ($icon) {
        $iconName = preg_replace('/[^A-Za-z0-9._-]/', '_', $pkg) . '.png';
        file_put_contents("$out/icons/$iconName", $icon);
        $info['icon'] = 'icons/' . $iconName;
    }
    if (!$icon && isset($byPkg[$pkg])) $info['icon'] = $byPkg[$pkg]['icon'];
    $byPkg[$pkg] = $info;
    echo "✔ {$info['name']} ($pkg) v{$info['versionName']}\n";
}

// Garder les $maxVersions versions les plus récentes, supprimer les plus anciennes
$versionsByPkg = [];
foreach ($allByPkg as $pkg => $list) {
    krsort($list, SORT_NUMERIC);
    $kept = array_slice($list, 0, $maxVersions, true);
    foreach (array_slice($list, $maxVersions, null, true) as $old) {
        echo "  ✖ {$old['name']} v{$old['versionName']} : au-delà des $maxVersions versions gardées, supprimée\n";
        $toDelete[] = $old['assetId'];
    }
    $versionsByPkg[$pkg] = [];
    foreach ($kept as $v) {
        $versionsByPkg[$pkg][] = [
            'versionCode' => $v['versionCode'],
            'versionName' => $v['versionName'],
            'size' => $v['size'],
            'url' => $v['url'],
            'updated' => $v['updated'],
        ];
    }
}

// Photos personnalisées : store/icons/<nom de l'appli ou package>.png|jpg|webp
function slug($t)
{
    $t = function_exists('iconv') ? (iconv('UTF-8', 'ASCII//TRANSLIT//IGNORE', $t) ?: $t) : $t;
    return preg_replace('/[^a-z0-9]/', '', strtolower($t));
}
$custom = [];
foreach (glob("$root/store/icons/*.{png,PNG,jpg,JPG,jpeg,JPEG,webp,WEBP}", GLOB_BRACE) ?: [] as $f) {
    $custom[slug(pathinfo($f, PATHINFO_FILENAME))] = $f;
}
foreach ($byPkg as $pkg => &$a) {
    $o = $over[$pkg] ?? [];
    foreach ([$pkg, $o['name'] ?? '', $a['name'], $a['file']] as $k) {
        $k = slug($k);
        if ($k !== '' && isset($custom[$k])) {
            $ext = strtolower(pathinfo($custom[$k], PATHINFO_EXTENSION));
            $dest = 'icons/photo-' . preg_replace('/[^A-Za-z0-9._-]/', '_', $pkg) . '.' . $ext;
            copy($custom[$k], "$out/$dest");
            $a['icon'] = $dest;
            $a['iconVersion'] = substr(md5_file($custom[$k]), 0, 8);
            echo "  🖼 photo personnalisée pour {$a['name']} : " . basename($custom[$k]) . "\n";
            break;
        }
    }
}
unset($a);

$base = rtrim($config['site'] ?? '', '/') . '/';
$apps = [];
$i = 0;
foreach ($byPkg as $pkg => $a) {
    $o = $over[$pkg] ?? [];
    if (!empty($o['hidden'])) continue;
    $apps[] = [
        'package' => $pkg,
        'name' => ($o['name'] ?? '') !== '' ? $o['name'] : $a['name'],
        'description' => $o['description'] ?? '',
        'versionCode' => $a['versionCode'],
        'versionName' => $a['versionName'],
        'size' => $a['size'],
        'url' => $a['url'],
        'icon' => $a['icon'] ? $base . $a['icon'] . '?v=' . ($a['iconVersion'] ?? $a['versionCode']) : '',
        'updated' => $a['updated'],
        'order' => (int)($o['order'] ?? (1000 + $i++)),
        'detectedName' => $a['name'],
        // toutes les versions disponibles, de la plus récente à la plus ancienne
        'versions' => $versionsByPkg[$pkg] ?? [],
    ];
}
usort($apps, fn($x, $y) => ($x['order'] <=> $y['order']) ?: strcasecmp($x['name'], $y['name']));

$store = null;
foreach (assets($storeJson) as $name => $asset) {
    if ($name !== 'SyllaProStore.apk' && $name !== 'MonStoreTV.apk') continue;
    if (!preg_match('/\.apk$/i', $name) || !is_file("$storeDir/$name")) continue;
    $p = new ApkParser("$storeDir/$name");
    $store = [
        'package' => $p->package,
        'versionCode' => $p->versionCode,
        'versionName' => $p->versionName,
        'size' => (int)$asset['size'],
        'url' => $asset['browser_download_url'],
        'changelog' => $config['changelog'] ?? '',
    ];
    $p->close();
    echo "✔ Store v{$store['versionName']}\n";
}

// Annonces, bandeau défilant et blocage (store/annonces.json, images dans store/annonces/)
$ann = json_decode(@file_get_contents("$root/store/annonces.json"), true) ?: [];
$img = $ann['annonce']['image'] ?? '';
if ($img !== '' && !preg_match('#^https?://#', $img)) {
    $src = "$root/store/" . ltrim($img, '/');
    if (!is_file($src)) $src = "$root/store/annonces/" . basename($img);
    if (is_file($src)) {
        @mkdir("$out/annonces", 0755, true);
        copy($src, "$out/annonces/" . basename($src));
        $ann['annonce']['image'] = $base . 'annonces/' . rawurlencode(basename($src)) . '?v=' . substr(md5_file($src), 0, 8);
    } else {
        $ann['annonce']['image'] = '';
    }
}
if (!empty($ann['blocage']['actif'])) echo "⚠ Application BLOQUÉE\n";

$catalog = [
    'name' => $config['name'] ?? 'SYLLAPRO STORE',
    'contacts' => $config['contacts'] ?? [],
    'annonces' => (object)$ann,
    'updated' => time(),
    'store' => $store,
    'apps' => $apps,
];
file_put_contents("$out/catalog.json", json_encode($catalog, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE));
file_put_contents("$out/a_supprimer.txt", implode("\n", $toDelete));
echo count($apps) . " application(s) dans le catalogue\n";
