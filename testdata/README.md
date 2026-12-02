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

在 GitHub 的 Actions 頁面手動執行「Fetch open test set」，下載 artifact 後解壓到 `testdata/open/`。也可以在自己的電腦上執行：

```bash
python3 tools/fetch_open_testset.py --out testdata/open --species 40 --per-species 5
```

來源是 iNaturalist 北部台灣（北緯 24.6–25.4、東經 121.0–122.1）的研究級魚類觀察紀錄，只取 CC0、CC BY、CC BY-NC 授權的照片。授權和作者記錄在 `ATTRIBUTION.csv`。這些照片沒有量魚尺，只能用來測魚種辨識。
