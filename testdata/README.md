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
