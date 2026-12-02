# ADR-004：repo 結構，以及 Android 模組依 SDK 自動加入

- 狀態：採用（2026-12-02）

## 背景
tony 上一個 App 的經驗是：把核心邏輯放共用模組，再配一個桌面量測工具，是投資報酬最高的決定。雲端開發環境沒有 Android SDK，也連不到 Google Maven。

## 決定
- `core/`：Kotlin Multiplatform，目標是 jvm 和 iosArm64、iosSimulatorArm64（打包成 `FishCore` framework 給 SwiftUI 用）。只依賴 kotlinx-serialization。
- Android App 使用 `core` 的 jvm 版本。等需要 Android 專屬的 API 時，再在 core 加 androidTarget（新的 ADR）。
- `bench/`：JVM CLI，`fishbench run` 和 `fishbench report`。
- `settings.gradle.kts` 只在找得到 Android SDK 時，才把 `:androidApp` 加進建置（看 ANDROID_HOME、ANDROID_SDK_ROOT，或 local.properties 的 sdk.dir）。沒有 SDK 的機器也能跑 core 和 bench 的測試。
- 後端和 App 共用同一份 `AnalyzeResponse` 合約（`core/api`）。

## 後果
在雲端環境改到 Android 的程式碼時，只能靠 CI 驗證。iOS 只在 macOS 上編譯。
