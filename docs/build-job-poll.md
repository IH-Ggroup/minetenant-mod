# 建築jobのpoll(Server側)

ServerがHonoから建築jobをclaimし、重複を除いて検証前queueへ入れる。建物の配置とACKはまだ行わない。
取得先は `POST /api/v1/minecraft/build-jobs/claim`(bodyなし)。API仕様は `minetenant-backend` の `docs/api.md` を参照。

## 有効化

`minetenant-server.properties` の `hono.build-job-poll-enabled=true` と、環境変数 `MINETENANT_FABRIC_SERVER_TOKEN` の両方が必要。
間隔は `hono.poll-interval-seconds`。初期値は `false`。

> **処理側(#51・#53・#54)がそろうまで有効にしないこと。** claimしたjobはACKされないと60秒ごとに再配送され、
> 5回で `LEASE_RETRY_EXHAUSTED`(約5分)になり、店主のWeb再試行が必要になる。

## 構成(`MinetenantServer/.../buildjob/`)

| クラス | 役割 |
| --- | --- |
| `BuildJobPoller` | 定期claim。前回が未完了ならskip、停止後の応答は捨てる |
| `BuildJob` | claimで受けるDTO。`toString`はlease tokenを伏せる |
| `PendingBuildQueue` | jobIdで重複を除くqueue。`take`で処理中へ移し、ACK確定後に`confirmCompleted` / `confirmFailed`を呼ぶ |
| `BuildJobRecords` | 適用済みと競合の記録。今は`InMemoryBuildJobRecords` |
| `BuildResultSink` | 結果の受け口。今はログに出すだけ |

## 受け取ったjobの扱い

| 状態 | 扱い |
| --- | --- |
| 競合記録あり | queueに入れず、`SERVER_STATE_CONFLICT`の結果にする |
| 適用済み | queueに入れず、新しいtokenで完了の結果にする |
| queue内・処理中 | 新しいtokenと期限に差し替える |
| 未知のtemplate | `TEMPLATE_NOT_AVAILABLE`の結果にする |
| 上記以外 | queueへ1回だけ入れる |

lease期限はServer側で延長しない。

## 失敗時の扱い

| 結果 | 扱い |
| --- | --- |
| 401・403 | pollを止める。tokenを直してServerを再起動する |
| 500・503・409・timeout・通信失敗 | 次の間隔でやり直す |
| 項目が欠けたjob | 捨ててwarnを出す |

## 未対応

- 適用済み・競合の記録はメモリ上だけで、Server再起動をまたぐ重複防止は効かない(#51・#54)。
- ACKの送信(#51)、建築前の検証(#53)、配置(#54)。
