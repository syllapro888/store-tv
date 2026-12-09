<?php
/**
 * Lecteur d'APK en PHP pur (aucune extension sauf ZipArchive).
 * Lit AndroidManifest.xml (binaire) et resources.arsc pour obtenir :
 * package, versionCode, versionName, nom de l'application et icône (PNG/WebP).
 */
class ApkParser
{
    const ATTR_LABEL = 0x01010001;
    const ATTR_ICON = 0x01010002;
    const ATTR_VERSION_CODE = 0x0101021b;
    const ATTR_VERSION_NAME = 0x0101021c;

    public $package = '';
    public $versionCode = 0;
    public $versionName = '';
    public $label = '';
    public $minSdk = 0;
    private $labelRef = 0;
    private $iconRef = 0;
    private $zip;
    private $arsc = null; // resId => [ [density, locale, type, value], ... ]

    public function __construct($path)
    {
        $this->zip = new ZipArchive();
        if ($this->zip->open($path) !== true) {
            throw new Exception("Fichier APK illisible (zip invalide)");
        }
        $manifest = $this->zip->getFromName('AndroidManifest.xml');
        if ($manifest === false) {
            throw new Exception("AndroidManifest.xml introuvable : ce n'est pas un APK");
        }
        $this->parseManifest($manifest);
        if ($this->package === '') {
            throw new Exception("Impossible de lire le nom de package");
        }
    }

    public function close()
    {
        if ($this->zip) { $this->zip->close(); $this->zip = null; }
    }

    // ---------- utilitaires binaires ----------
    private static function u16($d, $o) { return unpack('v', substr($d, $o, 2))[1]; }
    private static function u32($d, $o) { return unpack('V', substr($d, $o, 4))[1]; }

    private static function readStringPool($d, $start)
    {
        $stringCount = self::u32($d, $start + 8);
        $flags = self::u32($d, $start + 16);
        $stringsStart = self::u32($d, $start + 20);
        $utf8 = ($flags & 0x100) !== 0;
        $out = [];
        for ($i = 0; $i < $stringCount; $i++) {
            $off = $start + $stringsStart + self::u32($d, $start + 28 + $i * 4);
            if ($utf8) {
                $n = ord($d[$off]);
                $off += ($n & 0x80) ? 2 : 1;
                $len = ord($d[$off]);
                if ($len & 0x80) { $len = (($len & 0x7f) << 8) | ord($d[$off + 1]); $off += 2; } else { $off += 1; }
                $out[] = substr($d, $off, $len);
            } else {
                $len = self::u16($d, $off);
                if ($len & 0x8000) { $len = (($len & 0x7fff) << 16) | self::u16($d, $off + 2); $off += 4; } else { $off += 2; }
                $s = substr($d, $off, $len * 2);
                $out[] = function_exists('mb_convert_encoding') ? mb_convert_encoding($s, 'UTF-8', 'UTF-16LE') : iconv('UTF-16LE', 'UTF-8//IGNORE', $s);
            }
        }
        return $out;
    }

    // ---------- AndroidManifest.xml binaire ----------
    private function parseManifest($d)
    {
        $len = strlen($d);
        $pos = self::u16($d, 2); // taille de l'en-tête du fichier
        $strings = [];
        $resMap = [];
        $depth = 0;
        while ($pos + 8 <= $len) {
            $type = self::u16($d, $pos);
            $headerSize = self::u16($d, $pos + 2);
            $size = self::u32($d, $pos + 4);
            if ($size < 8) break;
            if ($type === 0x0001) {
                $strings = self::readStringPool($d, $pos);
            } elseif ($type === 0x0180) {
                $n = ($size - $headerSize) / 4;
                for ($i = 0; $i < $n; $i++) $resMap[$i] = self::u32($d, $pos + $headerSize + $i * 4);
            } elseif ($type === 0x0102) {
                $depth++;
                $name = $strings[self::u32($d, $pos + 20)] ?? '';
                $attrStart = self::u16($d, $pos + 24);
                $attrSize = self::u16($d, $pos + 26);
                $attrCount = self::u16($d, $pos + 28);
                $attrs = [];
                for ($i = 0; $i < $attrCount; $i++) {
                    $a = $pos + 16 + $attrStart + $i * $attrSize;
                    $nameIdx = self::u32($d, $a + 4);
                    $raw = self::u32($d, $a + 8);
                    $dataType = ord($d[$a + 15]);
                    $data = self::u32($d, $a + 16);
                    $attrName = $strings[$nameIdx] ?? '';
                    $resId = $resMap[$nameIdx] ?? 0;
                    if ($dataType === 0x03) {
                        $val = $strings[$raw === 0xFFFFFFFF ? $data : $raw] ?? '';
                    } else {
                        $val = $data;
                    }
                    $attrs[] = ['name' => $attrName, 'id' => $resId, 'type' => $dataType, 'value' => $val];
                }
                $this->handleElement($name, $attrs, $depth);
            } elseif ($type === 0x0103) {
                $depth--;
            }
            $pos += $size;
        }
    }

    private function handleElement($name, $attrs, $depth)
    {
        foreach ($attrs as $a) {
            $id = $a['id'];
            $n = $a['name'];
            if ($name === 'manifest') {
                if ($n === 'package' && $id === 0) $this->package = (string)$a['value'];
                if ($id === self::ATTR_VERSION_CODE || ($id === 0 && $n === 'versionCode')) $this->versionCode = (int)$a['value'];
                if ($id === self::ATTR_VERSION_NAME || ($id === 0 && $n === 'versionName')) {
                    $this->versionName = $a['type'] === 0x03 ? (string)$a['value'] : '';
                    if ($a['type'] === 0x01) $this->versionName = '@' . $a['value'];
                }
            } elseif ($name === 'uses-sdk') {
                if ($id === 0x0101020c) $this->minSdk = (int)$a['value'];
            } elseif ($name === 'application') {
                if ($id === self::ATTR_LABEL) {
                    if ($a['type'] === 0x01) $this->labelRef = $a['value'];
                    elseif ($a['type'] === 0x03) $this->label = (string)$a['value'];
                }
                if ($id === self::ATTR_ICON && $a['type'] === 0x01) $this->iconRef = $a['value'];
            }
        }
    }

    // ---------- resources.arsc ----------
    private function loadArsc()
    {
        if ($this->arsc !== null) return;
        $this->arsc = [];
        $d = $this->zip->getFromName('resources.arsc');
        if ($d === false) return;
        $len = strlen($d);
        $pos = self::u16($d, 2);
        $global = [];
        while ($pos + 8 <= $len) {
            $type = self::u16($d, $pos);
            $size = self::u32($d, $pos + 4);
            if ($size < 8) break;
            if ($type === 0x0001) $global = self::readStringPool($d, $pos);
            elseif ($type === 0x0200) $this->parsePackage($d, $pos, $size, $global);
            $pos += $size;
        }
    }

    private function parsePackage($d, $start, $size, $global)
    {
        $pkgId = self::u32($d, $start + 8);
        $headerSize = self::u16($d, $start + 2);
        $pos = $start + $headerSize;
        $end = $start + $size;
        while ($pos + 8 <= $end) {
            $type = self::u16($d, $pos);
            $hs = self::u16($d, $pos + 2);
            $sz = self::u32($d, $pos + 4);
            if ($sz < 8) break;
            if ($type === 0x0201) {
                $typeId = ord($d[$pos + 8]);
                $flags = ord($d[$pos + 9]);
                $entryCount = self::u32($d, $pos + 12);
                $entriesStart = self::u32($d, $pos + 16);
                $cfg = $pos + 20;
                $lang = rtrim(substr($d, $cfg + 8, 2), "\0");
                $density = self::u16($d, $cfg + 14);
                $sparse = ($flags & 0x01) !== 0;
                $off16 = ($flags & 0x02) !== 0;
                for ($i = 0; $i < $entryCount; $i++) {
                    if ($sparse) {
                        $idx = self::u16($d, $pos + $hs + $i * 4);
                        $eo = self::u16($d, $pos + $hs + $i * 4 + 2) * 4;
                    } elseif ($off16) {
                        $idx = $i;
                        $eo = self::u16($d, $pos + $hs + $i * 2);
                        if ($eo === 0xFFFF) continue;
                        $eo *= 4;
                    } else {
                        $idx = $i;
                        $eo = self::u32($d, $pos + $hs + $i * 4);
                        if ($eo === 0xFFFFFFFF) continue;
                    }
                    $e = $pos + $entriesStart + $eo;
                    if ($e + 8 > $end) continue;
                    $eSize = self::u16($d, $e);
                    $eFlags = self::u16($d, $e + 2);
                    if ($eFlags & 0x0008) { // entrée compacte
                        $dataType = ($eFlags >> 8) & 0xff;
                        $data = self::u32($d, $e + 4);
                    } else {
                        if ($eFlags & 0x0001) continue; // complexe (style, etc.)
                        $v = $e + $eSize;
                        $dataType = ord($d[$v + 3]);
                        $data = self::u32($d, $v + 4);
                    }
                    $resId = (($pkgId & 0xff) << 24) | ($typeId << 16) | $idx;
                    $value = $dataType === 0x03 ? ($global[$data] ?? '') : $data;
                    $this->arsc[$resId][] = [$density, $lang, $dataType, $value];
                }
            }
            $pos += $sz;
        }
    }

    private function resolve($resId, $depth = 0)
    {
        $this->loadArsc();
        if ($depth > 5 || !isset($this->arsc[$resId])) return [];
        $out = [];
        foreach ($this->arsc[$resId] as $v) {
            if ($v[2] === 0x01) {
                foreach ($this->resolve($v[3], $depth + 1) as $r) $out[] = $r;
            } else {
                $out[] = $v;
            }
        }
        return $out;
    }

    /** Nom affiché de l'application */
    public function getLabel()
    {
        if ($this->label !== '') return $this->label;
        if ($this->labelRef) {
            $best = '';
            foreach ($this->resolve($this->labelRef) as $v) {
                if ($v[2] !== 0x03) continue;
                if ($v[1] === '') return $v[3];
                if ($best === '' || $v[1] === 'en' || $v[1] === 'fr') $best = $v[3];
            }
            if ($best !== '') return $best;
        }
        return $this->package;
    }

    /** Contenu binaire de la meilleure icône bitmap, ou null */
    public function getIconData()
    {
        $candidates = [];
        if ($this->iconRef) {
            foreach ($this->resolve($this->iconRef) as $v) {
                if ($v[2] === 0x03 && preg_match('/\.(png|webp|jpg)$/i', $v[3])) {
                    $dens = $v[0];
                    if ($dens === 0xFFFF || $dens === 0xFFFE) $dens = 0;
                    $candidates[$v[3]] = $dens;
                }
            }
        }
        if (!$candidates) {
            // Secours : chercher un ic_launcher*.png dans le zip
            for ($i = 0; $i < $this->zip->numFiles; $i++) {
                $n = $this->zip->getNameIndex($i);
                if (preg_match('#^res/(mipmap|drawable)[^/]*/ic_launcher[^/]*\.(png|webp)$#i', $n) && strpos($n, 'foreground') === false && strpos($n, 'background') === false) {
                    $st = $this->zip->statIndex($i);
                    $candidates[$n] = $st['size'];
                }
            }
        }
        if (!$candidates) return null;
        arsort($candidates);
        foreach (array_keys($candidates) as $path) {
            $data = $this->zip->getFromName($path);
            if ($data !== false && strlen($data) > 100) return $data;
        }
        return null;
    }
}
