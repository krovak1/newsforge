#!/usr/bin/env python3
"""NewsForge – české a slovenské zprávy na jednom místě.

  newsforge              otevře okno (nebo ukáže už otevřené)
  newsforge --hidden     spustí se do oznamovací oblasti
  newsforge --demo       ukázka se smyšlenými zprávami
  newsforge --zdroje     vyzkouší všechny vestavěné zdroje a vypíše výsledek
  newsforge --burza      načte skutečné kurzy a vypíše je
"""
import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from newsforge_app import config  # noqa: E402


def crash_log():
    """Chyby zapisuje do pady.log ve složce s daty. Bez vlastního excepthook by Qt po chybě v obsluze tlačítka ukončilo celý program."""
    import faulthandler
    import time
    import traceback
    try:
        p = os.path.join(config.data_dir(), "pady.log")
        f = open(p, "a" if os.path.exists(p) and os.path.getsize(p) < 200_000 else "w", encoding="utf-8", buffering=1)
    except OSError:
        return None
    f.write(f"--- {time.strftime('%Y-%m-%d %H:%M:%S')} NewsForge {config.VERSION}, Python {sys.version.split()[0]}, {sys.platform}\n")
    faulthandler.enable(f)

    def hook(t, e, tb):
        try:
            f.write("".join(traceback.format_exception(t, e, tb)))
        except (OSError, ValueError):
            pass
        if sys.stderr:
            sys.__excepthook__(t, e, tb)
    sys.excepthook = hook
    return f


def main():
    ap = argparse.ArgumentParser(prog="newsforge", description="NewsForge – české a slovenské zprávy")
    ap.add_argument("--hidden", action="store_true", help="spustit do oznamovací oblasti")
    ap.add_argument("--demo", action="store_true", help="ukázka se smyšlenými zprávami")
    ap.add_argument("--zdroje", action="store_true", help="vyzkoušet vestavěné zdroje")
    ap.add_argument("--burza", action="store_true", help="vypsat skutečné kurzy")
    ap.add_argument("--selftest", action="store_true", help=argparse.SUPPRESS)
    ap.add_argument("--version", action="version", version=config.VERSION)
    a = ap.parse_args()
    if a.demo or a.selftest:            # ukázka nesmí sáhnout na skutečná data
        import tempfile
        os.environ["NEWSFORGE_HOME"] = tempfile.mkdtemp(prefix="newsforge-")
    if a.zdroje:
        from newsforge_app import feeds, net
        net.setup_tls()
        return 1 if feeds.check() else 0
    if a.burza:
        from newsforge_app import market, net
        net.setup_tls()
        return market.check()
    log = crash_log()  # noqa: F841 – soubor musí zůstat otevřený
    from newsforge_app.ui import main as gui
    r = gui(a)
    for f in (sys.stdout, sys.stderr):
        if f:
            f.flush()
    # Všechno je uložené. Python by teď rušil okna v náhodném pořadí a Qt při tom občas spadne.
    os._exit(r)


if __name__ == "__main__":
    sys.exit(main())
