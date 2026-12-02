# 研究報告 01：魚種辨識、體長估算與發布流程參考

2026-11-29 · 第一步產出 · 之後會搬進 repo 的 `docs/`

## 結論先講

1. **魚種辨識不靠單一模型，採三層：** 先用「北部常見魚種清單」限縮候選，再用開源模型（BioCLIP 2 zero-shot + Fishial 分類器）給前幾名，最後由 Claude 看圖做最後判斷並說明理由。哪一層真的有幫助，用你的真實照片量過再決定（ADR-002）。
2. **第一版模型放雲端（自己的小後端），不放手機。** 候選模型都很大或只有 TorchScript 格式，而且一定要呼叫 Claude，本來就需要網路。等量測確定用哪個模型，再評估能不能轉成手機上跑（ADR-001）。
3. **體長用照片裡的參考物：印一張 ArUco 標記卡，或用量魚尺。** 沒有參考物時，App 請使用者選一個參考物，不用猜的（ADR-003）。
4. **發布流程參考 openMF/mifos-mobile：** fastlane + GitHub Actions，Play 走 internal → beta → production，versionCode 從 commit 數算。iPhone 先用免費 Apple ID，跟字幕 App 一樣。

## 1. 魚種辨識模型與資料

| 來源 | 內容 | 授權 | 適合用在哪 | 注意 |
|---|---|---|---|---|
| [Fishial](https://github.com/Wye-Foundation/Fishial-Fish-Identification) | 分類器 DinoV2 + ViT head，866 類；另有分割（FPN + ResNet18） | MIT | 第二意見、魚身分割（量體長用） | 最新偵測器是 **YOLO v26（Ultralytics，AGPL）不能用**；只有 TorchScript 格式；866 類裡有多少台灣魚種還不知道，要實測；訓練資料沒公開 |
| [BioCLIP 2](https://huggingface.co/imageomics/bioclip-2) | ViT-L/14，用 2.14 億張生物照片訓練，涵蓋 95.2 萬個分類群 | 權重和程式都是 MIT | zero-shot：給它一份魚種學名清單就能排序，不用自己訓練 | 太大，不適合放手機；沒有公布魚種準確率，要自己量；已經有更新的 2.5 版（ViT-H/14） |
| [FishNet（ICCV 2023）](https://openaccess.thecvf.com/content/ICCV2023/papers/Khan_FishNet_A_Large-scale_Dataset_and_Benchmark_for_Fish_Recognition_Detection_ICCV_2023_paper.pdf) | 94,532 張照片、17,357 種，來自 FishBase 和 iNaturalist | 論文沒寫授權 | 之後想自己微調時的訓練資料 | 論文最好的模型「科」層級準確率只有約 61%，可見只靠模型很難做到「種」 |
| [台灣魚類資料庫（中研院）](https://gbif.org/dataset/b7dd8170-98a0-11de-b4d9-b8a03c50a862) | 3,115 種台灣魚類，約 23 萬筆分布紀錄，有中文名 | 物種與分布資料在 [data.gov.tw](https://data.gov.tw/en/datasets/7512) 採政府資料開放授權 1.0 | 做「北部常見魚種清單」和中文名對照 | **照片的授權不明**，不拿來訓練，也不放進 App |
| Claude（看圖） | 可以讀照片、量魚尺刻度，並說明判斷理由 | API 付費 | 最後判斷、解釋、處理模型沒看過的魚 | 要量成本和速度；結果可能不穩定，要量重複性 |

**北部常見魚種清單的做法：** 從 GBIF／TaiBIF 抓北部海域（約北緯 24.6–25.4、東經 121.0–122.1）的魚類出現紀錄，依筆數排序，再對照台灣魚類資料庫的中文名。這次在雲端環境 GBIF API 被網路擋住，第二步在你的電腦上跑，或是開放網路後再做。

## 2. 體長估算

| 做法 | 準確度 | 適合嗎 |
|---|---|---|
| 參考物（ArUco 標記卡／量魚尺），OpenCV 偵測，換算每公分幾像素 | 固定拍攝的實驗：[Kwon 2025](https://www.mdpi.com/2077-1312/13/6/1167) 用格線，平均誤差 0.11 公分；手持拍照會差一些，要實測 | **採用**。最便宜，Android 和 iPhone 都能用 |
| LiDAR（[FishSense](https://anushri1206.github.io/FishSenseDoc)） | 誤差 iPhone Pro 小於 10%、iPad Pro 小於 16% | 只有 Pro 機型有，之後當加分功能 |
| ARCore（印度 CMFRI 的 Matsyametry） | 沒有公布數字 | 不採用，只有 Android，準確度不明 |
| 從照片直接猜大小（[FishSizeProject](https://fishsizeproject.github.io/models/ML_fish_size.html)） | 只能分 5–10 公分的級距 | 不採用 |

魚頭和魚尾的端點，用 Fishial 的分割模型或 OpenCV 輪廓來找，兩種都量。

重量：體長換算 W = aL^b，係數查 FishBase（限非商用，個人和作品集可以）。

## 3. 發布流程參考

- **[openMF/mifos-mobile](https://github.com/openMF/mifos-mobile)**（MPL-2.0，Kotlin Multiplatform）
  - 可共用的 workflow 在 [mifos-mobile-github-actions](https://github.com/openmf/mifos-mobile-github-actions)：PR 檢查（Detekt、Spotless、各平台編譯）、多平台編譯並發布、每月自動打版本 tag、beta 升 production
  - fastlane lanes：`deploy_internal` → `promote_to_beta` → `promote_to_production`
  - 簽章金鑰用 Base64 存進 GitHub secrets
  - VERSION_CODE = (commit 數 + 正式 tag 數) << 1
  - iOS 測試版走 Firebase App Distribution
  - **不要照抄：** 它的範例 Fastfile 把金鑰密碼寫死當預設值
- **[rainxchzed/Github-Store](https://github.com/rainxchzed/Github-Store)**：Compose Multiplatform 的 Android 加桌面 App，可以參考架構。發布方式文章裡沒寫，要再看 repo。
- **[Kotlin 官方發布文件](https://kotlinlang.org/docs/multiplatform/multiplatform-publish-apps.html)**：Android 照一般流程；iOS 要注意 privacy manifest 和 dSYM。

## 4. 什麼叫變差（請你確認數字）

用你的真實照片當測資，不上傳 GitHub。每個改動都量改前／改後，報告開頭寫 Config。

| 指標 | 第一版目標（草案） |
|---|---|
| 魚種 top-1 準確率（北部常見魚種） | ≥ 80% |
| 魚種 top-3 準確率 | ≥ 95% |
| 體長誤差（有參考物） | 中位數 ≤ 3%，最差 90% 的照片 ≤ 8% |
| 重量誤差（跟秤重比） | 中位數 ≤ 15% |
| 一張照片從上傳到出結果 | ≤ 10 秒 |
| 每張照片的 API 成本 | 記錄，暫時不設上限 |

**規則：** 改善一項但其他指標變差，就不採用。Claude 同一張照片跑 3 次，結果不一致也算變差。

**需要的測資：** 至少 30–50 張你的漁獲照片，有魚種答案，最好有量魚尺和秤重紀錄。

## 下一步

確認上面 4 個決定和指標數字後，開始第二步（建立 repo 與骨架）。需要你提供：GitHub repo，並決定 repo 要公開還是私人。
