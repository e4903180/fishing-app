# testdata/

這個資料夾的內容不會進 git（見 `.gitignore`）。真實照片和標註只放在本機。

預期結構：

```
testdata/
  real/            你的漁獲照片（最好有量魚尺或 ArUco 卡）
    truth.csv      photo,species,length_mm,weight_g
  open/            開源資料庫下載的照片（授權記錄在 open/ATTRIBUTION.csv）
    truth.csv
  species-north-tw.txt   北部常見魚種學名，一行一個
  length-weight.csv      scientific_name,a,b,length_type,source（係數來自 FishBase，限非商用）
```

## 開源測試照片（快速檢查用）

在 GitHub 的 Actions 頁面手動執行「Fetch open test set」，或在自己的電腦上執行：

```bash
python3 tools/fetch_species_study.py --out testdata/study
```

- 80 種釣魚對象魚（`tools/angler_species_north_tw.csv`），來源是 iNaturalist 的研究級觀察，只取 CC0、CC BY、CC BY-NC。
- 只用 2024-05-01 之後上傳的照片。BioCLIP 2 的訓練資料包含那天以前的 iNaturalist 照片，用舊照片會量到「記憶」而不是「辨識」。
- 分成 `tune`（調整設定用）和 `test`（最後評分用），同一位拍攝者只會在其中一邊。調整設定時不要看 `test` 的結果。
- 授權和作者記錄在 `manifest.csv`。這些照片沒有量魚尺，只能用來測魚種辨識。

`tools/fetch_open_testset.py` 是舊的做法（最常被觀察的魚，不避開訓練資料），只適合拿來快速試跑。
