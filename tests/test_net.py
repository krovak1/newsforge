"""Kanály, cloud a synchronizace proti místnímu serveru."""
import json
import os
import tempfile
import threading
import time
import urllib.request

import common
import server

SRV = server.Server()
os.environ.update(NEWSFORGE_GRAPH=SRV.base + "/graph", NEWSFORGE_OD_AUTH=SRV.base + "/auth", NEWSFORGE_PC_SCHEME="http")
from newsforge_app import cloud, config, core, feeds, state, sync  # noqa: E402

HOST = f"127.0.0.1:{SRV.server_port}"


def rss(*items):
    return "<rss><channel><title>Zkušební web</title>" + "".join(
        f"<item><title>{t}</title><link>https://x.cz/{t.replace(' ', '-')}</link><pubDate>{time.strftime('%a, %d %b %Y %H:%M:%S GMT', time.gmtime())}</pubDate></item>" for t in items) + "</channel></rss>"


class Dev:
    """Jedno zařízení se svou složkou dat."""
    def __init__(self, name, kind="pc"):
        self.home = tempfile.mkdtemp(prefix=f"nf-{name}-")
        self.use()
        self.state = state.State(dev=(name + "0000")[:8])
        self.sync = sync.Sync(self.state)
        s = self.sync.services[kind]
        s._save({"token": "T", "host": HOST, "user": "u"} if kind == "pc" else {"refresh": "R", "user": "u"})

    def use(self):
        os.environ["NEWSFORGE_HOME"] = self.home
        config._cfg = None

    def run(self):
        self.use()
        return self.sync.run()


def test_synchronizace():
    for kind in ("pc", "od"):
        a, b = Dev("a" + kind, kind), Dev("b" + kind, kind)
        a.use()
        a.state.put("src:blesk", True)
        a.state.put("topic:Kometa Brno", True)
        assert a.run() == set()
        assert b.run() == {"src:blesk", "topic:Kometa Brno"}
        folder = config.CLOUD_DIR
        assert {f for f in SRV.files[kind]} == {f"{folder}/stav-{a.state.dev}.json", f"{folder}/stav-{b.state.dev}.json"}, SRV.files[kind].keys()
        time.sleep(.005)
        b.use()
        b.state.put("src:blesk", False)
        b.state.put("topic:Kometa Brno", None)
        b.run()
        assert a.run() == {"src:blesk", "topic:Kometa Brno"}
        assert a.state.get("src:blesk") is False and a.state.get("topic:Kometa Brno") is None
        b.run()
        a.run()
        SRV.log.clear()                         # nic se nezměnilo: jen výpis složky, nic se nestahuje ani nenahrává
        a.run()
        b.run()
        assert not [x for x in SRV.log if x[0] == "PUT" or "upload" in x[1] or x[1].startswith("/dl/")], SRV.log
        c = Dev("c" + kind, kind)               # čistá instalace: všechno se vrátí
        c.run()
        assert c.state.get("src:blesk") is False
        a.run()
        assert len(a.sync.devices()) == 2
        SRV.put(kind, f"{folder}/stav-vadny123.json", b"{nesmysl")
        a.run()
        assert not a.sync.error


def test_vyprselo():
    d = Dev("v", "od")
    d.sync.services["od"]._save({"refresh": "stary", "user": "u"})
    try:
        d.run()
        raise AssertionError
    except cloud.CloudError as e:
        assert e.code == 401 and "vypršelo" in str(e)
    d = Dev("w")
    d.sync.services["pc"]._save({"token": "X", "host": HOST, "user": "u"})
    try:
        d.run()
        raise AssertionError
    except cloud.CloudError as e:
        assert e.code == 401


def test_prihlaseni():
    Dev("p")
    od, seen = cloud.OneDrive(), {}

    def browser(url):
        q = dict(urllib.parse.parse_qsl(urllib.parse.urlsplit(url).query))
        seen.update(q)
        threading.Thread(target=lambda: urllib.request.urlopen(urllib.request.Request(q["redirect_uri"] + "/cb", data=f"code=K&state={q['state']}".encode()))).start()
    od.login(browser, threading.Event())
    assert od.logged() and od.user == "Zkouška" and seen["code_challenge_method"] == "S256" and "ReadWrite" in seen["scope"]
    if os.name != "nt":
        assert os.stat(od.file).st_mode & 0o077 == 0
    ev = threading.Event()
    ev.set()
    try:
        cloud.OneDrive().login(lambda u: None, ev)
        raise AssertionError
    except cloud.CloudError as e:
        assert str(e) == ""


def test_kanaly():
    Dev("k")
    st = state.State(dev="kkkkkkkk")
    f = feeds.Feeds(st)
    f.builtin = [{"id": "a", "name": "A", "lang": "cs", "group": "zpravy", "on": True, "feeds": [{"url": SRV.base + "/a.xml"}]},
                 {"id": "b", "name": "B", "lang": "sk", "group": "zpravy", "on": True, "feeds": [{"url": SRV.base + "/neni.xml"}]}]
    SRV.rss["/a.xml"] = (rss("První zpráva", "Druhá zpráva"), '"1"')
    assert f.refresh() == 2 and f.last
    assert f.error(f.builtin[1]) and not f.error(f.builtin[0])
    SRV.log.clear()
    assert f.refresh() == 0 and len(f.arts) == 2                # 304
    SRV.rss["/a.xml"] = (rss("Druhá zpráva", "Třetí zpráva"), '"2"')
    assert f.refresh() == 1 and len(f.arts) == 3
    g = feeds.Feeds(st)
    assert [a.id for a in g.arts] == [a.id for a in f.arts]     # po novém spuštění jsou zprávy hned
    st.put("mute:třetí", True)
    assert len(f.visible()) == 2
    st.put("src:a", False)
    assert not f.visible()
    # vlastní zdroj: z adresy webu se najde kanál
    SRV.rss["/web"] = ('<html><head><title>Můj blog</title><link rel="alternate" type="application/rss+xml" href="/a.xml"></head></html>', '"w"')
    assert feeds.discover(SRV.base + "/web") == (SRV.base + "/a.xml", "Můj blog")
    assert feeds.discover(SRV.base + "/a.xml")[1] == "Zkušební web"
    st.put("own:" + SRV.base + "/a.xml", {"name": "Moje", "cat": "tech", "lang": "sk"})
    s = f.sources()[-1]
    assert s["name"] == "Moje" and f.is_on(s) and s["id"] == "own-" + core.article_id(SRV.base + "/a.xml")
    f.refresh()
    assert f.visible() and all(a.lang == "sk" for a in f.visible())


def test_vypadek():
    d = Dev("x")
    d.state.put("src:q", True)
    SRV.fail = lambda m, p: True
    try:
        d.run()
        raise AssertionError
    except cloud.CloudError:
        assert d.sync.error
    finally:
        SRV.fail = None
    d.run()
    assert not d.sync.error and any(d.state.dev in f for f in SRV.files["pc"])


if __name__ == "__main__":
    common.run(globals())
    print(json.dumps({"dotazu": len(SRV.log)}))
