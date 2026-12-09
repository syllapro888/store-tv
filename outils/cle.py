"""
Fabrique la clé de signature du Store à partir du secret STORE_PASSWORD.

La même phrase secrète donne TOUJOURS exactement la même clé et le même
certificat : les mises à jour du Store s'installent donc par-dessus
l'ancienne version sur les box. Aucun fichier de clé à garder ni à copier.

Usage : STORE_PASSWORD=... python3 cle.py <sortie.p12>
"""
import datetime
import hashlib
import hmac
import math
import os
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID


class Drbg:
    """Générateur pseudo-aléatoire déterministe (HMAC-SHA256 en mode compteur)."""

    def __init__(self, seed: bytes):
        self.key = hmac.new(b"sylla-pro-store-v1", seed, hashlib.sha256).digest()
        self.n = 0

    def bytes(self, k: int) -> bytes:
        out = b""
        while len(out) < k:
            self.n += 1
            out += hmac.new(self.key, self.n.to_bytes(8, "big"), hashlib.sha256).digest()
        return out[:k]

    def below(self, n: int) -> int:
        k = (n.bit_length() + 7) // 8 + 8
        return int.from_bytes(self.bytes(k), "big") % n


SMALL_PRIMES = [p for p in range(3, 2000) if all(p % d for d in range(2, int(p ** 0.5) + 1))]


def is_probable_prime(n: int, rng: Drbg) -> bool:
    if n < 2:
        return False
    for p in SMALL_PRIMES:
        if n % p == 0:
            return n == p
    d, s = n - 1, 0
    while d % 2 == 0:
        d //= 2
        s += 1
    for _ in range(64):
        a = 2 + rng.below(n - 3)
        x = pow(a, d, n)
        if x in (1, n - 1):
            continue
        for _ in range(s - 1):
            x = pow(x, 2, n)
            if x == n - 1:
                break
        else:
            return False
    return True


def gen_prime(bits: int, rng: Drbg, e: int) -> int:
    while True:
        c = int.from_bytes(rng.bytes(bits // 8), "big")
        c |= (1 << (bits - 1)) | (1 << (bits - 2)) | 1  # taille exacte, impair
        if math.gcd(c - 1, e) == 1 and is_probable_prime(c, rng):
            return c


def main():
    secret = os.environ.get("STORE_PASSWORD", "").strip()
    if len(secret) < 12:
        sys.exit("STORE_PASSWORD manquant ou trop court")
    out = sys.argv[1]

    rng = Drbg(secret.encode())
    e = 65537
    while True:
        p = gen_prime(1024, rng, e)
        q = gen_prime(1024, rng, e)
        if p != q and (p * q).bit_length() == 2048:
            break
    if p < q:
        p, q = q, p
    n = p * q
    d = pow(e, -1, (p - 1) * (q - 1))
    key = rsa.RSAPrivateNumbers(
        p=p, q=q, d=d,
        dmp1=d % (p - 1), dmq1=d % (q - 1), iqmp=pow(q, -1, p),
        public_numbers=rsa.RSAPublicNumbers(e, n),
    ).private_key()

    name = x509.Name([
        x509.NameAttribute(NameOID.COMMON_NAME, "Sylla Pro App Store"),
        x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Sylla Pro"),
        x509.NameAttribute(NameOID.COUNTRY_NAME, "CG"),
    ])
    cert = (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(key.public_key())
        .serial_number(int.from_bytes(hashlib.sha256(n.to_bytes(256, "big")).digest()[:8], "big"))
        .not_valid_before(datetime.datetime(2026, 1, 1, tzinfo=datetime.timezone.utc))
        .not_valid_after(datetime.datetime(2125, 12, 31, tzinfo=datetime.timezone.utc))
        .sign(key, hashes.SHA256())
    )
    der = cert.public_bytes(serialization.Encoding.DER)
    print("Empreinte du certificat :", hashlib.sha256(der).hexdigest()[:16])

    data = pkcs12.serialize_key_and_certificates(
        b"store", key, cert, None,
        serialization.BestAvailableEncryption(secret.encode()),
    )
    with open(out, "wb") as f:
        f.write(data)


if __name__ == "__main__":
    main()
