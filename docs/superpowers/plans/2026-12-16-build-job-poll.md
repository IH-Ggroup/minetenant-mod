# 建築job poll Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 建築jobをHonoからclaimし、重複を除いて検証前queueへ1件ずつ渡す(Issue #50)。

**Architecture:** `HonoApiClient`に`data: null`を受けるbodyなしPOSTを足す。新package `buildjob` に、DTO・重複排除queue・pollerを置く。pollは設定で有効にした時だけ動かす。

**Tech Stack:** Java 21、Fabric (Minecraft 1.21.11)、Gson、JUnit 5、テスト用`com.sun.net.httpserver.HttpServer`

**Spec:** `docs/superpowers/specs/2026-12-16-build-job-poll-design.md`

## Global Constraints

- 作業directoryは`MinetenantServer/`。テストは`./gradlew test`。
- branchは`feature/50-build-job-poll`。**commit・pushは、する前にユーザーへ確認する。**
- commit messageは`<type>(<scope>): <subject>`の日本語。コメントは日本語、`LOGGER`と例外messageは英語。
- lease tokenとFabric tokenは、log・例外message・`toString`に出さない。
- claimは`POST /api/v1/minecraft/build-jobs/claim`、bodyなし。jobなしは`200 {"data":null}`。
- 設定keyは`hono.build-job-poll-enabled`、初期値`false`。間隔は`hono.poll-interval-seconds`。
- 許可する組: (`initial_build`, 1, `minetenant:store/lv1`)、(`level_upgrade`, 2, `minetenant:store/lv2_upgrade`)。
- 既存の呼び出し(`get` / `post` / `JsonCodec.decode`)の挙動は変えない。

## Review Focus

- token不一致(401・403)のまま3秒ごとに送り続けない(Task 3)。
- 項目が欠けたjob、`data`キーのない200をqueueへ入れない(Task 1・3)。
- Server停止後に届いた応答をqueueへ入れない(Task 3)。
- claimが同期的に例外を投げても、次の回が止まらない(Task 3)。
- 既存の設定ファイル(新keyなし)で起動できる(Task 4)。

---

### Task 1: bodyなしPOSTと`data: null`

**Files:**
- Modify: `src/main/java/com/minetenant/minetenantserver/http/JsonCodec.java`、`HonoApiClient.java`
- Test: `src/test/java/com/minetenant/minetenantserver/http/JsonCodecTest.java`、`HonoApiClientPostTest.java`

**Interfaces:**
- Produces:
  - `static <T> ApiResult<Optional<T>> JsonCodec.decodeNullable(String body, Type type)`
  - `<T> CompletableFuture<PostOutcome<Optional<T>>> HonoApiClient.postNullable(String path, String requestId, Class<T> type)`

- [ ] **Step 1: 失敗するテストを書く**
  - `dataがnullなら空`: `decodeNullable("{\"data\":null}", Item.class)` が`Success(Optional.empty())`。
  - `dataがあれば値`: `{"data":{"id":"a"}}` が`Success(Optional.of(new Item("a")))`。
  - `dataキーがなければ不正`: `{}`、`[]`、`x` が`Failure`で`INVALID_JSON`。
  - `postNullableはbodyなしで送りdata_nullを成功にする`: serverが受けたmethodが`POST`、bodyが0 byte、`X-Request-Id`が`req-1`。結果は`Success(Optional.empty())`。
  - `postNullableの失敗は区別する`: 401→`BusinessError`(status 401)、500→`Unknown`、200で`{}`→`Unknown(INVALID_JSON)`。
- [ ] **Step 2:** `./gradlew test --tests '*JsonCodecTest' --tests '*HonoApiClientPostTest'` → compile errorで失敗
- [ ] **Step 3: 実装する。** `post`のtoken確認・送信・outcome変換を内部methodにまとめて共用する。bodyなしは`BodyPublishers.noBody()`で、`Content-Type`は付けない。
- [ ] **Step 4:** 同じcommandがPASS
- [ ] **Step 5: (確認後)Commit** `feat(http): bodyなしPOSTとdata nullの受信に対応`

### Task 2: DTOと重複排除queue

**Files:**
- Create: `src/main/java/com/minetenant/minetenantserver/buildjob/`の`BuildJob.java`、`BuildFailureCode.java`、`BuildResult.java`、`BuildResultSink.java`、`BuildJobRecords.java`、`InMemoryBuildJobRecords.java`、`PendingBuildQueue.java`
- Test: `src/test/java/com/minetenant/minetenantserver/buildjob/PendingBuildQueueTest.java`

**Interfaces:**
- Produces:
  - `record BuildJob(String jobId, String storeId, String kind, int targetLevel, String templateId, String leaseToken, String leaseExpiresAt)`、`boolean isComplete()`(文字列がすべて非blankで`targetLevel > 0`)。`toString`は`leaseToken`を`****`にする。
  - `enum BuildFailureCode { TEMPLATE_NOT_AVAILABLE, PLOT_NOT_REGISTERED, PLOT_NOT_READY, WORLD_APPLY_FAILED, SERVER_STATE_CONFLICT }`
  - `record BuildResult(String jobId, String leaseToken, BuildFailureCode failureCode)`、`failureCode == null`は完了。`toString`はtokenを伏せる。
  - `interface BuildResultSink { void submit(BuildResult result); }`
  - `interface BuildJobRecords { boolean isApplied(String jobId); void markApplied(String jobId); boolean hasConflict(String jobId); void markConflict(String jobId); }`
  - `PendingBuildQueue(BuildJobRecords records, BuildResultSink sink)`
    - `OfferResult offer(BuildJob job)`: `enum OfferResult { QUEUED, LEASE_REPLACED, APPLIED, CONFLICT, UNKNOWN_TEMPLATE }`
    - `Optional<BuildJob> take()`: 先頭を処理中へ移して返す
    - `Optional<BuildJob> find(String jobId)`: queue内・処理中の最新のlease
    - `void confirmCompleted(String jobId)` / `void confirmFailed(String jobId)`: ACKが200になった後に#51が呼ぶ
    - `void clear()`: queueと処理中を空にする(記録は残す)

`offer`の判定順は、競合記録 → 適用済み → queue内・処理中 → templateの組 → queueへ追加。競合ならqueue内・処理中からも外す。queueは受け取り順。methodはすべて`synchronized`。

- [ ] **Step 1: 失敗するテストを書く**(sinkは`List<BuildResult>::add`)
  - `未処理jobは1回だけ入る`: `offer`が`QUEUED`、同じjobの再`offer`が`LEASE_REPLACED`。`take`は1件で、2回目は空。
  - `再配送は新しいtokenと期限に差し替える`: queue内と処理中の両方で、`find`が新tokenと新期限を返し、`take`は増えない。
  - `completed確定後の再配送は適用しない`: `take`→`confirmCompleted`→新tokenで`offer`が`APPLIED`。sinkは`(jobId, 新token, null)`。`take`は空。
  - `failed確定後のretryは再びqueueへ入る`: `take`→`confirmFailed`→新tokenで`offer`が`QUEUED`。
  - `競合中のjobはworld処理しない`: `markConflict`済みなら`CONFLICT`で、sinkは`SERVER_STATE_CONFLICT`。queue内のjobに競合が付いた後の再配送でも`take`は空。
  - `未知templateは失敗結果にする`: templateId `minetenant:store/lv9`、および`initial_build`/2/`minetenant:store/lv1`が`UNKNOWN_TEMPLATE`で、sinkは`TEMPLATE_NOT_AVAILABLE`。
  - `lv2の増築は受け付ける`: `level_upgrade`の組が`QUEUED`。
  - `clear後は同じjobが再び入る`: `QUEUED`→`clear`→`QUEUED`。
  - `toStringにtokenを出さない`: `BuildJob`と`BuildResult`の`toString`がtoken文字列を含まない。
- [ ] **Step 2:** `./gradlew test --tests '*PendingBuildQueueTest'` → compile errorで失敗
- [ ] **Step 3: 上のInterfacesどおり実装する。**
- [ ] **Step 4:** 同じcommandがPASS
- [ ] **Step 5: (確認後)Commit** `feat(build): 建築jobのDTOと重複排除queueを追加`

### Task 3: BuildJobPoller

**Files:**
- Create: `src/main/java/com/minetenant/minetenantserver/buildjob/BuildJobPoller.java`
- Modify: `src/main/java/com/minetenant/minetenantserver/catalog/ExecutorPollScheduler.java`
- Test: `src/test/java/com/minetenant/minetenantserver/buildjob/BuildJobPollerTest.java`

**Interfaces:**
- Consumes: Task 1の`postNullable`、Task 2の`PendingBuildQueue`、既存の`catalog.PollScheduler`
- Produces:
  - `BuildJobPoller(Supplier<CompletableFuture<PostOutcome<Optional<BuildJob>>>> claim, PendingBuildQueue queue, PollScheduler scheduler, Duration interval)`
  - `static Supplier<CompletableFuture<PostOutcome<Optional<BuildJob>>>> claimFrom(HonoApiClient client)`(requestIdは毎回`UUID.randomUUID()`)
  - `void start()` / `void stop()`
  - `ExecutorPollScheduler(String threadName)`。引数なしは今の`minetenant-product-poll`のまま。

動き: `start`は即時に1回claimし、以後intervalごと。前回が未完了ならskip。`stop`後に届いた応答は捨てる(`ProductPoller`のepochと同じ方式)。`BusinessError`の401・403はerrorを出して自分で`stop`し、次の`start`まで送らない。その他の失敗は次の回へ(詳細logは`HonoApiClient`が出す)。`isComplete()`がfalseのjobはwarnを出して捨てる。job関係のlogはjobId・storeId・`OfferResult`だけ。

- [ ] **Step 1: 失敗するテストを書く**(claimは未完了の`CompletableFuture`を手動で完了するfake。schedulerはtaskを手動実行するfake)
  - `data_nullは何もしない`
  - `jobをqueueへ入れる`、`同じjobの再配送でも1件`
  - `claim中は次を送らない`: 未完了のままtickしても呼び出しは1回。
  - `401と403でpollを止める`: scheduleがcancelされ、tickしても呼び出しが増えない。`start`し直すと再開する。
  - `失敗は次の回でやり直す`: `BusinessError(409)`、`Unknown(SERVER_ERROR)`、`Unknown(TIMEOUT)`、`NotSent(AUTH_UNAVAILABLE)`の後、次のtickで再claim。
  - `claimが例外でも次の回は動く`: 同期throwと例外完了の両方。
  - `項目が欠けたjobは捨てる`: `leaseToken`がnullのjobで`take`が空。
  - `停止後の応答は反映しない`: claim中に`stop`→完了しても`take`は空。scheduleはcancel済み。
  - `再開できる`: `stop`→`start`で即時claimし、jobが入る。
- [ ] **Step 2:** `./gradlew test --tests '*BuildJobPollerTest'` → compile errorで失敗
- [ ] **Step 3: 実装する。**
- [ ] **Step 4:** 同じcommandがPASS
- [ ] **Step 5: (確認後)Commit** `feat(build): 建築jobのpollerを追加`

### Task 4: 設定・Server接続・docs

**Files:**
- Modify: `src/main/java/com/minetenant/minetenantserver/config/HonoConfig.java`、`HonoConfigLoader.java`、`Minetenantserver.java`、`../README.md`
- Create: `../docs/build-job-poll.md`
- Test: `src/test/java/com/minetenant/minetenantserver/config/HonoConfigLoaderTest.java`

**Interfaces:**
- Consumes: Task 2・3
- Produces: `HonoConfig.buildJobPollEnabled()`、`Minetenantserver.getBuildQueue()`(#53が使う)

- [ ] **Step 1: 失敗するテストを書く**
  - `建築pollは未指定なら無効`: keyなしでfalse。生成されたtemplateから読んでもfalse。
  - `建築pollを有効にできる`: `true`でtrue。
  - `建築pollの値が不正ならエラー`: `yes`で`HonoConfigException`(messageにkey名)。
- [ ] **Step 2:** `./gradlew test --tests '*HonoConfigLoaderTest'` → compile errorで失敗
- [ ] **Step 3: 実装する。** `HonoConfig`の末尾に`boolean buildJobPollEnabled`を足し、今の5引数constructorは`false`で残す(既存テストを変えない)。templateに説明コメントと`hono.build-job-poll-enabled=false`を足す。
- [ ] **Step 4: `Minetenantserver`へ接続する。** `InMemoryBuildJobRecords`と、jobId・failureCodeをlogに出すだけのsink(#51で差し替えるとコメント)でqueueを作る。`SERVER_STARTED`で`buildJobPollEnabled() && hasToken()`の時だけ`start`。`SERVER_STOPPING`で`stop`と`queue.clear()`。
- [ ] **Step 5: docsを書く。** `build-job-poll.md`は`product-poll.md`の形で、有効化の方法、重複排除の表、失敗時の扱い、未対応(記録の永続化・ACK・消費側がないまま有効にすると約5分で`LEASE_RETRY_EXHAUSTED`)を書く。READMEの設定表に1行足す。
- [ ] **Step 6:** `./gradlew build` → `BUILD SUCCESSFUL`
- [ ] **Step 7: (確認後)Commit** `feat(build): 建築jobのpollを設定で有効にできるようにする`(specとplanも含める)
