# 研究報告 02：釣點分析的資料來源、法規與釣點（2026-12-30）

## 1. 資料來源

| 用途 | 來源 | 授權與限制 | 第一版 |
|---|---|---|---|
| 浪、海面高度 | [Open-Meteo Marine](https://open-meteo.com/en/docs/marine-weather-api) | [免費版限非商用](https://open-meteo.com/en//terms)，每天 10,000 次以內，CC BY 4.0。官方註明潮汐不適合沿岸航行 | 使用 |
| 風、天氣、日出日落 | [Open-Meteo Forecast](https://open-meteo.com/en/docs) | 同上 | 使用 |
| 潮汐表 | [氣象署 F-A0021-001](https://www.cwa.gov.tw/Data/data_catalog/4-3-2.pdf) | 需要授權碼，每天更新，涵蓋未來一個月 | 接口寫好，等金鑰 |
| 水深 | [GEBCO](https://www.gebco.net/data-products/gridded-bathymetry/terms-of-use) | 公有領域，要標示出處，不可用於航行或海上安全 | 未接 |
| 物種紀錄 | GBIF、TaiBIF | 這次沒有查證授權 | 未接 |
| 地圖圖磚 | [OpenStreetMap](https://operations.osmfoundation.org/policies/tiles/) | 要標示出處、設定專屬 User-Agent，不能預先下載 | 不使用 |

## 2. 能不能釣

- **漁港**：漁港法第 18 條原則上禁止在漁港採捕，只有公告的區段例外。新北市開放 [12 處](https://fishery.ntpc.gov.tw/cht/index.php?code=list&ids=159)，颱風警報、長浪警戒，或風力 8 級且浪高 6 公尺以上時暫停。
- **開放釣點清單**：[海保署](https://www.oca.gov.tw/ch/home.jsp?id=676&parentpath=0%2C296%2C370%2C674&mcustomize=ocamaritime_view.jsp&dataserno=202602060001)，截至 115-01-29。
- **東北角 17 處危險區域**：[現行規定](https://admin.taiwan.net.tw/fapi/AttFile?type=AttFile&id=19352)。颱風警報，或風力 8 級且浪高 6 公尺以上時禁止進入。1～3 月和 11～12 月要穿救生衣和防滑鞋。
- **北海岸 9 處危險區域**：[115-02-02 公告](https://gazette.nat.gov.tw/EG_FileManager/eguploadpub/eg032022/ch06/type1/gov50/num12/Eg.pdf)。禁入條件相同，靠近岸邊要穿救生衣。
- **禁止釣魚**：[野柳保育區](https://www.ntpc.gov.tw/ch/home.jsp?id=e8ca970cde5c00e1&dataserno=eec63715cd8c0665be0ab2e8013407ca)、[潮境保育區核心區](https://www.klcg.gov.tw/tw/economy/2627-278188.html)。
- **可能會變**：新北市 2026 年 6 月預告擴大貢寮、萬里、瑞芳的保育區，[草案維持開放岸邊垂釣](https://bluetrend.media/new-taipei-marine-protected-area-enforcement/)，還沒定案。

### 還沒確認的地方
- 漁業署「全國漁港垂釣資訊」這次讀不到。八斗子、烏石、蕃薯寮、永安、竹圍和基隆港預約用的是 DudeFishinG 整理的二手資料，App 裡有標明。
- 大里海蝕平台：海保署列為開放，二手資料說大里漁港北側是保育區核心區、禁止釣魚。App 標成要自己確認。
- 富貴角、鼻頭角、龍洞、馬崗、南雅、北關這些磯釣場，沒查到明文允許，也沒查到明文禁止。
- 火炎山觀光坪、鶯歌石、大香蘭、小香蘭在海保署清單上，但沒有查到可靠的位置，所以沒收錄。桶盤堀漁港曾在 113-11-14 暫停開放，也先不收。

## 3. 魚種與釣法
季節來自新聞、市府網站和釣友紀錄，屬於北部整體，不是單一釣點。沒有來源寫出月份的魚，App 顯示「月份不明」。每一筆的來源在釣點 JSON 裡。釣點類型對應的釣法是本專案依一般釣法整理的。

## 4. 還沒做的驗證
開發用的雲端環境連不到 Open-Meteo、氣象署、GEBCO 和 GBIF，所以**還沒有用真實預報跑過**。解析程式是照官方文件寫的，測試用自製資料。在能上網的電腦上執行：

```bash
./gradlew :bench:installDist
F=bench/build/install/fishbench/bin/fishbench
$F spots --spots androidApp/src/main/assets/spots-north-tw.json --out results/spots.jsonl
$F tide --truth docs/benchmarks/tide-truth-2026-12-30.csv --out docs/benchmarks/tide-open-meteo.md
```

第二個指令會比較模型潮汐和氣象署公布的瑞芳、萬里潮汐表（12/30～1/3，共 38 筆），用來決定模型潮汐能不能繼續顯示。
