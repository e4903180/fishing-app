# fishing-app 給 Claude 的規則

- 跟 tony 溝通一律用繁體中文（台灣用語）。程式碼、commit message、程式註解用英文。
- 不碰畫面的邏輯放 `core/`（Kotlin Multiplatform）。App 和 `bench/` 都呼叫 `CatchAnalyzer.analyze`，不要在平台端另寫一份規則。
- 每個會影響結果的改動，都要用 `fishbench` 量改前／改後。只要有任一指標變差就不採用（`Compare.verdict`）。報告存到 `docs/benchmarks/`，開頭要有 Config 那一行。
- 真實照片、標註、金鑰不准進 git。`testdata/` 和 `results/` 已經被忽略。
- 每個技術決策寫一條 ADR 放在 `docs/adr/`，編號只增不減；被取代的 ADR 要標上狀態。每天做的事寫進 `docs/devlog.md`。
- 沒有參考物或沒把握時，App 要問使用者，不要用猜的（ADR-003）。
- 不使用 AGPL 套件（例如 Ultralytics YOLO）。新增依賴前先確認授權。
- 公開發布、刪除檔案、對外發訊息之前，一定先問 tony。
- PR：CI 綠燈後用 merge commit 合併，不用 squash。
