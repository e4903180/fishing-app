# 簽章金鑰與正式版建置（tony 操作）

金鑰只由你產生和保管。**不要貼到聊天裡，也不要放進 repo。** 為什麼這樣設計，見 [ADR-010](../adr/0010-release-signing-and-versioning.md)。

## 1. 產生金鑰（只做一次）

需要 JDK 17 以上（Android Studio 內建也可以）。在 repo **外面** 開一個資料夾，然後執行：

```
keytool -genkeypair -v -storetype PKCS12 -keystore fishing-app-release.jks -alias fishing-app -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=fishing-app"
```

- 會問你一組密碼，至少 6 個字元，建議用密碼管理器產生一組長的。金鑰和檔案共用這一組密碼。
- 憑證內容會跟著 APK 公開，所以 `CN` 只寫 App 名稱，不寫本名。
- 有效期約 27 年，符合 Google Play 要求的「2033-10-22 之後才到期」。

## 2. 備份兩份，並且驗證

| 份數 | 放哪裡 | 內容 |
|---|---|---|
| 原始檔 | 平常用的電腦，repo 外面 | `fishing-app-release.jks` |
| 備份 1 | 隨身碟或外接硬碟，平常不插著 | `.jks` |
| 備份 2 | 密碼管理器的附件，或加密的雲端硬碟 | `.jks` |

密碼存在密碼管理器，不要跟隨身碟放在一起。GitHub 的 secret 存進去後就讀不出來，**不算備份**。

對三個檔案各跑一次，SHA256 指紋必須完全相同：

```
keytool -list -v -keystore <檔案路徑> -alias fishing-app
```

把指紋記下來。指紋是公開資訊，可以貼給我，之後用來確認 APK 是用這把金鑰簽的。

- [ ] 原始檔可以打開
- [ ] 備份 1 可以打開，指紋相同
- [ ] 備份 2 可以打開，指紋相同

## 3A. 在自己的電腦上建置（最單純，金鑰不離開電腦）

在 repo 根目錄建立 `keystore.properties`（已經在 `.gitignore` 裡）：

```
storeFile=/完整路徑/fishing-app-release.jks
storePassword=你的密碼
keyAlias=fishing-app
```

Windows 的路徑也用斜線，例如 `C:/keys/fishing-app-release.jks`。然後：

```
git switch main
git pull
./gradlew :androidApp:assembleRelease      # APK，直接安裝用
./gradlew :androidApp:bundleRelease        # AAB，上架 Google Play 用
```

APK 在 `androidApp/build/outputs/apk/release/androidApp-release.apk`。如果檔名是 `...-unsigned.apk`，代表沒有讀到金鑰設定。

## 3B. 在 GitHub Actions 上建置（選用）

好處是不用裝 Android Studio。代價是 GitHub 會保存一份金鑰，而且 **repo 是公開的，登入 GitHub 的人都能下載建置出來的 APK**（保留 7 天）。不想讓別人拿到 APK 的話，用 3A。

1. repo 的 **Settings → Environments → New environment**，名稱填 `release`。
2. **Deployment branches and tags** 選 **Selected branches and tags**，只加 `main`。
3. 在這個 environment（不是整個 repo）新增三個 secret：

   | 名稱 | 內容 |
   |---|---|
   | `ANDROID_KEYSTORE_BASE64` | `.jks` 轉成 base64 的文字 |
   | `ANDROID_KEYSTORE_PASSWORD` | 金鑰密碼 |
   | `ANDROID_KEY_ALIAS` | `fishing-app` |

   把 base64 複製到剪貼簿，不會留下檔案：
   - macOS：`base64 -i fishing-app-release.jks | pbcopy`
   - Windows PowerShell：`[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\fishing-app-release.jks")) | Set-Clipboard`
4. **Actions → Signed release build → Run workflow**，分支選 `main`。
5. 跑完後看 Summary 裡的 SHA-256 指紋，跟你記下來的一樣才能用。

## 4. 發新版本的檢查表

- [ ] 改 `gradle.properties` 的 `app.versionName`，合併到 `main`，CI 都是綠燈
- [ ] 建置，核對指紋
- [ ] 裝到自己的手機，直接覆蓋舊版，設定還在
- [ ] 決定要不要公開（GitHub Release 或 Google Play），這一步不能復原
- [ ] 打 tag：`git tag v0.1.0 && git push origin v0.1.0`

## 金鑰出事時

| 狀況 | 怎麼辦 |
|---|---|
| 電腦壞了 | 用備份還原，再補一份新的備份 |
| 三份都不見 | 只能換新金鑰，已安裝的人要先移除再裝。已經上架且用 Play App Signing 的話，Google 那邊還有簽章金鑰，只要重設上傳金鑰 |
| 金鑰或密碼外流 | 馬上告訴我，刪掉 GitHub 的 secret，再決定怎麼換金鑰 |
