# Devlog

## 2026-12-30（釣點分析）

- 新增 `core` 的 `spot` 套件：Open-Meteo 解析、潮汐轉折點、氣象署潮汐表接口、海況分級、釣點清單。
- App 新增「北部釣點」畫面，內建 36 個釣點，附能不能釣的規定和來源。
- `fishbench` 新增 `spots` 和 `tide`。雲端環境連不到 Open-Meteo，真實預報還沒跑過。

## 2026-12-30（發布準備）

- release 建置可以簽章，金鑰從 `keystore.properties` 或 CI secrets 讀取；新增手動的 `release.yml`，不會自動公開任何東西（ADR-010）。
- target API 升到 36，AGP 升到 8.13.0；用 Licensee 檢查 App 套件的授權。
- App 圖示、上傳照片前的同意畫面、「關於」頁；內容避開狀態列。
- 模擬器測試 `android-smoke.yml`：在 Android 8 和 16 上安裝 release 版走一遍，後端是固定回應。
- 新增隱私權說明、授權清單、Google Play 要求、簽章和實機測試步驟，並改寫 README。README 原本寫魚種名錄來自中研院，實際上程式用的是 iNaturalist，已更正。

## 2026-12-30

- 魚種辨識第一次有真實量測，只用 BioCLIP 2、不需要金鑰：評分用照片 468 張，第一名 49.4% → 73.9%，前三名 57.9% → 90.0%。做法是補齊候選清單、加參考照片、用 GBIF 學名（ADR-008）。報告：[2026-12-30-bioclip-species](benchmarks/2026-12-30-bioclip-species.md)。
- 修正「有把握才直接說出魚種」的判斷：原本只有一個辨識來源時永遠不會有把握。現在有把握時 94.6% 是對的。
- `fishbench`：中斷後可以續跑並重試失敗的照片；量到的東西變少算變差；只比較兩次都有的照片。
- 檢查 core 的體長和重量計算，修了四個問題：參考卡沿對角線傾斜時沒有擋下（最大誤差 23%）、FL／SL 的係數被拿來乘全長、魚頭和魚尾同一點時 App 選魚種會閃退、Excel 存的 CSV（有 BOM）讀不進來。量測：[2026-12-30-marker-skew](benchmarks/2026-12-30-marker-skew.md)。
- 後端：Claude 失敗、金鑰沒設、照片讀不了時，回傳 App 能直接顯示的訊息，不再是空的 HTTP 500；辨識時不再卡住其他請求；限制照片大小；Claude 給的座標超出範圍時當作沒找到，不再硬夾到圖片邊緣。
- App：分析流程搬進 `CatchViewModel`，轉螢幕或相機把 App 擠掉時不會丟掉照片和結果；讀檔移出主執行緒；HEIC 先轉 JPEG；連線失敗分開說明原因，可以用同一張照片重試。HTTP 用戶端搬到 `core` 的 jvmMain（`BackendClient`），用本機伺服器測試。

## 2026-12-02

- 後端 `backend/`（FastAPI）：ArUco 參考卡偵測、可列印的參考卡、Claude 層（魚種排序、端點、量魚尺讀數）、BioCLIP 2 層。共 12 個測試；Claude 和 BioCLIP 的實際呼叫還沒有用真的金鑰和權重跑過。
- 共用格式 `contract/analyze-response.sample.json`，Python 和 Kotlin 都有測試去讀它。
- 建立 repo（公開）。建好 `core/`（KMP，jvm + iOS 目標）和 `bench/`（fishbench）。
- core 有 18 個測試，bench 有 4 個測試，都通過。
- 雲端開發環境連不到 Google Maven 和 Android SDK，所以 Android App 改在 GitHub Actions 上編譯（ADR-004）。

## 2026-11-29

- 完成研究報告 research-01，寫了 ADR-001～003。
