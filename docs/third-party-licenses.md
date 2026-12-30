# 第三方授權與資料授權

更新：2026-12-30。這是工程上的整理，不是法律意見。

## 限非商用的部分，會不會影響上架？

**免費、沒有廣告、沒有訂閱、沒有內購：不影響，可以上架，也可以放進作品集。** CC 的「非商用」看的是使用目的，不看使用者是誰（[CC 的說明](https://wiki.creativecommons.org/NonCommercial_interpretation)）。

**只要加了廣告、訂閱或收費，下面標 ❌ 的就要先換掉或另外取得授權：**

| 項目 | 授權 | 收費或有廣告時 | 換成什麼 |
|---|---|---|---|
| FishBase 體長重量係數 | CC BY-NC 4.0（[來源](https://fishbase.ca/summary/citation.php)） | ❌ | 用 tony 自己量的體長和重量算出係數，或請 FishBase 授權 |
| Open-Meteo 免費 API | 免費版限非商用，[明文排除有訂閱或廣告的 App](https://open-meteo.com/en/terms)；每天少於 10,000 次 | ❌ | Open-Meteo 付費方案，或改用氣象署資料 |
| iNaturalist 照片（測試用，部分是 CC BY-NC） | 每張不同，CC0／CC BY／CC BY-NC | ❌ 不要拿來做商用產品的測試或訓練。[條款](https://inaturalist.org/pages/terms)也禁止用它的資料訓練商用 AI | tony 自己拍的照片 |

其他元件都可以商用。

## App 裡面的套件

完整清單由建置時的 Licensee 產生，App 的「關於」頁看得到，CI 的 `licence-report` 也有一份。目前全部是 Apache-2.0。

| 套件 | 授權 |
|---|---|
| AndroidX（Core、Activity、Lifecycle 等）、Jetpack Compose、Material 3 | Apache-2.0 |
| Kotlin 標準函式庫、kotlinx.coroutines、kotlinx.serialization | Apache-2.0 |
| fishing-app 本身 | MIT |

CI 只允許 Apache-2.0、MIT、BSD。新增其他授權（包括 AGPL）的套件會直接失敗。

## 後端的套件與模型

後端跑在自己的電腦上，沒有隨 App 發布。

| 項目 | 授權 | 備註 |
|---|---|---|
| FastAPI、anthropic（Python SDK）、pytest、open_clip | MIT | |
| Uvicorn、HTTPX、NumPy、PyTorch | BSD-3-Clause | NumPy 和 PyTorch 的安裝檔另含其他寬鬆授權的元件 |
| OpenCV（opencv-python-headless） | Apache-2.0 | 安裝檔內含 FFmpeg（LGPL-2.1）。要發布打包好的後端映像檔時，附上它的授權 |
| Pillow | MIT-CMU | |
| BioCLIP 2 權重 | MIT（[模型頁](https://huggingface.co/imageomics/bioclip-2)） | 選用的層；作者希望引用論文 |
| 北部魚種分類資料 `backend/fishid/data/` | 由 iNaturalist 照片算出，多數為 CC BY-NC，**限非商用**（[說明](../backend/fishid/data/README.md)） | 只在後端使用，不在 App 裡 |
| Claude API | Anthropic 商業條款 | 付費服務，可以商用 |

不使用：Ultralytics YOLO（AGPL）。Fishial（MIT）在研究報告裡評估過，程式目前沒有用到。

## 資料

| 資料 | 用在哪裡 | 授權 | 要標示的出處 |
|---|---|---|---|
| iNaturalist 魚種清單和中文名 | 後端的候選魚種、App 顯示的中文名 | 依 iNaturalist 條款使用 | iNaturalist，已寫在「關於」 |
| iNaturalist 照片 | 只用來量測，不進 git，也不進 App | 每張不同，記錄在 `ATTRIBUTION.csv` | 要公開展示照片時，標作者和授權 |
| FishBase 係數 | `assets/length-weight.csv`，**目前 repo 和 App 都沒有這個檔案** | CC BY-NC 4.0 | Froese, R. and D. Pauly (eds.), FishBase, www.fishbase.org，加上每筆的原始文獻 |

**把 FishBase 係數放進公開 repo 之前**：那個檔案不能跟著 MIT 授權。要在旁邊放一份說明，寫清楚它是 CC BY-NC 4.0、列出來源，並在 README 註明例外。

### 釣點分析

| 資料 | 目前有沒有用 | 授權 | 商用 |
|---|---|---|---|
| Open-Meteo（海象、天氣） | 有，出處寫在釣點頁和釣點設定 | 資料 CC BY 4.0，免費 API 限非商用 | ❌ 要付費方案 |
| 中央氣象署潮汐預報 F-A0021-001 | 使用者填了授權碼才用，出處寫在潮汐那一行 | 政府資料開放，要標出處（這個資料集的條款要在公開發布前再查一次） | 待確認 |
| GEBCO 水深 | 還沒用 | [公眾領域](https://www.gebco.net/data-products/gridded-bathymetry/terms-of-use)，要標出處，**不能用於航行或海上安全** | ✅ |
| 台灣魚類資料庫（中研院） | 還沒用 | [政府資料開放授權條款第 1 版](https://data.gov.tw/en/datasets/7512)；網站照片授權不明，不使用 | ✅（照片除外） |

釣點能不能釣的規定整理自政府公告和 DudeFishinG，每一條的來源連結都在 App 裡。

## 圖示

App 圖示是這個專案自己畫的（`tools/build_icon.py`），跟程式碼一樣是 MIT。
