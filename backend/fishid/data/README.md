# 北部魚種分類資料

由 `tools/build_classifier.py` 產生，不要手動修改。重新產生的方法見 [ADR-008](../../../docs/adr/0008-bioclip-regional-classifier.md)。

- `north-tw-classifier.npz`：1,420 種魚，每種一個 768 維向量，由學名提示詞和參考照片的平均特徵組成。裡面沒有照片。
- `species-north-tw.csv`：對應的魚種清單。`observations` 是 iNaturalist 北部的研究級觀察數。
- `REFERENCE_PHOTOS.csv`：每張參考照片的授權、作者和來源連結。

**授權提醒**：5,031 張參考照片中有 4,633 張是 CC BY-NC（限非商用），所以這個資料夾**只適合非商用**，不適用 repo 的 MIT 授權。要商用的話，得換成可商用的照片重新產生。
