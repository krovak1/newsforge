"""Synchronizace stavu mezi zařízeními přes OneDrive nebo pCloud. Bez Qt."""
import json
import os
import threading
import time

from . import cloud, config, state as st

OFF = "off"


class Sync:
    def __init__(self, state):
        self.state = state
        self.services = {s.id: s for s in (cloud.PCloud(), cloud.OneDrive())}
        self.dir = config.data_dir("ostatni")
        self.lock = threading.Lock()
        self.last, self.error, self.offline = 0.0, "", False

    def target(self):
        """Výchozí cloud: zvolený, jinak ten připojený; pCloud má přednost, stejně jako v AudioForge."""
        c = config.get("cloud")
        if c == OFF:
            return None
        s = self.services.get(c)
        return s if s and s.logged() else next((x for x in self.services.values() if x.logged()), None)

    def due(self, wait):
        return self.target() is not None and time.monotonic() - self.last > wait

    def _index(self):
        return config.read_json(os.path.join(self.dir, "verze.json"), {}) or {}

    def forget(self):
        """Jiný cloud: cizí soubory ze starého se zahodí a vlastní se nahraje znovu."""
        for f in os.listdir(self.dir):
            os.remove(os.path.join(self.dir, f))
        self.state.dirty = True

    def run(self):
        """Stáhne změny ostatních a nahraje vlastní. Vrací změněné klíče. Volat z pracovního vlákna."""
        svc = self.target()
        if svc is None or not self.lock.acquire(blocking=False):
            return set()
        try:
            self.last = time.monotonic()
            idx = self._index()
            if idx.get("cloud") != svc.id + ":" + svc.user:
                self.forget()
                idx = {"cloud": svc.id + ":" + svc.user, "v": {}}
            own = f"stav-{self.state.dev}.json"
            there = svc.list()
            seen = idx["v"]
            for n in [n for n in seen if n not in there]:
                seen.pop(n)
                if n != own and os.path.exists(os.path.join(self.dir, n)):
                    os.remove(os.path.join(self.dir, n))
            for n, tag in there.items():
                if n == own or not st.NAME.fullmatch(n) or tag and seen.get(n) == tag:
                    continue
                b = svc.read(n)
                try:
                    d = json.loads(b.decode("utf-8"))
                    st.parse(d)
                except (ValueError, AttributeError):
                    continue            # poškozený soubor jiného zařízení ostatní nezdrží
                config.write_json(os.path.join(self.dir, n), d)
                seen[n] = tag
            diff = self.state.take([st.parse(d) for d in self.others()])
            # vlastní soubor obsahuje i převzaté změny: když jiné zařízení skončí, nic se neztratí
            text = json.dumps(self.state.file(), ensure_ascii=False, separators=(",", ":"), sort_keys=True).encode()
            mark = st.hash_of(text)
            if own not in there or idx.get("sent") != mark:
                self.state.dirty = False
                svc.write(own, text)
                idx["sent"] = mark
            config.write_json(os.path.join(self.dir, "verze.json"), idx)
            self.error = ""
            config.put("synced", int(time.time()))
            return diff
        except cloud.CloudError as e:
            self.error = str(e)
            raise
        finally:
            self.lock.release()

    def others(self):
        out = []
        for f in sorted(os.listdir(self.dir)):
            if st.NAME.fullmatch(f):
                d = config.read_json(os.path.join(self.dir, f))
                if isinstance(d, dict):
                    out.append(d)
        return out

    def devices(self):
        """[(jméno, mobil?, čas poslední změny v s)]"""
        return sorted(((str(d.get("device") or "?"), d.get("type") == "android", int(d.get("ts") or 0) // 1000) for d in self.others()), key=lambda x: -x[2])
