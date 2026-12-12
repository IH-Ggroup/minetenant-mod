# 商品状態のpoll(Server側)

Serverが商品状態を`minetenant-server.properties`の`hono.poll-interval-seconds`(2秒以上、既定3秒)ごとにHonoから取得し、`ProductCache` へ保存する。
取得先は `GET /api/v1/minecraft/stores/{storeId}/products`。tokenは`HonoApiClient`が付ける。

## 構成(`MinetenantServer/.../catalog/`)

| クラス | 役割 |
| --- | --- |
| `ProductCache` | 店舗ごとのimmutableな商品一覧。成功した店舗だけ丸ごと入れ替える |
| `HonoCatalogService`(既存の`CatalogService`) | 店舗1件の取得。pollerはこれをそのまま使う。結果は`CatalogResult` |
| `ProductPoller` | 1回分のpoll。全体で実行中フラグを1つ持ち、店舗は順番に取得する |
| `PollingLifecycle` | 定期実行の開始・停止・再開。`PollScheduler`を注入してfake clockでテストする |
| `ExecutorPollScheduler` | 本番用。schedule()ごとにdaemon threadを1本作り、停止でthreadも終了する。再起動後に再度scheduleできる |

## 動き

- 前回のpollが未完了なら、次のpollは何もしない(skip)。リクエストが積み上がらない。
- 店舗は順番に1件ずつ取得する。`HonoApiClient`の同時実行数(8)は購入POSTなどと共有しているため、枠を使い切らない。
- 店舗の供給元から消えた店舗は、cacheからも消す。

## 失敗時の扱い

| 結果(`CatalogResultCode`) | cache | ログ |
| --- | --- | --- |
| 成功 | その店舗を入れ替える。前回から変わったときだけinfo | info |
| `STORE_NOT_FOUND`(404) | その店舗を消す | warn |
| `SERVER_ERROR`・`TIMEOUT`・`UNKNOWN`・`INVALID_REQUEST` | 前回値を残す | warn |
| `UNAUTHORIZED`(401・403・503) | 前回値を残す | error |

応答のitemが1件でも不正(別店舗の商品・`price`がnull・未知のstatusなど)なら、`CatalogResultMapper.fromHono`がその店舗の応答全体を`UNKNOWN`にし、前回値を残す。

## 未対応

- 店舗の供給元は今はfixture(`Minetenantserver`)。#39で登録店舗に差し替える。
- cacheをClientへの配信に使うのは別Issue。今の`CatalogService`はfixtureのまま。
- tokenが未設定のときはpollを開始しない。
