import os
import sys
import tempfile

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
os.environ["NEWSFORGE_HOME"] = tempfile.mkdtemp(prefix="nf-test-")
os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
for k in ("HTTPS_PROXY", "HTTP_PROXY", "https_proxy", "http_proxy"):        # zkoušky si vystačí s místními servery
    os.environ.pop(k, None)


def run(ns):
    for k, f in list(ns.items()):
        if k.startswith("test_") and callable(f):
            f()
            print("ok", k)
