<p align="center"><img src="docs/store/icon-512.png" width="112" alt="App 圖示：一條魚和一把尺"></p>

# 漁獲辨識（fishing-app）

拍一張漁獲照片，App 告訴你可能是什麼魚、有多長。對象是在台灣北部岸釣和磯釣的人，第一個使用者是我自己。

**狀態：開發中，還沒有公開的安裝檔。** Android 版可以建置，也在模擬器上跑過完整流程；還沒有在實機上測過，也還沒有辨識準確度的數字。

<p align="center">
  <img src="docs/images/home.jpg" width="240" alt="主畫面：後端網址、拍照、從相簿選">
  <img src="docs/images/consent.jpg" width="240" alt="第一次上傳前的同意畫面">
  <img src="docs/images/result.jpg" width="240" alt="結果畫面：條石鯛、體長 38.0 公分">
</p>
<p align="center"><sub>Android 16 模擬器的實際畫面。結果頁的照片是示意圖，後端是測試用的固定回應，不代表辨識準確度。</sub></p>

## 已經做到的

- **魚種**：後端比對北部常見魚種清單，用 Claude 看圖排序，可以加開 BioCLIP 2 當另一個意見。前兩名太接近時，App 列出選項讓使用者選，不硬猜。
- **體長**：在魚旁邊放一張印出來的 ArUco 參考卡（60 mm）或量魚尺，用它換算比例尺。沒有參考物，或參考卡拍得太斜、太小時，請使用者重拍。
- **重量**：公式 W = aL^b 已經寫好並有測試，但係數檔還沒放進來，所以 App 目前不顯示重量。
- **隱私**：第一次上傳照片前會說明並徵求同意，隨時可以收回。App 不要求定位和完整相簿的權限。

- **北部釣點**：36 個釣點，顯示能不能釣、三天海況、潮汐、釣法和當季的魚。資料缺漏或過期時顯示「無法判斷」。還沒有用真實預報驗證，也還沒有水深（[ADR-011](docs/adr/0011-spot-analysis.md)）。

還沒做：漁獲紀錄、iPhone 畫面（共用核心已經能在 iOS 編譯並通過測試）。

## 怎麼運作

```mermaid
flowchart LR
  A[Android App<br>Jetpack Compose] -- 照片 --> B[後端<br>FastAPI]
  B --> C[OpenCV<br>找 ArUco 參考卡]
  B --> D[Claude<br>魚種、魚頭魚尾、量魚尺]
  B -. 選用 .-> E[BioCLIP 2<br>魚種排序]
  B -- AnalyzeResponse --> A
  A --> F[core<br>合併候選、體長、重量]
  G[fishbench<br>桌面量測工具] --> B
  G --> F
```

幾個值得一看的決定：

- **App 和量測工具用同一份規則。** 候選合併、體長、重量都在 `core/`（Kotlin Multiplatform），量到的就是使用者拿到的，不會兩邊各寫一套。
- **先定義什麼叫變差，再改。** 任一指標變差超過 0.5 個百分點就不採用（[ADR-005](docs/adr/0005-metrics-and-adoption-rule.md)）。
- **沒把握就問使用者。** 單張照片沒有尺度，所以沒有參考物就不給體長（[ADR-003](docs/adr/0003-length-by-reference-object.md)）。
- **授權由 CI 把關。** App 的套件只要不是 Apache-2.0、MIT 或 BSD，建置就會失敗。

全部的決策紀錄在 [docs/adr/](docs/adr/README.md)。

## 數字

| 指標 | 目標 | 目前 |
|---|---|---|
| 魚種 top-1／top-3 | ≥ 80%／≥ 95% | 還沒量 |
| 體長誤差中位數（有參考物） | ≤ 3% | 還沒量 |
| 重量誤差中位數 | ≤ 15% | 還沒量 |
| 延遲 p90 | ≤ 10 秒 | 還沒量 |

有真實照片的報告才會填進這張表。目前只有一份幾何計算的量測，用 144 筆**合成**資料（真的偵測參考卡，魚長已知）檢查參考卡拍斜時的體長誤差：

| 參考卡傾斜 | 有給體長的張數 | 最大誤差 |
|---|---|---|
| 0–10° | 48/48 | 0.8% |
| 20° | 24/24 | 3.3% |
| 30° | 16/24 | 6.4% |
| 40–50° | 0/48（請使用者重拍） | – |

來源：[2026-12-30-marker-skew](docs/benchmarks/2026-12-30-marker-skew.md)。

## 結構

| 路徑 | 內容 |
|---|---|
| [`core/`](core) | 共用核心，不含畫面。Android 和 iPhone 用同一份 |
| [`androidApp/`](androidApp) | Android App（Jetpack Compose，Android 8.0 以上） |
| [`backend/`](backend/README.md) | 辨識後端（Python、FastAPI） |
| [`bench/`](bench) | 桌面量測工具 `fishbench`，輸出 JSONL 和報告，可以續跑 |
| [`contract/`](contract) | App 和後端共用的回應範例，Python 和 Kotlin 的測試都會讀 |
| [`docs/`](docs) | 需求、ADR、roadmap、devlog、發布文件 |

## 建置與測試

```bash
./gradlew :core:jvmTest :bench:test        # 不需要 Android SDK
./gradlew :androidApp:assembleDebug        # 需要 Android SDK 36
cd backend && pip install -r requirements-dev.txt && pytest -q tests
```

啟動後端見 [backend/README.md](backend/README.md)。用照片量測：

```bash
./gradlew :bench:installDist
bench/build/install/fishbench/bin/fishbench run --photos testdata/open/photos \
  --backend http://localhost:8000 --species-list testdata/open/species-north-tw.txt \
  --out results/baseline.jsonl
bench/build/install/fishbench/bin/fishbench report --truth testdata/open/truth.csv --results results/baseline.jsonl
```

每個 PR 都會跑單元測試、Android 建置和授權檢查。改到 App 時，另外在 Android 8 和 Android 16 的模擬器上安裝 release 版走一遍。

## 發布文件

[簽章與正式版建置](docs/release/signing.md) · [第一次實機測試](docs/release/first-device-test.md) · [Google Play 要求與差距](docs/release/google-play.md) · [隱私權說明](docs/privacy-policy.md) · [第三方與資料授權](docs/third-party-licenses.md)

## 授權

程式碼採 [MIT](LICENSE)。魚種清單和中文名來自 iNaturalist。FishBase 的係數限非商用，沒有放在這個 repo。細節見 [docs/third-party-licenses.md](docs/third-party-licenses.md)。

辨識結果可能會錯，請不要用來判斷魚能不能吃或有沒有毒。
