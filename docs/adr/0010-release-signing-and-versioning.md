# ADR-010：Android 的簽章、版本號與發布方式

- 狀態：採用（2026-12-30）。008、009 保留給同時進行的其他工作。

## 背景
App 還沒有裝到實機上。套件名稱和簽章金鑰在第一次安裝後就很難換：金鑰換了，舊版不能直接更新，要先移除。CI 做出來的 debug APK 每次用不同的臨時金鑰，所以前一次裝的不能用下一次的覆蓋。

## 決定
- **套件名稱**：正式版 `io.github.e4903180.fishingapp`，debug 版加上 `.debug`，兩個可以同時安裝。
- **金鑰**：由 tony 自己產生和保管，備份兩份。repo 只有讀取設定的程式：本機讀 `keystore.properties`（已忽略），CI 讀 `release` environment 的 secrets。沒有金鑰時，release 還是可以編譯，產出未簽章的 APK。
- **同一把金鑰用在直接安裝和 Google Play**：之後上架時，把這把金鑰的加密副本交給 Play App Signing，另外做一把上傳金鑰。這樣兩邊的版本才能互相更新。
- **versionCode** = git commit 數。歷史不完整（shallow clone）時，release 建置會直接失敗，避免做出號碼太小的版本。正式版只從 `main` 建置。
- **versionName** 採語意化版本，寫在 `gradle.properties` 的 `app.versionName`：
  - 修錯加 PATCH；新增功能加 MINOR；`1.0.0` 留給第一次公開發布。
  - 改版本號的那個 PR 合併後，才在 `main` 上打 `v0.1.0` 這種 tag。
- **發布**：`release.yml` 只能手動執行，只在 `main` 上跑，只產生簽好的 APK 和 AAB。不會建立 GitHub Release，也不會上傳商店，這兩件事都由 tony 決定。
- **授權檢查**：用 Licensee（Apache-2.0）檢查 App 的所有依賴。不是 Apache-2.0、MIT、BSD 的授權會讓 CI 失敗。
- **目標版本**：compileSdk 和 targetSdk 都是 36，因為 Google Play 從 2026-08-31 起要求新 App 至少是 36。AGP 因此升到 8.13.0。
- **R8** 先不開，第一次實機測試沒問題後再評估。

## 考慮過的選項
- 讓 Google 產生簽章金鑰：不怕弄丟，但自己做的 APK 跟 Play 版簽章不同，不能互相更新。
- 直接升到 target 37：Android 17 開始，target 37 的 App 連區網要多問使用者一次權限，而目前後端就在家裡的區網（ADR-007）。等後端搬到雲端再升。

## 後果
金鑰弄丟時，已安裝的 App 不能再更新，所以兩份備份一定要做，而且要驗證過。
