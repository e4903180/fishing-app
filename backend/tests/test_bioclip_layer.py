"""The classifier part of the BioCLIP layer; needs neither torch nor the model weights."""
import numpy as np

from fishid.bioclip_layer import Classifier
from fishid.species_list import Species


def save(path):
    np.savez(path, names=np.array(["A a", "B b"]), weights=np.eye(3)[:2].astype(np.float16), bias=np.array([0.0, 2.0]),
             scale=10.0, views=np.array(["center"]), version="t1")


def test_follows_the_order_of_the_species_list(tmp_path):
    save(tmp_path / "c.npz")
    c = Classifier([Species("b B"), Species("A a")], str(tmp_path / "c.npz"), None)
    assert c.probabilities(np.array([1.0, 0, 0])).argmax() == 1
    assert c.probabilities(np.array([0, 1.0, 0])).argmax() == 0
    # equal evidence: the more common species (higher bias) wins
    assert c.probabilities(np.array([0.5, 0.5, 0])).argmax() == 0
    assert abs(c.probabilities(np.array([0.5, 0.5, 0])).sum() - 1) < 1e-6


def test_species_outside_the_classifier_use_their_name(tmp_path):
    save(tmp_path / "c.npz")
    asked = []

    def encode(prompts):
        asked.extend(prompts)
        return np.array([[0, 0, 1.0]])

    c = Classifier([Species("A a"), Species("C c")], str(tmp_path / "c.npz"), encode)
    assert asked == ["a photo of C c."]
    assert c.probabilities(np.array([0, 0, 1.0])).argmax() == 1
