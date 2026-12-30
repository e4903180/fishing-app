"""BioCLIP 2 layer (ADR-002). Needs requirements-ml.txt; weights download on first use.

Scores an image against a prebuilt classifier for the regional species list. The classifier is made
by tools/build_classifier.py from the measured settings: name prompts, reference photos and how often
a species is seen. Species that are not in it fall back to a plain name prompt.
"""
import logging
import os

import numpy as np

from .species_list import Species

MODEL_ID = "hf-hub:imageomics/bioclip-2"
CLASSIFIER = os.path.join(os.path.dirname(__file__), "data", "north-tw-classifier.npz")

log = logging.getLogger("uvicorn.error")


def unit(x: np.ndarray) -> np.ndarray:
    return x / np.linalg.norm(x, axis=-1, keepdims=True)


class Classifier:
    """scores = scale * image @ weights.T + bias, for the given species in the given order."""

    def __init__(self, species: list[Species], path: str, encode_text):
        with np.load(path) as z:
            names, weights, bias = z["names"], z["weights"].astype(np.float32), z["bias"].astype(np.float32)
            self.scale, self.views, self.version = float(z["scale"]), [str(v) for v in z["views"]], str(z["version"])
        row = {str(n).lower(): i for i, n in enumerate(names)}
        self.weights = np.zeros((len(species), weights.shape[1]), np.float32)
        self.bias = np.zeros(len(species), np.float32)
        missing = [i for i, s in enumerate(species) if s.scientific_name.lower() not in row]
        for i, s in enumerate(species):
            j = row.get(s.scientific_name.lower())
            if j is not None:
                self.weights[i], self.bias[i] = weights[j], bias[j]
        if missing:
            log.warning("%d species are not in the classifier; using their names only", len(missing))
            self.weights[missing] = encode_text([f"a photo of {species[i].scientific_name}." for i in missing])

    def probabilities(self, image_features: np.ndarray) -> np.ndarray:
        s = self.scale * self.weights @ image_features + self.bias
        e = np.exp(s - s.max())
        return e / e.sum()


def view(img, name: str):
    """center: the model's own crop, which cuts head and tail off a long fish.
    squash: the whole photo, distorted to a square."""
    from PIL import Image

    return img.resize((224, 224), Image.BICUBIC) if name == "squash" else img


class BioclipLayer:
    name = "bioclip"

    def __init__(self, species: list[Species], top_k: int = 10, device: str | None = None, classifier_path: str = CLASSIFIER):
        import open_clip
        import torch

        self.torch = torch
        self.device = device or ("cuda" if torch.cuda.is_available() else
                                 "mps" if torch.backends.mps.is_available() else "cpu")
        self.model, _, self.preprocess = open_clip.create_model_and_transforms(MODEL_ID)
        self.model = self.model.to(self.device).eval()
        self.species = species
        self.top_k = top_k
        self.classifier = Classifier(species, classifier_path, self._encode_text)
        self.version = f"imageomics/bioclip-2+{self.classifier.version}"

    def _encode_text(self, prompts: list[str]) -> np.ndarray:
        import open_clip

        tokenizer = open_clip.get_tokenizer(MODEL_ID)
        with self.torch.no_grad():
            parts = [self.model.encode_text(tokenizer(prompts[i:i + 64]).to(self.device)).float().cpu().numpy()
                     for i in range(0, len(prompts), 64)]
        return unit(np.concatenate(parts))

    def rank(self, image_bgr) -> list[dict]:
        from PIL import Image

        rgb = Image.fromarray(image_bgr[:, :, ::-1])
        batch = self.torch.stack([self.preprocess(view(rgb, v)) for v in self.classifier.views]).to(self.device)
        with self.torch.no_grad():
            feats = self.model.encode_image(batch).float().cpu().numpy()
        p = self.classifier.probabilities(unit(unit(feats).mean(0)))
        top = np.argsort(-p)[: self.top_k]
        return [{"scientificName": self.species[i].scientific_name, "score": float(p[i])} for i in top]
