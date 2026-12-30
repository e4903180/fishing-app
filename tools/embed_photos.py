#!/usr/bin/env python3
"""Run BioCLIP 2 once over the study photos and save embeddings, so prompts, crops and candidate
lists can be compared without running the model again.

  embed_photos.py --data DIR --shard 0/8 --out image-0.npz     image embeddings, several crops
  embed_photos.py --data DIR --texts --out text.npz            text embeddings, several prompts
  embed_photos.py --data DIR --names names.csv --out names.npz  the best prompts with GBIF names
"""
import argparse
import csv
import os

import numpy as np

MODEL_ID = "hf-hub:imageomics/bioclip-2"
VIEWS = ("center", "pad", "squash", "start", "end")
OPENAI_STYLE = ["a bad photo of a {}.", "a cropped photo of the {}.", "a close-up photo of a {}.", "a bright photo of a {}.",
                "a dark photo of the {}.", "a photo of the large {}.", "a photo of one {}.", "a low resolution photo of a {}."]


def view(img, name):
    from PIL import Image
    w, hgt = img.size
    side = min(w, hgt)
    if name == "squash":
        return img.resize((224, 224), Image.BICUBIC)
    if name == "pad":
        big = max(w, hgt)
        canvas = Image.new("RGB", (big, big), (122, 116, 104))  # CLIP mean colour
        canvas.paste(img, ((big - w) // 2, (big - hgt) // 2))
        return canvas
    if name == "start":
        return img.crop((0, 0, side, side))
    if name == "end":
        return img.crop((w - side, hgt - side, w, hgt))
    return img  # center: the model's own preprocessing


def prompts(c):
    sci = c["scientific_name"]
    epithet = sci.split(" ", 1)[1]
    tax = " ".join(x for x in [c[r] for r in ("kingdom", "phylum", "class", "order", "family", "genus")] + [epithet] if x)
    common = c["en_name"] or sci
    return {
        "sci": [f"a photo of {sci}."],
        "tax": [f"a photo of {tax}."],
        "common": [f"a photo of {common}."],
        "sci_com": [f"a photo of {sci} with common name {common}."],
        "tax_com": [f"a photo of {tax} with common name {common}."],
        "sci_ens": [t.format(sci) for t in OPENAI_STYLE],
        "catch": [f"a photo of a dead {sci} caught by an angler.", f"a photo of {sci} on the ground.", f"a photo of a person holding {sci}."],
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--data", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--shard", default="0/1")
    ap.add_argument("--texts", action="store_true")
    ap.add_argument("--names", help="CSV with scientific_name,gbif_name")
    ap.add_argument("--views", default=",".join(VIEWS))
    a = ap.parse_args()
    import open_clip
    import torch
    from PIL import Image, ImageOps

    model, _, pre = open_clip.create_model_and_transforms(MODEL_ID)
    model.eval()
    unit = lambda x: x / x.norm(dim=-1, keepdim=True)  # noqa: E731
    with torch.inference_mode():
        if a.texts or a.names:
            tok = open_clip.get_tokenizer(MODEL_ID)
            with open(os.path.join(a.data, "candidates.csv"), encoding="utf-8") as f:
                cands = list(csv.DictReader(f))
            if a.names:
                with open(a.names, encoding="utf-8") as f:
                    gbif = {r["scientific_name"]: r["gbif_name"] or r["scientific_name"] for r in csv.DictReader(f)}
                renamed = [prompts({**c, "scientific_name": gbif[c["scientific_name"]]}) for c in cands]
                per = [{"gbif": p["sci"], "gbif_com": p["sci_com"]} for p in renamed]
            else:
                per = [prompts(c) for c in cands]
            out = {}
            for key in per[0]:
                flat, k = [t for p in per for t in p[key]], len(per[0][key])
                feats = torch.cat([unit(model.encode_text(tok(flat[i:i + 64]))) for i in range(0, len(flat), 64)])
                out[key] = unit(feats.view(len(per), k, -1).mean(1)).numpy().astype(np.float16)
                print(key, out[key].shape, flat[0], flush=True)
            np.savez(a.out, names=np.array([c["scientific_name"] for c in cands]), logit_scale=model.logit_scale.exp().item(), **out)
            return
        i, n = map(int, a.shard.split("/"))
        photos = sorted(os.listdir(os.path.join(a.data, "photos")))[i::n]
        views = a.views.split(",")
        feats = []
        for j, p in enumerate(photos):
            img = ImageOps.exif_transpose(Image.open(os.path.join(a.data, "photos", p))).convert("RGB")
            feats.append(unit(model.encode_image(torch.stack([pre(view(img, v)) for v in views]))).numpy().astype(np.float16))
            if j % 20 == 0:
                print(j, len(photos), flush=True)
        np.savez(a.out, photos=np.array(photos), views=np.array(views), feats=np.stack(feats))


if __name__ == "__main__":
    main()
