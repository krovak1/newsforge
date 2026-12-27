"""Verze, složky, místní nastavení a zápis souborů. Bez Qt."""
import json
import os
import platform
import secrets
import sys
import threading

VERSION = "1.1.0"
CHANNEL = ""            # u ostrého vydání nechat prázdné
APP = "NewsForge"
REPO = "krovak1/newsforge"
URL = f"https://github.com/{REPO}"
UA = f"NewsForge/{VERSION} (+{URL})"
CLOUD_DIR = "Databáze/newsforge"        # stejná složka na pCloudu i OneDrivu a na všech zařízeních
WIN = os.name == "nt"


def _portable():
    """Složka s daty vedle NewsForge-…-portable.exe."""
    if getattr(sys, "frozen", False) and "portable" in os.path.basename(sys.executable).lower():
        d = os.path.join(os.path.dirname(sys.executable), "NewsForge-data")
        try:
            os.makedirs(d, exist_ok=True)
            if os.access(d, os.W_OK):
                return d
        except OSError:
            pass
    return ""


def _dir(var, win, home):
    p = os.environ.get("NEWSFORGE_HOME") or _portable()
    if not p:
        p = os.path.join(os.environ.get("LOCALAPPDATA" if WIN else var) or os.path.expanduser(win if WIN else home), "NewsForge" if WIN else "newsforge")
    os.makedirs(p, exist_ok=True)
    return p


def data_dir(*sub):
    d = os.path.join(_dir("XDG_DATA_HOME", r"~\AppData\Local", "~/.local/share"), *sub)
    os.makedirs(d, exist_ok=True)
    return d


def cache_dir():
    d = os.path.join(_dir("XDG_CACHE_HOME", r"~\AppData\Local", "~/.cache"), "obrazky")
    os.makedirs(d, exist_ok=True)
    return d


def write(path, text, private=False):
    """Zápis přes dočasný soubor, aby pád uprostřed nezničil původní data."""
    tmp = f"{path}.{threading.get_ident()}.tmp"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600 if private else 0o644)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        f.write(text)
    os.replace(tmp, path)


def write_json(path, obj, private=False):
    write(path, json.dumps(obj, ensure_ascii=False, separators=(",", ":")), private)


def read_json(path, default=None):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


# Jen pro tenhle počítač. Všechno ostatní je ve společném stavu (state.py).
LOCAL = {"device": "", "geometry": [], "tray": False, "mini": False, "mini_pos": [], "cloud": "", "synced": 0, "seen_version": "", "welcome": True, "notified": []}
_lock = threading.RLock()
_cfg = None


def cfg():
    global _cfg
    with _lock:
        if _cfg is None:
            d = read_json(os.path.join(data_dir(), "nastaveni.json"), {})
            _cfg = {k: d[k] if isinstance(d, dict) and type(d.get(k)) is type(v) else json.loads(json.dumps(v)) for k, v in LOCAL.items()}
            if not _cfg["device"]:
                _cfg["device"] = secrets.token_hex(4)
                put("device", _cfg["device"])
        return _cfg


def get(k):
    return cfg()[k]


def put(k, v):
    with _lock:
        cfg()[k] = v
        write_json(os.path.join(data_dir(), "nastaveni.json"), cfg())


def device_name():
    return platform.node() or ("Windows" if WIN else "Linux")
