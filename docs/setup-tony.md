# 需要 tony 動手的步驟

有些事情我（Claude）沒辦法代勞，例如帳號、金鑰和實體操作。依照順序做就可以，每一步做完跟我說一聲。

## 1. Anthropic API 金鑰（辨識一定要有）

1. 到 https://platform.claude.com 登入，進入 **API Keys**，按 **Create Key**。
2. 建議在 **Billing** 先設定每月花費上限，例如 US$20。
3. 把金鑰加到 GitHub，讓量測可以在 GitHub Actions 上跑：
   repo 的 **Settings → Secrets and variables → Actions → New repository secret**，名稱填 `ANTHROPIC_API_KEY`。
   公開 repo 的 secret 不會被別人看到，fork 出去的 PR 也拿不到。
4. 在自己的電腦上跑後端時，用環境變數設定金鑰（`export ANTHROPIC_API_KEY=...`）。**不要寫進任何檔案，也不要貼到聊天裡。**

成本估算：每張照片大約 US$0.04（使用 `claude-opus-5-5`，effort 設 medium）。60 張開源照片跑一次大約 US$2 到 3。

## 2. 第一次量測（開源照片，只測魚種）

設好第 1 步的 secret 之後：repo 的 **Actions → Benchmark (open photos) → Run workflow**，用預設值就可以（20 種魚，每種 3 張）。
跑完後，結果會出現在那次執行的 Summary 頁面，跟我說一聲，我會把結果整理成 `docs/benchmarks/` 的報告。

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
