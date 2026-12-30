# 需要 tony 動手的步驟

有些事情我（Claude）沒辦法代勞，例如帳號、金鑰和實體操作。依照順序做就可以，每一步做完跟我說一聲。

## 1. Anthropic API 金鑰（量體長需要；只認魚種不用）

只認魚種可以不用金鑰：後端設 `FISHID_LAYERS=bioclip` 就是免費版。量體長時要找魚頭和魚尾，目前還是靠 Claude，所以需要金鑰。

1. 到 https://platform.claude.com 登入，進入 **API Keys**，按 **Create Key**。
2. 建議在 **Billing** 先設定每月花費上限，例如 US$20。
3. 把金鑰加到 GitHub，讓量測可以在 GitHub Actions 上跑：
   repo 的 **Settings → Secrets and variables → Actions → New repository secret**，名稱填 `ANTHROPIC_API_KEY`。
   公開 repo 的 secret 不會被別人看到，fork 出去的 PR 也拿不到。
4. 在自己的電腦上跑後端時，用環境變數設定金鑰（`export ANTHROPIC_API_KEY=...`）。**不要寫進任何檔案，也不要貼到聊天裡。**

成本估算：每張照片大約 US$0.04（使用 `claude-opus-5-5`，effort 設 medium）。60 張開源照片跑一次大約 US$2 到 3。

## 2. 量測（不用你動手）

免費版（只用 BioCLIP 2）已經量過，結果在 [benchmarks/2026-12-30-bioclip-species.md](benchmarks/2026-12-30-bioclip-species.md)。
設好第 1 步的 secret 之後跟我說一聲，我再量加上 Claude 會好多少：**Actions → Benchmark (open photos)**，`layers` 填 `bioclip,claude`，`photos_run` 填 `52693229532`，用 `limit` 控制張數和花費。

## 3. 印參考卡

```bash
cd backend && pip install -r requirements.txt && python -m fishid.card --out reference-card.png
```

用 A4 紙印，選「實際大小／100%」。印好後，用尺量卡片下面那條線，必須剛好 100 mm，誤差超過 1 mm 就要調整印表機設定再印一次。印好後護貝，帶去釣魚。

## 4. 拍真實測資（最重要）

每次釣到魚，拍一張照片：

- 魚平放，參考卡放在魚旁邊、跟魚在同一個平面上，從正上方拍，整條魚都要入鏡。
- 有量魚尺的話也一起放，讀一下全長，單位是公釐。
- 有秤的話，記下重量，單位是公克。

把照片放在自己電腦的 `testdata/real/`，並在 `testdata/real/truth.csv` 記錄：

```
photo,species,length_mm,weight_g
IMG_0001.jpg,Oplegnathus fasciatus,312,540
```

不知道學名的話，先寫中文名，我再幫你對照。目標是 30 到 50 筆。這些照片不會上傳到 GitHub。

## 5. 簽章金鑰和第一次實機測試

1. 照 [release/signing.md](release/signing.md) 產生簽章金鑰，備份兩份。要在第一次安裝之前做。
2. 照 [release/first-device-test.md](release/first-device-test.md) 啟動後端、安裝 App，跑完測試表。

## 之後

- 要不要上架 Google Play、需要準備什麼：見 [release/google-play.md](release/google-play.md)。
- iPhone 版需要一台 Mac。
