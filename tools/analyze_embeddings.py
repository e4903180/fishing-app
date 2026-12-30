#!/usr/bin/env python3
"""Compare prompts, crops, candidate lists and priors on saved BioCLIP 2 embeddings.

  analyze_embeddings.py --data DIR --emb DIR              explore on the tune split only
  analyze_embeddings.py --data DIR --emb DIR --final      score BASELINE and CHOSEN on the test split

The test split is only read with --final, so settings are never picked on the photos they are scored on.
"""
import argparse
import csv
import glob
import os
from collections import Counter, defaultdict

import numpy as np

BASELINE = dict(list="licensed", prompts=("sci",), views=("center",), prior=0.0)
CHOSEN = BASELINE  # set from the tune results; see docs/benchmarks/


def read_csv(path):
    with open(path, encoding="utf-8") as f:
        return list(csv.DictReader(f))


def unit(x):
    return x / np.linalg.norm(x, axis=-1, keepdims=True)


class Study:
    def __init__(self, data, emb, split, ref=None):
        self.cands = read_csv(os.path.join(data, "candidates.csv"))
        t = np.load(os.path.join(emb, "text.npz"))
        assert [c["scientific_name"] for c in self.cands] == list(t["names"])
        self.text = {k: t[k].astype(np.float32) for k in t.files if k not in ("names", "logit_scale")}
        self.scale = float(t["logit_scale"])
        parts = [np.load(p) for p in sorted(glob.glob(os.path.join(emb, "image-*.npz")))]
        idx = {p: f for part in parts for p, f in zip(part["photos"], part["feats"])}
        self.views = list(parts[0]["views"])
        self.rows = [r for r in read_csv(os.path.join(data, "manifest.csv")) if r["split"] == split and r["photo"] in idx]
        self.img = np.stack([idx[r["photo"]] for r in self.rows]).astype(np.float32)
        self.name = np.array([c["scientific_name"] for c in self.cands])
        self.pos = {n: i for i, n in enumerate(self.name)}
        self.truth = np.array([self.pos[r["species"]] for r in self.rows])
        col = lambda k: np.array([int(c[k]) for c in self.cands])  # noqa: E731
        self.proto = self.has_ref = None
        if ref:
            n = np.load(os.path.join(ref, "names.npz"))
            assert list(n["names"]) == list(self.name)
            self.text.update({k: n[k].astype(np.float32) for k in ("gbif", "gbif_com")})
            self._load_reference(ref)
        self.obs = col("observations") + col("observations_taiwan")
        self.lists = {
            "licensed": col("observations_licensed") > 0,
            "north": col("observations") > 0,
            "taiwan": (col("observations") > 0) | (col("observations_taiwan") > 0),
            "taiwan+angler": np.ones(len(self.cands), bool),
        }

    def _load_reference(self, ref):
        """Mean image embedding per species (views averaged), centred so 0 means "looks average"."""
        meta = {r["photo"]: r for r in read_csv(os.path.join(ref, "reference.csv"))}
        scored = {r["photo"] for r in self.rows}
        by = defaultdict(list)
        for path in sorted(glob.glob(os.path.join(ref, "ref-*.npz"))):
            part = np.load(path)
            for p, f in zip(part["photos"], part["feats"].astype(np.float32)):
                assert p not in scored, "a scored photo is also a reference photo"
                if p in meta:
                    by[meta[p]["species"]].append((unit(f.mean(0)), meta[p].get("license") != "cc-by-nc"))
        self.ref_photos = {self.pos[k]: np.stack([f for f, _ in v]) for k, v in by.items()}
        self.ref_open = {self.pos[k]: np.stack([f for f, ok in v if ok]) for k, v in by.items() if any(ok for _, ok in v)}
        self.has_ref = np.zeros(len(self.name), bool)
        self.has_ref[list(self.ref_photos)] = True
        self._proto = {}

    def prototypes(self, shots, open_only=False):
        key = (shots, open_only)
        if key not in self._proto:
            m = np.zeros((len(self.name), self.img.shape[-1]), np.float32)
            photos = self.ref_open if open_only else self.ref_photos
            for i, v in photos.items():
                m[i] = unit(v[:shots].mean(0))
            m[list(photos)] -= m[list(photos)].mean(0)
            self._proto[key] = m
        return self._proto[key]

    def classifier(self, cfg):
        """weights, bias, scale: scores = scale * image @ weights.T + bias. The backend uses the same form."""
        w = unit(np.mean([self.text[p] for p in cfg["prompts"]], axis=0))
        if cfg.get("ref"):  # species without reference photos get 0 = no evidence either way
            w = w + cfg["ref"] * self.prototypes(cfg.get("shots", 99), cfg.get("open_only", False))
        if cfg.get("steps"):
            w = self.finetune(w, cfg["steps"], cfg["keep"])
        return w, cfg["prior"] * np.log(self.obs + 1.0), cfg.get("temp", 1.0) * self.scale

    def finetune(self, w0, steps, keep, lr=1e-3):
        """Adam on the reference photos only, starting from w0; `keep` pulls the weights back towards w0."""
        key = (hash(w0.tobytes()), steps, keep)
        if key in self._proto:
            return self._proto[key]
        x = np.concatenate(list(self.ref_photos.values()))
        y = np.concatenate([np.full(len(v), i) for i, v in self.ref_photos.items()])
        w, m, u = w0.copy(), np.zeros_like(w0), np.zeros_like(w0)
        for t in range(1, steps + 1):
            p = softmax(self.scale * x @ w.T)
            p[np.arange(len(y)), y] -= 1
            g = (self.scale * p.T @ x / len(y) + keep * (w - w0)).astype(np.float32)
            m, u = .9 * m + .1 * g, .999 * u + .001 * g * g
            w = w - lr * (m / (1 - .9 ** t)) / (np.sqrt(u / (1 - .999 ** t)) + 1e-8)
        self._proto[key] = w
        return w

    def logits(self, cfg):
        w, bias, scale = self.classifier(cfg)
        v = unit(np.mean([self.img[:, self.views.index(v)] for v in cfg["views"]], axis=0))
        s = scale * v @ w.T + bias
        s[:, ~self.lists[cfg["list"]]] = -np.inf
        return s

    def ranks(self, cfg):
        s = self.logits(cfg)
        own = s[np.arange(len(s)), self.truth][:, None]
        r = (s > own).sum(1)
        r[~np.isfinite(own[:, 0])] = 9999
        return r


def boot(delta, n=4000):
    rng = np.random.default_rng(0)
    m = delta[rng.integers(0, len(delta), (n, len(delta)))].mean(1)
    return np.percentile(m, [2.5, 97.5]) * 100


def show(tag, r, base=None):
    s = f"{tag:<58} top1 {100 * (r < 1).mean():5.1f}  top3 {100 * (r < 3).mean():5.1f}  top5 {100 * (r < 5).mean():5.1f}"
    if base is not None:
        a, b = boot((r < 1).astype(float) - (base < 1)), boot((r < 3).astype(float) - (base < 3))
        s += f"  d1 [{a[0]:+.1f},{a[1]:+.1f}] d3 [{b[0]:+.1f},{b[1]:+.1f}]"
    print(s)


def softmax(s):
    e = np.exp(s - s.max(1, keepdims=True))
    return e / e.sum(1, keepdims=True)


def strata(st, r):
    for key in ("region", "dead"):
        g = defaultdict(list)
        for row, x in zip(st.rows, r):
            g[row[key]].append(x)
        for k, v in sorted(g.items()):
            show(f"  {key}={k} (n={len(v)})", np.array(v))


def errors(st, cfg, limit=60):
    s, r = st.logits(cfg), st.ranks(cfg)
    top = s.argmax(1)
    wrong = np.flatnonzero(r > 0)
    genus = np.array([c["genus"] for c in st.cands])
    fam = np.array([c["family"] for c in st.cands])
    kinds = Counter("not in list" if r[i] == 9999 else "same genus" if genus[top[i]] == genus[st.truth[i]] else
                    "same family" if fam[top[i]] == fam[st.truth[i]] else "other family" for i in wrong)
    print("error kinds:", dict(kinds))
    pairs = Counter((st.name[st.truth[i]], st.name[top[i]]) for i in wrong)
    for (a, b), n in pairs.most_common(limit):
        print(f"  {n}x {a} -> {b}")
    per = defaultdict(list)
    for t, x in zip(st.truth, r):
        per[t].append(x < 1)
    print("per species top1:", "; ".join(f"{st.name[t]} {sum(v)}/{len(v)}" for t, v in sorted(per.items(), key=lambda kv: np.mean(kv[1]))))


def confidence(st, cfg):
    p = softmax(st.logits(cfg))
    order = np.sort(p, axis=1)
    top, lead, ok = order[:, -1], order[:, -1] / order[:, -2], st.ranks(cfg) < 1
    for label, x, grid in (("probability", top, (.3, .4, .5, .6, .7, .8, .9, .95)), ("lead ratio", lead, (1.3, 2, 3, 5, 10, 20, 50))):
        for g in grid:
            m = x >= g
            print(f"  confident if {label} >= {g:<5}: answers {100 * m.mean():5.1f}% of photos, right {100 * ok[m].mean() if m.any() else 0:5.1f}%")


def explore_reference(st):
    """Second round: list, prompts and crops are fixed from the first round."""
    cfg = dict(list="taiwan+angler", prompts=("sci", "sci_com"), views=("center", "squash"), prior=0.5)
    print(f"reference photos: {sum(map(len, st.ref_photos.values()))} of {int(st.has_ref.sum())} species; covers {100 * st.has_ref[st.truth].mean():.0f}% of photos")
    show("BASELINE", st.ranks(BASELINE))
    ref = st.ranks(cfg)
    show("round 1 best", ref)
    print("\n== GBIF names")
    for k in [("gbif",), ("gbif_com",), ("gbif", "gbif_com"), ("sci", "sci_com", "gbif", "gbif_com"), ("sci", "gbif")]:
        show("+".join(k), st.ranks({**cfg, "prompts": k}), ref)
    print("\n== reference photos: weight x prior")
    grid = []
    for k in [("sci", "sci_com"), ("gbif", "gbif_com"), ("sci", "sci_com", "gbif", "gbif_com")]:
        for w in (.25, .5, .75, 1, 1.5, 2, 3):
            for a in (0, .25, .5, 1):
                c = {**cfg, "prompts": k, "ref": w, "prior": a}
                r = st.ranks(c)
                grid.append(((r < 1).mean() + (r < 3).mean(), c, r))
                if a == .5:
                    show(f"{'+'.join(k)[:24]} ref={w} prior={a}", r, ref)
    grid.sort(key=lambda g: -g[0])
    print("\n== best 15")
    for _, c, r in grid[:15]:
        show(f"{'+'.join(c['prompts'])[:24]} ref={c['ref']} prior={c['prior']}", r, ref)
    best = grid[0][1]
    print("\n== fine-tuning the weights on the reference photos")
    tuned = []
    for keep in (0, .1, 1):
        for steps in (5, 10, 20, 40, 80):
            for a in (0, .25, .5):
                c = {**best, "steps": steps, "keep": keep, "prior": a}
                r = st.ranks(c)
                tuned.append(((r < 1).mean() + (r < 3).mean(), c, r))
                if a == .25:
                    show(f"keep={keep} steps={steps} prior={a}", r, ref)
    tuned.sort(key=lambda g: -g[0])
    for _, c, r in tuned[:5]:
        show(f"best: keep={c['keep']} steps={c['steps']} prior={c['prior']}", r, ref)
    if tuned[0][0] > grid[0][0]:
        best, grid = tuned[0][1], tuned
    print("\n== photos per species, best config")
    for n in (1, 2, 3, 5, 8, 99):
        show(f"shots={n}", st.ranks({**best, "shots": n}), ref)
    show(f"without CC BY-NC photos ({sum(map(len, st.ref_open.values()))} photos, {len(st.ref_open)} species)", st.ranks({**best, "open_only": True}), ref)
    print("\n== temperature (probabilities only; ranking changes only through the prior)")
    for t in (.25, .5, .75, 1, 1.25, 1.5, 2):
        c = {**best, "temp": t, "prior": best["prior"] * t}
        p = softmax(st.logits(c))
        print(f"  temp={t}: log loss {-np.log(p[np.arange(len(p)), st.truth] + 1e-12).mean():.3f}, mean confidence {100 * p.max(1).mean():.1f}%, right {100 * (st.ranks(c) < 1).mean():.1f}%")
    print("\n== best on tune:", best)
    strata(st, grid[0][2])
    errors(st, best)
    confidence(st, best)


def explore(st):
    base = st.ranks(BASELINE)
    show("BASELINE", base)
    strata(st, base)
    errors(st, BASELINE)
    cfg = {**BASELINE, "list": "taiwan+angler"}
    print("\n== candidate list")
    for k, m in st.lists.items():
        show(f"list={k} ({m.sum()} species, covers {100 * m[st.truth].mean():.0f}% of photos)", st.ranks({**BASELINE, "list": k}), base)
    print("\n== prompts (list=taiwan+angler)")
    ref = st.ranks(cfg)
    combos = [(k,) for k in st.text] + [("sci", "tax"), ("sci", "tax", "tax_com"), ("sci", "sci_com"), ("tax", "tax_com"), tuple(st.text)]
    for k in combos:
        show("+".join(k), st.ranks({**cfg, "prompts": k}), ref)
    print("\n== crops (list=taiwan+angler)")
    for v in [(x,) for x in st.views] + [("center", "pad"), ("center", "squash"), ("pad", "squash"), ("center", "pad", "squash"), ("center", "start", "end"), tuple(st.views)]:
        show("+".join(v), st.ranks({**cfg, "views": v}), ref)
    print("\n== prior (list=taiwan+angler)")
    for a in (0, .1, .2, .3, .5, .75, 1.0):
        show(f"prior={a}", st.ranks({**cfg, "prior": a}), ref)
    print("\n== grid, best 25 by top1+top3")
    grid = []
    for k in combos:
        for v in [("center",), ("squash",), ("pad",), ("center", "squash"), ("center", "pad", "squash"), tuple(st.views)]:
            for a in (0, .2, .3, .5):
                c = dict(list="taiwan+angler", prompts=k, views=v, prior=a)
                r = st.ranks(c)
                grid.append(((r < 1).mean() + (r < 3).mean(), c, r))
    grid.sort(key=lambda g: -g[0])
    for _, c, r in grid[:25]:
        show(f"{'+'.join(c['prompts'])[:26]} | {'+'.join(c['views'])[:20]} | {c['prior']}", r, ref)
    best = grid[0][1]
    print("\n== best on tune:", best)
    strata(st, grid[0][2])
    errors(st, best)
    print("\n== confidence, best config")
    confidence(st, best)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--data", required=True)
    ap.add_argument("--emb", required=True)
    ap.add_argument("--ref", help="folder with reference.csv, ref-*.npz and names.npz")
    ap.add_argument("--final", action="store_true")
    a = ap.parse_args()
    st = Study(a.data, a.emb, "test" if a.final else "tune", a.ref)
    print(f"Config: model=imageomics/bioclip-2; split={'test' if a.final else 'tune'}; photos={len(st.rows)}; species={len(set(st.truth))}; candidates={len(st.cands)}")
    if not a.final:
        return explore_reference(st) if a.ref else explore(st)
    base = st.ranks(BASELINE)
    for tag, cfg in (("BASELINE", BASELINE), ("CHOSEN", CHOSEN)):
        r = st.ranks(cfg)
        show(f"{tag} {cfg}", r, base)
        strata(st, r)
        errors(st, cfg)
        confidence(st, cfg)


if __name__ == "__main__":
    main()
