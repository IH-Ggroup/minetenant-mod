# 商品状態のpoll(#49) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Serverが2.5秒ごとに店舗別の商品一覧をHonoから取得し、店舗単位のimmutable cacheへ保存する。失敗中は最後の正常値を保つ。

**Architecture:** 純Javaの `ProductCache`(店舗単位のスナップショット)、取得元 `ProductFetcher`(Hono実装は `HonoProductFetcher`)、1回分のpoll `ProductPoller`(全体で実行中フラグ1つ・店舗は順番に取得)、定期実行 `PollingLifecycle`(`PollScheduler`を注入してfake clockでテスト)に分ける。

**Tech Stack:** Java 21 / Fabric / Gson / JUnit 5(`MinetenantServer`)

**Spec:** `docs/superpowers/specs/2026-12-09-product-poll-design.md`

## Global Constraints

- ブランチは `feature/49-product-poll`(`develop`から作成済み)。**commit・pushの前にユーザーへ確認する。**
- コメントと説明は日本語で簡潔に。ログと例外メッセージは英語。
- 取得先は `GET /api/v1/minecraft/stores/{storeId}/products`。tokenは `HonoApiClient` が付ける。ログにURL全体・本文・tokenを出さない。
- 間隔は2.5秒。前回が未完了なら次回は何もしない(全体で1つ)。店舗は順番に1件ずつ取得する。
- 404 → その店舗のcacheを消す。500・timeout・認証失敗・不正JSON → 前回値を残す(認証失敗はerrorログ)。
- 今回やらない: 建築job、GUIへのpush、WebSocket、`CatalogService`をcacheへ切り替えること。
- テスト: `MinetenantServer` で `./gradlew test`。パスの略記: `S` = `MinetenantServer/src/main/java/com/minetenant/minetenantserver/catalog`、テストは `src/test/java` の同じpackage。

## Review Focus

- `storeId` に `/`・`..`・空文字・65文字以上がある: Honoへ送らず失敗扱い(前回値を残す)。
- 店舗が0件(供給元が空): 何も取得せず、cacheも空になる。
- fetcherやsupplierが同期的に例外を投げる: 実行中フラグが残らず、次回のpollが動く。
- Honoの応答が遅い間に停止する: 停止後に遅れて完了した結果でcacheを更新しない。
- 応答のitemが不正(`price`がnull・負、`name`がnull): その店舗の応答全体を不正とし、前回値を残す。未知のstatus文字列は `SOLD`(購入できない扱い)。
- 供給元から消えた店舗: cacheからも消す。

---

### Task 1: ProductCache

**Files:**
- Create: `S/ProductCache.java`
- Test: `catalog/ProductCacheTest.java`

**Interfaces:**
- Produces: `public final class ProductCache`
  - `void put(String storeId, List<ProductSummary> products)` — `List.copyOf`で保持する。
  - `void remove(String storeId)`
  - `void retainStores(Set<String> storeIds)` — 含まれない店舗を消す。
  - `Optional<List<ProductSummary>> get(String storeId)` — 未登録は空。返す一覧はimmutable。
  - 内部は `volatile Map<String, List<ProductSummary>>` のcopy-on-write(読み手は常に一貫したスナップショットを見る)。

- [ ] **Step 1: Write the failing test** — `ProductCacheTest`: `putThenGet`、`getUnknownStoreIsEmpty`、`putReplacesWholeList`(AVAILABLE→SOLDに差し替わる)、`returnedListIsImmutable`(`assertThrows(UnsupportedOperationException)`)、`putCopiesInput`(元のListを変更しても影響しない)、`removeAndRetainStores`。
- [ ] **Step 2: Run** `./gradlew test --tests "*ProductCacheTest"` → FAIL(クラス未定義)。
- [ ] **Step 3: Implement `ProductCache`**(上記signature。書き込みは `synchronized` でmapを作り直して差し替える)。
- [ ] **Step 4: Run** 同じコマンド → PASS。
- [ ] **Step 5: Commit**(ユーザー確認後)`商品cacheを追加した`

---

### Task 2: ProductFetcher と HonoProductFetcher

**Files:**
- Create: `S/ProductFetcher.java`、`S/HonoProductFetcher.java`、`S/HonoProductSummary.java`(package-private record)
- Test: `catalog/HonoProductFetcherTest.java`

**Interfaces:**
- Consumes: `HonoApiClient.get(String, Type)`、`ApiResult`、`ApiError.Kind`、`ProductSummary`、`ProductStatus`。
- Produces:
  - `public interface ProductFetcher { CompletableFuture<ApiResult<List<ProductSummary>>> fetch(String storeId); }` — 例外ではなく結果型で完了する。
  - `public class HonoProductFetcher implements ProductFetcher`、コンストラクタ `HonoProductFetcher(HonoApiClient client)`。
  - `static boolean isValidStoreId(String)` — `[A-Za-z0-9_-]{1,64}`。不正なら通信せず `ApiResult.Failure(ApiError.of(Kind.INVALID_REQUEST))`。
  - `record HonoProductSummary(String id, String storeId, String name, Long price, String status)`。

- [ ] **Step 1: Write the failing test** — `HonoProductDetailServiceTest` と同じく `HttpServer` を使う。`requestsStorePathWithBearer`(`/api/v1/minecraft/stores/store-a/products` へ `Authorization: Bearer secret-token`)、`mapsAvailableAndSold`(`"available"`→AVAILABLE、`"sold"`→SOLD、`"weird"`→SOLD)、`emptyArrayIsSuccessWithNoItems`、`status404IsNotFoundKind`、`status500IsServerErrorKind`、`invalidItemFailsWholeResponse`(`price`がnull・負、`name`がnull → `INVALID_JSON`)、`invalidStoreIdIsNotSent`(`../x`・空・65文字でリクエスト0件、`INVALID_REQUEST`)。
- [ ] **Step 2: Run** `./gradlew test --tests "*HonoProductFetcherTest"` → FAIL。
- [ ] **Step 3: Implement** `fetch`。型は `TypeToken.getParameterized(List.class, HonoProductSummary.class).getType()`。変換で例外になる項目があれば `INVALID_JSON` の `Failure` にする(部分的な成功にしない)。
- [ ] **Step 4: Run** → PASS。
- [ ] **Step 5: Commit**(ユーザー確認後)`Honoから店舗別の商品一覧を取得するようにした`

---

### Task 3: ProductPoller

**Files:**
- Create: `S/ProductPoller.java`
- Test: `catalog/ProductPollerTest.java`(fake `ProductFetcher` を使う。手動で完了できる `CompletableFuture` を返す)

**Interfaces:**
- Consumes: `ProductFetcher`、`ProductCache`、`Supplier<Set<String>>`。
- Produces: `public final class ProductPoller implements AutoCloseable`
  - `ProductPoller(ProductFetcher fetcher, ProductCache cache, Supplier<Set<String>> stores)`
  - `void pollOnce()` — 非ブロッキング。実行中なら即return(skip)。店舗を順番に取得し、Successなら `cache.put`、`NOT_FOUND`なら `cache.remove`、それ以外は何もしない。開始時に `cache.retainStores(stores)`。全店舗が終わったら実行中フラグを下ろす。
  - `boolean isRunning()`
  - `close()` — 以降の `pollOnce` は何もしない。実行中の結果でcacheを更新しない。

- [ ] **Step 1: Write the failing test** — `updatesCacheAndReflectsAvailableToSold`(1回目AVAILABLE、2回目SOLD)、`pollsStoresSequentially`(最初の店舗が未完了の間、次の店舗は呼ばれない)、`skipsWhileRunning`(未完了中の2回目の `pollOnce` はfetchが増えない)、`resumesAfterCompletion`、`failureKeepsLastGoodValue`(`SERVER_ERROR`・`TIMEOUT`・`UNAUTHORIZED`・`INVALID_JSON`)、`notFoundRemovesStore`、`oneStoreFailureDoesNotBlockOthers`、`emptyStoresClearsCache`、`removedStoreIsRemovedFromCache`、`fetcherThrowingDoesNotStickRunningFlag`、`supplierThrowingDoesNotStickRunningFlag`、`closeWhileRunningDoesNotUpdateCache`。
- [ ] **Step 2: Run** `./gradlew test --tests "*ProductPollerTest"` → FAIL。
- [ ] **Step 3: Implement** — 実行中は `AtomicBoolean` の `compareAndSet`。店舗の順次取得は `thenCompose` で連鎖し、各店舗の例外は握りつぶして次へ進む(ログは英語、storeIdとKindだけ。認証系はerror、他はwarn)。
- [ ] **Step 4: Run** → PASS。
- [ ] **Step 5: Commit**(ユーザー確認後)`商品状態をpollしてcacheを更新するようにした`

---

### Task 4: PollingLifecycle と PollScheduler

**Files:**
- Create: `S/PollScheduler.java`、`S/ExecutorPollScheduler.java`、`S/PollingLifecycle.java`
- Test: `catalog/PollingLifecycleTest.java`(テスト内に `FakeScheduler`: `advance(Duration)` で登録済みRunnableを時間分だけ実行する)

**Interfaces:**
- Consumes: `ProductPoller.pollOnce()`、`close()`。
- Produces:
  - `public interface PollScheduler { AutoCloseable scheduleAtFixedRate(Runnable task, Duration period); }` — 返り値のcloseで定期実行を止める。
  - `ExecutorPollScheduler(ScheduledExecutorService)` — 実装。daemon threadの単一スレッド。`close()` でexecutorも `shutdownNow`。
  - `public final class PollingLifecycle`
    - `PollingLifecycle(ProductPoller poller, PollScheduler scheduler, Duration interval)`(通常は `Duration.ofMillis(2500)`)
    - `void start()` — 即時に1回 `pollOnce`、その後 `interval` ごと。二重startは無視。
    - `void stop()` — 定期実行と `poller` を止める。二重stopは安全。
    - `void resume()` — stop後に再開できる(`poller` も再度有効にする)。※実装のため `ProductPoller` に `reopen()` が必要なら Task 3 の signature に追加してよい(その場合 Task 3 のテストも足す)。

- [ ] **Step 1: Write the failing test** — `startPollsImmediatelyThenEveryInterval`(2.5秒進めるごとに1回)、`slowPollIsSkippedNotDuplicated`(遅延中に5秒進めても `fetch` は増えない)、`stopStopsPolling`、`stopTwiceIsSafe`、`resumeAfterStopPollsAgain`、`startTwiceIsIgnored`、`staleResultAfterStopDoesNotUpdateCache`。
- [ ] **Step 2: Run** `./gradlew test --tests "*PollingLifecycleTest"` → FAIL。
- [ ] **Step 3: Implement** 上記。
- [ ] **Step 4: Run** → PASS。
- [ ] **Step 5: Commit**(ユーザー確認後)`pollの開始・停止・再開を追加した`

---

### Task 5: Serverへの組み込みとdocs

**Files:**
- Modify: `MinetenantServer/src/main/java/com/minetenant/minetenantserver/Minetenantserver.java`(`fixtureProducts`の定義の後ろ)
- Create: `docs/product-poll.md`

**Interfaces:**
- Consumes: Task 1〜4の公開API。
- Produces: `Minetenantserver.getProductCache()`(今は誰も使わない。後続issueの配信用)。

- [ ] **Step 1: Implement** — `SERVER_STARTED` で `lifecycle.start()`、`SERVER_STOPPING` で `lifecycle.stop()` と `scheduler.close()`(`apiClient.close()`より前)。店舗の供給元は `fixtureProducts::keySet`(`// #39で登録店舗に差し替える`とコメント)。tokenが未設定ならpollを開始しない(警告ログは既存のものを流用)。
- [ ] **Step 2: Write `docs/product-poll.md`** — 構成表、全体skipの理由、失敗時の扱い(404のみcache削除)、同時実行数(8)を共有している注意、#39で差し替える箇所。
- [ ] **Step 3: Run** `./gradlew test` と `./gradlew build` → 全てPASS。
- [ ] **Step 4: 実機確認** — `./gradlew runServer`(または既存の手順)で起動し、ログにpollが出ること、停止でschedulerが終了することを確認する。Honoが無ければ、失敗ログが2.5秒間隔で出て前回値が残ることを確認する。
- [ ] **Step 5: Commit**(ユーザー確認後)`商品pollをServerに組み込んだ`

※ packet形式の変更はないので `mod_version` は上げない(`docs/version.md`に従い、PATCHにするかはユーザーに確認)。

---

### Task 6: サブエージェントによるセルフレビュー

- [ ] **Step 1:** 全タスク完了後、`Agent`(fresh)に、設計doc・この計画・`git diff develop...HEAD` を渡してレビューさせる。観点は「Review Focus」の6項目、完了条件4つ、`CLAUDE.md`のルール(日本語コメント・英語ログ)、同時実行数の圧迫、停止時のスレッド残り。
- [ ] **Step 2:** 指摘を重大度で分け、直すものは直してテストを再実行する。直さないものは理由を添えてユーザーへ報告する。
