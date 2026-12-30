Config: recognizer=http:http://localhost:8000; backend={backend=0.1.0,bioclip=imageomics/bioclip-2+north-tw-52710035964}; weights={} minConfidence=0.8 maxOptions=3 markerMinSidePx=50.0 markerMaxSideRatio=1.15 markerSkew=sides+diagonals; speciesList=species-after.txt (1420); lengthWeight=none

# Benchmark report

Photos scored: 468 of 468 labelled, errors: 0

| Metric | Value | Target | Met |
|---|---|---|---|
| Species top-1 | 73.9% | ≥ 80.0% | no |
| Species top-3 | 90.0% | ≥ 95.0% | no |
| App names one species | 47.2% | - | - |
| Right when it does | 94.6% | - | - |
| Length median error (n=0) | - | ≤ 3.0% | - |
| Length p90 error | - | ≤ 8.0% | - |
| Weight median error (n=0) | - | ≤ 15.0% | - |
| Latency p50 | 1692 ms | - | - |
| Latency p90 | 1756 ms | ≤ 10000 ms | yes |

## Compared with baseline

Note: the baseline used a different config: RunConfig(type=config, recognizer=http:http://localhost:8000, analysis=weights={} minConfidence=0.8 maxOptions=3 markerMinSidePx=50.0 markerMaxSideRatio=1.15 markerSkew=sides+diagonals, speciesList=species-before.txt (670), lengthWeight=none)
Photos in both runs: 468. Baseline backend={backend=0.1.0,bioclip=imageomics/bioclip-2}

| Metric | Before | After | Change |
|---|---|---|---|
| top1 | 49.4% | 73.9% | better |
| top3 | 57.9% | 90.0% | better |
| confidentAccuracy | 79.2% | 94.6% | better |
| lengthMeasured | 0 | 0 | same |
| weightMeasured | 0 | 0 | same |
| lengthMedianRelErr | - | - | not_comparable |
| lengthP90RelErr | - | - | not_comparable |
| weightMedianRelErr | - | - | not_comparable |
| errors | 0 | 0 | same |
| latencyP90Ms | 885 | 1756 | same |

**Verdict: adopt** (better: top1, top3, confidentAccuracy)

---

# 說明：免費版（只用 BioCLIP 2）的魚種辨識

2026-12-30。沒有呼叫 Claude API，不需要金鑰，全部在 GitHub Actions 上跑。上面是評分用照片（`test`，468 張）的改前／改後結果，由 `fishbench` 產生。「App names one species」是 App 直接說出魚種、不問使用者的比例；「Right when it does」是這時候答對的比例。改前那一欄是舊的辨識方法配上新的信心規則；真正的舊版 App 一次都不會直接說出魚種。

## 結論

- 改進後，第一名答對約四分之三，前三名約九成。離目標（80%／95%）還差一點，但當作「列出前三名請使用者選」已經可用。
- App 有把握、直接說出魚種的照片約占一半，其中約 95% 是對的。
- 最有效的改動依序是：每種魚加參考照片、補齊候選清單。

## 照片

- 80 種北部釣魚對象魚（磯釣、岸釣、船釣、淡水），來源 iNaturalist 研究級觀察，授權 CC0／CC BY／CC BY-NC，共 928 張。
- **避開訓練資料**：BioCLIP 2 的訓練資料（TreeOfLife-200M）使用 2024-05-01 的 GBIF 快照，裡面有 iNaturalist 的照片，所以只取那天以後上傳的。一開始用舊工具抓的 60 張（多半是溪魚，沒有避開訓練資料）第一名答對 68.3%，跟這份報告不能直接比。
- 調整用 460 張、評分用 468 張，同一位拍攝者只會在其中一邊。所有設定都只看調整用照片決定。
- 每種魚在每一邊最多 6 張，所以單一魚種的數字只能看趨勢。

## 逐步改進（調整用照片，460 張）

| 步驟 | 第一名 | 前三名 | 採用 |
|---|---|---|---|
| 原本的做法 | 49.6% | 57.4% | |
| 候選清單 670 → 1,420 種 | 55.0% | 70.7% | 是 |
| ＋照片同時看「裁中間」和「整張壓成正方形」 | 58.5% | 75.7% | 是 |
| ＋學名和英文俗名一起當提示詞、常見的魚略微加分 | 62.2% | 80.4% | 是 |
| ＋改用 GBIF 的學名（模型訓練時用的名字） | 65.0% | 84.1% | 是 |
| ＋每種魚最多 10 張參考照片（528 種、5,031 張） | 75.2% | 90.4% | 是 |
| 用參考照片微調分類權重 | 73.0% | 90.4% | 否，沒有比較好 |
| 只用可商用的參考照片（398 張） | 33.5% | 43.5% | 否，照片太少 |
| 提示詞加上「被釣起來的魚」等情境（跟清單那一步比） | 43.3% | 66.5% | 否 |

參考照片每種 1 張時沒有幫助，3 張時第一名 72.8%，8 張以上約 75%，再多加的效益會變小。

## 信心門檻

在調整用照片上，門檻 0.8 時 App 會直接說出 43.3% 的照片，正確率 96.5%；評分用照片是 47.2% 和 94.6%。門檻越低，直接說出的越多，錯的也越多：0.6 時評分用照片是 67.5% 和 87.7%。先選 0.8，因為講錯比多問一次更糟（ADR-003 的精神）。

原本的規則看的是排名融合後的分數，只有一個辨識來源時，第一名和第二名永遠只差約 1.6%，所以改之前 App 一次都不會直接說出魚種。

## 錯在哪裡

評分用照片答錯 122 張：不同科 59 張、同屬 36 張、同科 27 張。看過最有把握卻答錯的 24 張調整用照片後，分成幾類：

1. **近似種**，看照片本來就難分：藍圓鰺／竹筴魚、花腹鯖／白腹鯖、小鱗瓜子鱲／瓜子鱲、黑鯛／太平洋棘鯛、赤鯮／魬鯛、黃姑魚／白姑魚。
2. **分類本身有爭議**：日本帶魚和白帶魚在 GBIF 是同一種；大口黑鱸在 iNaturalist 拆成 *Micropterus salmoides* 和 *M. nigricans*；鯉在 iNaturalist 拆成 *Cyprinus carpio* 和 *C. rubrofuscus*。這些算答錯，但對釣客來說不算錯。
3. **照片看不清楚**：遠處的水花、混在魚群裡、魚屍腐爛。這跟釣到魚後拍的照片差很多。
4. **拍法**：一次拍很多條魚，或整條長形魚（灰海鰻、帶魚）盤在桶子裡。

標註為「死魚」的照片（最接近漁獲照）第一名 71.9%，其他照片 74.6%。台灣拍的照片第一名 81.9%，比國外的高。

## 這份數字的限制

- 開源照片只當快速檢查，最後還是要用 tony 自己的漁獲照片（ADR-005）。
- 80 種魚都在候選清單裡，也幾乎都有參考照片，因為清單就是照這 80 種補的。釣到清單外的魚，App 一定會答錯。
- iNaturalist 的標註由社群鑑定，也可能有錯。
- 參考照片多為 CC BY-NC，所以產生的分類資料限非商用。
- 沒有量體長和重量：照片裡沒有參考物，而且目前找魚頭魚尾仍要靠 Claude。

## 接下來最值得做的

1. 用 tony 的真實照片再量一次。
2. 把分類有爭議的種合併顯示（例如「帶魚屬」），不要讓使用者在兩個分不出來的學名之間選。
3. 近似種改列辨識特徵給使用者看（例如魬鯛背鰭有長絲），由使用者選。

## 重現方法

照片：Actions「Fetch open test set」run 52693229532；特徵 run 52695379201；參考照片 run 52699902335；分類資料 run 52710035964；本報告「Benchmark (open photos)」run 52710316284（`split=test`、`baseline_ref=main`）。Artifact 保留 90 天。
