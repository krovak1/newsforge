"""HTTP: stahování kanálů s ETagem, obrázků a drobných údajů. Bez Qt."""
import gzip
import json
import ssl
import urllib.error
import urllib.request
import zlib

from .config import UA


def setup_tls():
    """Čerstvé Windows nemají některé kořenové certifikáty (OneDrive pak hlásí chybu), proto se přidají i přibalené."""
    try:
        import certifi
        ca, make = certifi.where(), ssl.create_default_context

        def context(*a, **kw):
            c = make(*a, **kw)
            c.load_verify_locations(ca)
            return c
        context()
        ssl._create_default_https_context = context
    except Exception:  # noqa: BLE001 – certifi není nainstalované, stačí systémové
        pass


class NotModified(Exception):
    pass


class HttpsOnly(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if not newurl.lower().startswith(("http://", "https://")):
            raise urllib.error.URLError("nepovolené přesměrování")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def _unzip(b, enc, limit):
    if enc == "gzip" or b[:2] == b"\x1f\x8b":
        d = zlib.decompressobj(31)
        out = d.decompress(b, limit + 1)
        if len(out) > limit:
            raise ValueError("Odpověď je příliš velká")
        return out
    return b


def fetch(url, timeout=15, limit=6_000_000, headers=None):
    """(bajty, hlavičky)"""
    if not url.lower().startswith(("http://", "https://")):
        raise ValueError("Nepodporovaná adresa")
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Encoding": "gzip", **(headers or {})})
    try:
        with urllib.request.build_opener(HttpsOnly).open(req, timeout=timeout) as r:
            b = r.read(limit + 1)
            if len(b) > limit:
                raise ValueError("Odpověď je příliš velká")
            return _unzip(b, r.headers.get("Content-Encoding", ""), limit), r.headers
    except urllib.error.HTTPError as e:
        if e.code == 304:
            raise NotModified from None
        raise
    except (EOFError, zlib.error, gzip.BadGzipFile) as e:
        raise ValueError("Poškozená odpověď") from e


def fetch_json(url, **kw):
    return json.loads(fetch(url, **kw)[0].decode("utf-8", "replace"))


def reason(e):
    """Chyba srozumitelně."""
    if isinstance(e, urllib.error.HTTPError):
        return {404: "adresa už neexistuje (404)", 403: "web přístup odmítl (403)", 429: "web hlásí moc dotazů (429)"}.get(e.code, f"web odpověděl chybou {e.code}")
    if isinstance(e, (TimeoutError,)) or "timed out" in str(e):
        return "web neodpovídá"
    if isinstance(e, (urllib.error.URLError, OSError)):
        return "nejde se připojit"
    return str(e) or type(e).__name__
