# Google Play 上架要求與差距

查證日期：2026-12-30，來源是 Google 官方頁面。上架前要再查一次。

## 建議

1. **現在**：用自己的金鑰簽 APK，直接裝到手機。不用帳號，也不用錢。
2. **只想自己和幾個朋友用**：申請 Android Developer Console 的「有限發布」帳號，免費，最多 50 台裝置。
3. **作品集要放商店連結**：後端搬到雲端，並完成下面的待辦，再付 US$25 開 Google Play 個人帳號。

2 和 3 是不同的帳號，之後不能直接升級，要重開帳號再轉移套件名稱。所以如果確定會上 Google Play，就跳過 2。

## 現行要求與目前狀態

| 要求 | 現在的規定 | 我們的狀態 |
|---|---|---|
| 目標版本 | 2026-08-31 起，新 App 和更新都要 target API 36 以上（[來源](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en)） | ✅ 36 |
| 格式與簽章 | AAB，並使用 Play App Signing；可以用自己的簽章金鑰（[來源](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en)） | ✅ 建置支援，金鑰等 tony 產生 |
| 開發者帳號 | 註冊費 US$25，付一次，要驗證身分。**個人帳號會公開法定姓名、國家和開發者 email**；有收費的話，連完整地址都會公開（[來源](https://support.google.com/googleplay/android-developer/answer/13628312?hl=en)） | ⬜ tony 決定 |
| 上架前測試 | 2023-11-13 後開的個人帳號，要先做封閉測試：至少 12 個人連續參加 14 天，才能申請正式版（[來源](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)） | ⬜ 要找 12 個人 |
| 隱私權政策 | 商店頁和 App 裡都要有連結，網址要公開，不能是 PDF（[來源](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en)） | ✅ [privacy-policy.md](../privacy-policy.md)，「關於」裡有連結 |
| 上傳前的告知與同意 | 在 App 裡明確告知，由使用者主動按同意；接第三方 AI 也適用（同上） | ✅ 第一次上傳前會問 |
| 加密傳輸 | 個人資料要用 HTTPS 等現代加密方式傳輸（同上） | ❌ 目前允許 HTTP（ADR-007） |
| 資料安全表單 | 要申報收集和分享的資料；只在內部測試的 App 不用（[來源](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en)） | ✅ 草稿在下面 |
| AI 生成內容 | 用 AI 生成內容的 App 要能在 App 裡檢舉（[來源](https://support.google.com/googleplay/android-developer/answer/13985936?hl=en)）。[適用範圍](https://support.google.com/googleplay/android-developer/answer/14094294?hl=en)沒有明講「看圖後輸出說明文字」算不算 | ⚠️ 建議做一個「回報結果有誤」按鈕 |
| 內容分級 | 沒有分級的 App 不能上架（[來源](https://support.google.com/googleplay/android-developer/answer/17134731?hl=en)） | ⬜ 在 Play Console 填問卷 |

## 不經過 Google Play 也會碰到的新規定

Google 正在推行[開發者驗證](https://support.google.com/android-developer-console/answer/16561738?hl=en)：沒有登記的 App，之後不能在有 Google 認證的 Android 手機上直接安裝。

- 2026-09-30 先從巴西、印尼、新加坡、泰國開始，[2027 年 1 月起逐步擴大到全球](https://developer.android.com/blog/posts/android-developer-verification-2027)，並且會涵蓋所有安裝來源。官方沒有寫台灣是哪一天。
- 用 USB（adb）安裝不受影響，所以你自己的手機一定裝得了。
- 沒登記的 App 還能用「進階流程」安裝，但[第一次要等一天](https://developer.android.com/developer-verification/guides/faq?hl=en)。
- [有限發布帳號](https://support.google.com/android-developer-console/answer/17131204?hl=en)：免費，不用身分證件，最多 50 台裝置。

## 上架前一定要完成的事

1. **後端搬到雲端，走 HTTPS**，並關掉 App 的明文連線。
2. **後端加上存取控制和用量上限。** 現在 `/analyze` 沒有驗證，公開後任何人都能花你的 Claude 額度，每張約 US$0.04（[setup-tony.md](../setup-tony.md) 的估算，還沒有實測）。這也會決定 App 能不能免費開放給大家用。
3. 「後端網址」欄位改成進階設定，一般使用者不會有自己的後端。
4. 隱私權說明補上雲端後端的位置、保存時間和聯絡方式。
5. 確認 FishBase 係數的處理方式（見 [third-party-licenses.md](../third-party-licenses.md)）。
6. 商店素材：512×512 圖示已經有了（[icon-512.png](../store/icon-512.png)），還缺 1024×500 主題圖片和手機截圖。

## 資料安全表單草稿

以「雲端後端、不保存照片」為前提。後端改了，這裡就要跟著改。

| 問題 | 回答 | 理由 |
|---|---|---|
| 有沒有收集或分享使用者資料？ | 有收集 | 照片會離開手機 |
| 資料類型 | 照片 | App 沒有要求定位權限。照片的 EXIF 可能有地點，**上架前最好在 App 端清掉**，不然大概率要申報位置 |
| 是否只做暫時處理？ | 否 | 後端只在記憶體處理，但 Anthropic 會保存最多 30 天，保守填「否」 |
| 有沒有分享給第三方？ | 沒有 | Anthropic 是代為處理的服務供應商，符合表單的例外。上架前要重看 Anthropic 的條款再確認 |
| 必填還是選填？ | 選填 | 使用者自己決定要不要上傳 |
| 用途 | App 功能 | |
| 傳輸有加密嗎？ | 完成待辦 1 後才能填「有」 | |
| 可以要求刪除嗎？ | 收集後 90 天內自動刪除，符合表單的條件 | |

## 商店文字草稿

**名稱**：漁獲辨識

**簡短說明**：拍一張漁獲照片，看看是什麼魚、有多長。

**完整說明**：

> 拍下或選一張漁獲照片，App 會列出可能的魚種。沒把握時會給你幾個選項，不會硬猜。
>
> 在魚旁邊放一張印出來的參考卡或量魚尺，就能估算體長。
>
> 需要網路。照片會上傳到辨識服務，第一次使用前會先徵求你的同意。
>
> 辨識結果由 AI 產生，可能會認錯，請不要用來判斷魚能不能吃或有沒有毒。

重量估算、釣點分析做好並量測過之後再加上去。
