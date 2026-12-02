"""BioCLIP 2 zero-shot layer (ADR-002). Needs requirements-ml.txt; weights download on first use."""
from .species_list import Species

MODEL_ID = "hf-hub:imageomics/bioclip-2"


class BioclipLayer:
    name = "bioclip"

    def __init__(self, species: list[Species], top_k: int = 10, device: str | None = None):
        import open_clip
        import torch

        self.torch = torch
        self.device = device or ("cuda" if torch.cuda.is_available() else
                                 "mps" if torch.backends.mps.is_available() else "cpu")
        self.model, _, self.preprocess = open_clip.create_model_and_transforms(MODEL_ID)
        self.model = self.model.to(self.device).eval()
        tokenizer = open_clip.get_tokenizer(MODEL_ID)
        self.species = species
        self.top_k = top_k
        with torch.no_grad():
            text = tokenizer([f"a photo of {s.scientific_name}." for s in species]).to(self.device)
            feats = self.model.encode_text(text)
            self.text_features = feats / feats.norm(dim=-1, keepdim=True)

    def rank(self, image_bgr) -> list[dict]:
        from PIL import Image

        rgb = Image.fromarray(image_bgr[:, :, ::-1])
        with self.torch.no_grad():
            img = self.preprocess(rgb).unsqueeze(0).to(self.device)
            f = self.model.encode_image(img)
            f = f / f.norm(dim=-1, keepdim=True)
            probs = (100.0 * f @ self.text_features.T).softmax(dim=-1)[0]
            top = probs.topk(min(self.top_k, len(self.species)))
        return [{"scientificName": self.species[i].scientific_name, "score": float(p)}
                for p, i in zip(top.values.tolist(), top.indices.tolist())]
