# 建築job poll 設計(Issue #50)

## 目的
Webで頼まれた建築jobをServerがHonoからclaimし、重複を除いて検証前queueへ1件ずつ渡す。後続の検証(#53)・配置(#54)・ACK(#51)の入口になる。
API仕様は `minetenant-backend/develop/docs/api.md` の「Minecraft建築job」を正とする。

## やること / やらないこと
- やる: claim、DTO、重複排除、検証前queue、poll開始・停止、テスト
- やらない: NBT配置、ACK送信、記録の永続化、Honoからの座標などの受け入れ、Clientへの送信

## 制約
- claimすると処理側がなくてもattemptが増え、5回の期限切れで `LEASE_RETRY_EXHAUSTED` になる。
- claimはbodyなしのPOST。jobなしは `200 { "data": null }`。
- HTTP待ちでtickを止めない。lease tokenは通常log・例外message・`toString`に出さない。

## 検討した方式
1. **設定で有効にした時だけpollする(採用)**: 処理側ができる前にjobを消費しない。有効化の手間が1回ある。
2. 常にpollする: Issueの文面に最も近いが、処理側ができるまでjobが失敗扱いになる。

## 設計
### 開始条件
- 設定 `hono.build-job-poll-enabled`(初期値 `false`)が `true` で、tokenがある時だけ `SERVER_STARTED` で開始し、`SERVER_STOPPING` で停止する。
- 間隔は既存の `hono.poll-interval-seconds` を使う。
- 前回のclaimが終わっていなければ次回はskipする。停止後に届いた応答は反映しない。

### DTO
`BuildJob` は jobId, storeId, kind, targetLevel, templateId, leaseToken, leaseExpiresAt だけを持つ。
欠けた項目があるresponseはjobとして扱わず、logに残す。

### 受け取ったjobの扱い(jobIdで判定)
| 状態 | 扱い |
| --- | --- |
| 競合記録あり | queueに入れず、`SERVER_STATE_CONFLICT` の失敗結果にする |
| 適用済み | queueに入れず、新しいtokenで完了を報告し直す側へ渡す |
| queue内・処理中 | 新しいtokenと期限に差し替えるだけ |
| 未知 | 未知templateなら `TEMPLATE_NOT_AVAILABLE` の失敗結果、それ以外はqueueへ1回入れる |

- 許可するのは `initial_build` / 1 / `minetenant:store/lv1` と `level_upgrade` / 2 / `minetenant:store/lv2_upgrade` の組だけ。組が合わない場合も未知templateとする。
- lease期限はローカルで延長しない。
- 処理側がACKの確定を伝える口を用意する。completed確定は適用済みにする。failed確定は処理中から外すだけにし、Web retry後の再claimで再びqueueへ入れる。

### 差し替え口
適用済み・競合の記録と、ACKへ渡す結果の受け口はinterfaceにする。このIssueではメモリ上の仮実装。永続化とACKは #51・#54。
そのため、Server再起動をまたぐ重複防止はこのIssueでは効かない。

### エラー
401・403は、api.mdの「自動再送しない」に合わせてpollを止める(tokenは起動時に読むので、直してServerを再起動する)。
500・503・409・timeout・通信失敗は、logに残して次の間隔でやり直す。
claimの応答を失った場合は、lease切れ後の再配送で回収する。

### テスト
fakeで、data null、同じjobの再配送、failed→retry→新lease、completed・競合中の再配送、未知template、401・409・500・timeout、停止と再起動を確認する。

## 実装者に任せること
class分割、logの文言、`HonoApiClient` / `JsonCodec` を `data: null` に対応させる方法(既存の呼び出しの挙動は変えない)。
