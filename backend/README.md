# backend（辨識後端）

`POST /analyze`：body 直接放照片的 bytes，回傳 `AnalyzeResponse` JSON，格式見 [`contract/analyze-response.sample.json`](../contract/analyze-response.sample.json)。

辨識分成幾層，每一層都可以開關（ADR-002、ADR-006）：

| 層 | 做什麼 | 需要 |
|---|---|---|
| ArUco | 找參考卡，換算比例尺 | 一定會跑（OpenCV） |
| bioclip | 免費、不用金鑰。BioCLIP 2 對 1,420 種台灣魚類排序（資料在 [`fishid/data/`](fishid/data/README.md)，限非商用） | `requirements-ml.txt`，第一次啟動會下載約 1.7 GB 的權重 |
| claude | 看照片並給出魚種排序、魚頭和魚尾的位置、量魚尺讀數 | `ANTHROPIC_API_KEY` |

## 在自己的電腦上跑

```bash
cd backend
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements-dev.txt          # 只用 claude 層
# pip install -r requirements-ml.txt         # 要加 bioclip 層時再裝
export ANTHROPIC_API_KEY=...                 # 不要寫進任何檔案
export FISHID_SPECIES=../testdata/open/species-north-tw.csv   # 先跑 tools/fetch_open_testset.py
export FISHID_LAYERS=claude                  # 或 bioclip,claude；只認魚種用 bioclip，不用金鑰也不用設 FISHID_SPECIES
uvicorn fishid.app:app --host 0.0.0.0 --port 8000
```

手機和電腦連同一個 Wi-Fi 時，App 填入 `http://<電腦的 IP>:8000` 就能連上。

## 參考卡

```bash
python -m fishid.card --out reference-card.png
```

列印時選「實際大小／100%」，然後用尺量下面那條線，必須是 100 mm。卡片上的標記是 60 mm，可以護貝後帶去釣魚。

## 測試

```bash
pytest -q tests
```
