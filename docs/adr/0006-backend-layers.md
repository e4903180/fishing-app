# ADR-006：後端的分層和第一版做法

- 狀態：採用（2026-12-02）

## 決定
- 後端用 Python + FastAPI（`backend/`），因為 BioCLIP 2 和 OpenCV 的生態系都在 Python。App 和 `fishbench` 都只透過 `POST /analyze` 跟後端溝通，回傳格式固定在 `contract/analyze-response.sample.json`，Python 和 Kotlin 兩邊都有測試去讀這個檔案。
- 參考卡：ArUco DICT_4X4_50，id 7，邊長 60 mm，用 `python -m fishid.card` 產生。照片裡同時有參考卡和量魚尺時，以參考卡為準。
- 魚頭、魚尾位置和量魚尺讀數，第一版由 Claude 以 0 到 1 的正規化座標回傳，再換算回原圖像素。用 Fishial 的分割模型找端點是下一個候選改進，要用 fishbench 量過比 Claude 好才換。
- Claude：`claude-opus-5-5`，adaptive thinking，effort 預設 `medium`（用環境變數 `FISHID_CLAUDE_EFFORT` 調整），用 structured output（JSON schema）。開啟 server-side fallback（`fallbacks: "default"`），被拒絕時自動改用其他模型。
- 有 BioCLIP 排序時，只把它的前 15 名交給 Claude；沒有的話，給北部清單裡最常見的 150 種。

## 後果
每張照片都要呼叫一次 Claude API，所以要記錄成本和延遲（ADR-005）。量魚尺讀數的準確度還不知道，第一次用真實照片量測時要特別看。
