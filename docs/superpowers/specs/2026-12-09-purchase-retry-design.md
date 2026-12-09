# 購入結果不明時の再試行の設計(#48)

## 目的

購入POSTの結果が不明(`UNKNOWN`)のとき、同じ `productId` と同じ `requestId` で安全に再確認する。新しい取引は作らない。

## 範囲

- やること: Serverの再試行、保留操作の保存期間と終了条件、Clientの再試行の結び付け、障害テスト
- やらないこと: 無限retry、WebSocket、複数商品の一括購入、記録の永続化
- 避けること: Server tokenをClientやpacketへ渡す、再試行で新しい `requestId` を作る

## 前提

- #46([PR 87](https://github.com/IH-Ggroup/minetenant-mod/pull/87))と #47([PR 90](https://github.com/IH-Ggroup/minetenant-mod/pull/90))が必要。未マージの間は #46 のブランチから作業ブランチを作る。
- Hono #69 に結果照会APIがあるかは未確認。**要確認**。無ければ、契約済みの冪等POSTを同じ `requestId` で再送する(この設計の既定)。

## 現状の問題

`PurchaseRequestController` は、timeoutや例外を `UNKNOWN` として「完了」扱いで残す。同じ `requestId` を再送しても、保存した `UNKNOWN` を返すだけでHonoへ確認に行かない。結果不明のまま確定できない。

## 方式の比較

| 案 | 内容 | 判断 |
|---|---|---|
| A. Server内で自動再試行 | `PurchaseRetryService` が `UNKNOWN` のときだけ、同じ `requestId` でPOSTを再送する。Clientは待つだけ | **採用**。tokenがServerに閉じ、Clientの連打と切り離せる |
| B. Clientが再試行を要求 | `UNKNOWN` を受けたClientが再送する | 連打と区別しにくい。Serverは補助にとどめる |
| C. 併用 | A に加え、上限到達後にClientの手動再確認を許す | A の上限到達後に限り、手動の再確認を許す(下記) |

## 分担

| 部品 | 責務 |
|---|---|
| `PurchaseRetryService`(Server) | `PurchaseService` を包む。`UNKNOWN` のときだけ、有限回・backoff付きで同じ `requestId` を再送する |
| `PendingPurchaseRegistry`(Server) | 保留操作を持つ。現在の `PurchaseRequestController` の `pending`/`completed` を切り出す |
| `PurchaseRequestController` | 検証と重複判定。保留操作は registry に任せる |
| `PurchasePacketClient`(Client) | 結果不明の間は同じ `requestId` を保持し、新しい `requestId` を作らない |

## 再試行の対象

`PostOutcome` のうち、再試行するのは `Unknown`(timeout、送信後の切断、5xx、本文が不正)だけ。

| 結果 | 再試行 | 理由 |
|---|---|---|
| `Success` | しない | 確定 |
| `BusinessError` | しない | Honoが応答した確定済みのエラー |
| `NotSent` | しない | 送っていないので二重実行にならない。`UNAVAILABLE` などをそのまま返す |
| `Unknown` | **する** | 処理されたかどうか分からない |

再試行の応答が `Success` なら、同じ取引の結果として `ACCEPTED` を返す。`BusinessError` が返ればその結果で確定する。Honoが冪等なので、取引成立後に応答が消えても同じ取引を取得できる。

## 回数・backoff・保存期間

値は定数にする。数値は**初期案**で、確認時に決める。

| 項目 | 初期案 |
|---|---|
| 1回のPOSTのtimeout | 10秒(現状どおり) |
| 再試行の回数 | 最大3回(最初のPOSTと合わせて4回) |
| backoff | 1秒、2秒、4秒(上限8秒。短いjitterを加える) |
| 1操作の合計時間 | 約40秒を上限にする。超えたら止める |
| 保留操作の保存期間 | 結果が確定または上限到達してから10分 |
| 上限 | playerごとに保留1件、完了20件、全体1,000件(#45と同じ) |

## 状態

1つの操作(player UUID + `requestId`)は次の状態をたどる。

```
PENDING ──確定──→ DONE(ACCEPTED / 業務エラー)
   │
   └─Unknown→ RETRYING ──確定──→ DONE
                  │
                  └─上限到達→ GAVE_UP(UNKNOWN、止まる)
```

- `RETRYING` の間、Clientには「確認中」のまま待たせる(`PurchaseAccepted` は返さない)。
- `GAVE_UP` は `UNKNOWN` を返して止まる。**自動では再送しない**。
- `GAVE_UP` の操作は、同じ `requestId` と同じ `productId` の再確認要求に限り、もう1サイクルだけ再試行する。再確認は1操作につき1回までとする(無限retryにしないため)。
- `DONE` / `GAVE_UP` は保存期間を過ぎたら消す。消えた後の再送は新規扱いになるが、Honoが冪等なので二重購入にならない。

## 終了条件

操作が終わるのは次のとき。

1. 確定した結果(`ACCEPTED` / 業務エラー)を得た
2. 再試行の上限に達し、`GAVE_UP` で止まった
3. playerが切断した(下記)
4. Serverが停止した

## Clientの結び付け

- 結果不明の間は、同じ `requestId` と `productId` を保持する。確定ボタンを連打しても、新しい `requestId` は作らず、保持中の操作を待つ。
- `UNKNOWN` を受けた後の「再確認」は、保持している同じ `requestId` を送る。商品を変えて確定した場合だけ、新しい `requestId` を作る。
- 待っていない `requestId` の応答は無視する(#45から変更なし)。

## 切断と誤結合の防止

- 操作の鍵は「player UUID + `requestId`」。別playerや別の購入の結果は混ざらない。
- Clientが切断したら、Clientの保持は破棄する。Serverは再試行を続けず、操作を終了条件3で終える。再接続後は新しい `requestId` になるため、前の購入とは結び付かない。
- 再試行の応答を受けたとき、`requestId` と `productId` が元の操作と一致しなければ破棄し、`UNKNOWN` とする(#46の `matches` と同じ)。
- Server再停止で記録が消えた場合は、Honoの冪等に任せる。

## ログと秘密情報

- Server tokenはServerだけが持つ。packet・Client・logに出さない。
- logは英語で、`requestId` と試行回数だけを出す。`productId` 以外の購入内容やtokenは出さない。

## テスト

障害テストは、fake の `PurchaseService`(または `HonoApiClient` のモック)と、差し替え可能な時計・schedulerで行う。実時間は待たない。

- 1回目が `Unknown`、2回目が `Success` で、`ACCEPTED` になる(応答消失)
- 応答が遅延してtimeoutし、再試行で確定する
- 再試行は同じ `requestId`・同じ `productId` を使う(毎回比較する)
- `BusinessError` と `NotSent` は再試行しない
- 上限(3回)に達したら `UNKNOWN` で止まり、それ以上送らない
- 連打しても、serviceへ届く `requestId` は1つ
- `GAVE_UP` の後の再確認は1回だけ再試行する
- 再試行の応答が別の `requestId`・`productId` なら破棄する
- Clientが切断したら再試行を止め、次の購入に結び付かない
- Serverの停止で再試行を止める
- 保存期間を過ぎた記録は消え、上限を超えたら古い完了から消える
- 別playerが同じ `requestId` を使っても混ざらない

2クライアントでの手動確認と、Hono側で応答を落とす試験(staging)も行う。

## 確認が必要な点

Issueの指示どおり、実装前にこの設計と障害テストを @kaketo113 と確認する。特に次を決める。

1. Hono #69 に結果照会APIがあるか。無ければ冪等POSTの再送でよいか
2. 再試行の回数・backoff・保存期間の数値
3. `GAVE_UP` 後の手動の再確認を許すか
4. Honoの冪等が、`requestId` のTTLをどれだけ保証するか(保存期間はそれ以下にする)
