Config: recognizer=fixture:fixture.jsonl; weights={} minLeadRatio=1.3 maxOptions=3 markerMinSidePx=50.0 markerMaxSideRatio=1.15 markerSkew=sides+diagonals; speciesList=none; lengthWeight=length-weight.csv (1)

# Benchmark report

Photos scored: 144 of 144 labelled, errors: 0

| Metric | Value | Target | Met |
|---|---|---|---|
| Species top-1 | 100.0% | ≥ 80.0% | yes |
| Species top-3 | 100.0% | ≥ 95.0% | yes |
| Length median error (n=88) | 0.5% | ≤ 3.0% | yes |
| Length p90 error | 3.9% | ≤ 8.0% | yes |
| Weight median error (n=88) | 1.6% | ≤ 15.0% | yes |
| Latency p50 | 0 ms | - | - |
| Latency p90 | 0 ms | ≤ 10000 ms | yes |

## Compared with baseline

Note: the baseline used a different config: RunConfig(type=config, recognizer=fixture:fixture.jsonl, analysis=weights={} minLeadRatio=1.3 maxOptions=3 markerMinSidePx=50.0 markerMaxSideRatio=1.15, speciesList=none, lengthWeight=length-weight.csv (1))

| Metric | Before | After | Change |
|---|---|---|---|
| top1 | 100.0% | 100.0% | same |
| top3 | 100.0% | 100.0% | same |
| lengthMedianRelErr | 0.8% | 0.5% | same |
| lengthP90RelErr | 6.8% | 3.9% | better |
| weightMedianRelErr | 2.4% | 1.6% | better |
| errors | 0 | 0 | same |

**Verdict: adopt** (better: lengthP90RelErr, weightMedianRelErr)

## 說明

- 改了什麼：檢查參考卡是否拍得太斜時，除了比四個邊，也比兩條對角線。沿對角線方向傾斜時，標記會變成四邊等長的菱形，原本的檢查完全看不出來。
- 測資：`tools/synthetic_tilt_fixture.py` 產生的 144 筆**合成**資料（真的 ArUco 偵測，加上已知長度 300 mm 的魚），不是真實照片。這份只驗證幾何計算，魚種那兩列沒有意義，也不能取代 tony 的真實照片（ADR-005）。
- 判定裡沒有顯示的代價：可以量到體長的張數從 108 降到 88，因為太斜的照片改成請使用者重拍（ADR-003）。

| 傾斜角度 | 改前：量到的張數／最大誤差 | 改後：量到的張數／最大誤差 |
|---|---|---|
| 0–10° | 48/48，0.8% | 48/48，0.8% |
| 20° | 24/24，3.3% | 24/24，3.3% |
| 30° | 20/24，7.2% | 16/24，6.4% |
| 40° | 12/24，13.8% | 0/24 |
| 50° | 4/24，23.3% | 0/24 |
