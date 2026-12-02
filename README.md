# fishing-app

拍照辨識漁獲的手機 App：辨識魚種、估算體長和重量。之後會加上釣點分析（地形、水深、海況、潮汐）。

狀態：開發中，還沒有可以安裝的版本。

## 結構

| 路徑 | 內容 |
|---|---|
| `core/` | Kotlin Multiplatform 共用核心，不含畫面：比例尺換算、體長、重量公式、魚種候選合併、量測指標。Android 和 iPhone 都用這一份。 |
| `bench/` | 桌面量測工具 `fishbench`：拿一個照片資料夾跑完整流程，輸出 JSONL 和報告。 |
| `androidApp/` | Android App（Jetpack Compose）。 |
| `docs/` | 需求、ADR、roadmap、devlog、研究報告、量測報告。 |

## 常用指令

```bash
./gradlew :core:jvmTest :bench:test          # 不需要 Android SDK
./gradlew :bench:installDist                 # 產生 bench/build/install/fishbench/bin/fishbench
./gradlew :androidApp:assembleDebug          # 需要 Android SDK
```

量測：

```bash
fishbench run --photos testdata/real --backend http://localhost:8000 \
  --species-list testdata/species-north-tw.txt --length-weight testdata/length-weight.csv \
  --out results/2026-12-02-baseline.jsonl
fishbench report --truth testdata/real/truth.csv --results results/2026-12-02-baseline.jsonl
```

## 授權與資料

程式碼採 MIT 授權。重量換算的係數來自 FishBase，限非商用。魚種名錄來自中研院台灣魚類資料庫（政府資料開放授權 1.0）。詳見 [docs/research/research-01-fish-id.md](docs/research/research-01-fish-id.md)。
