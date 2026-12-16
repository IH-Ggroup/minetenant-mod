# 購入結果不明時の再試行の設計(#48)

## 目的

購入POSTの結果が不明(`UNKNOWN`)のとき、同じ `productId` と同じ `requestId` で安全に再確認する。新しい取引は作らない。

## 範囲

- やること: Serverの再試行、保留操作の保存期間と終了条件、**切断・再起動をまたいだ同じ `requestId` の保持(Server/Clientとも永続化)**、Clientの再試行の結び付け、障害テスト
- やらないこと: 無限retry、WebSocket、複数商品の一括購入
- 避けること: Server tokenをClientやpacketへ渡す、再試行で新しい `requestId` を作る

## 前提

- #46([PR 87](https://github.com/IH-Ggroup/minetenant-mod/pull/87))と #47([PR 90](https://github.com/IH-Ggroup/minetenant-mod/pull/90))が必要。未マージの間は #46 のブランチから作業ブランチを作る。
- Hono の結果照会API `GET /api/v1/minecraft/purchases/requests/{requestId}`(backend #69)は、`docs/api.md` で契約が確定している。backend側の実装(#68のPOST、#69のGET)は未完了なので、実Honoでの確認は完了後に行う。それまでは fake の `PurchaseService` でテストする。
- 契約の手順に従い、結果不明のときは**まず有限回のGETで確認し、それでも不明なら同じbody・同じ `requestId` でPOSTを再送する**。新しい `requestId` へは切り替えない。

## 現状の問題

`PurchaseRequestController` は、timeoutや例外を `UNKNOWN` として「完了」扱いで残す。同じ `requestId` を再送しても、保存した `UNKNOWN` を返すだけでHonoへ確認に行かない。結果不明のまま確定できない。

## 方式の比較

| 案 | 内容 | 判断 |
|---|---|---|
| A. Server内で自動再試行 | `PurchaseRetryService` が `UNKNOWN` のときだけ、同じ `requestId` でGETで照会し、不明ならPOSTを再送する。Clientは待つだけ | **採用**。tokenがServerに閉じ、Clientの連打と切り離せる |
| B. Clientが再試行を要求 | `UNKNOWN` を受けたClientが再送する | 連打と区別しにくい。Serverは補助にとどめる |
| C. 併用 | A に加え、上限到達後にClientの手動再確認を許す | A の上限到達後に限り、手動の再確認を許す(下記) |

## 分担

| 部品 | 責務 |
|---|---|
| `PurchaseRetryService`(Server) | `PurchaseService` を包む。`UNKNOWN` のときだけ、有限回・backoff付きで同じ `requestId` をGETで照会し、不明ならPOSTを再送する。`HonoApiClient` にGETを追加する |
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

### 再試行の手順(1サイクル)

1. 同じ `requestId` でGET(結果照会)を、有限回・backoff付きで行う。
2. GETで取引が見つかれば(200)、その結果で確定する。
3. GETが404の間は「取引なし」と断定しない。POSTがcommit前の場合も404になり得るため、`Unknown` と同じく次の再試行へ回す。
4. GETの上限に達しても不明なら、同じbody・同じ `requestId` でPOSTを**1回**再送する。冪等なので、同じ取引を返すだけで新しい取引は作らない。
5. POSTの応答が `Success` なら `ACCEPTED`、`BusinessError` ならその結果で確定する。まだ `Unknown` なら `GAVE_UP` で止まる。

GETの応答も、`requestId` と `productId` が元の操作と一致しなければ破棄して `UNKNOWN` とする。GETの401・409(未連携)などの業務errorはPOSTと同じ分類で扱う。

## 回数・backoff・保存期間

値は定数にする。数値は**初期案**で、確認時に決める。

| 項目 | 初期案 |
|---|---|
| 1回のPOSTのtimeout | 10秒(現状どおり) |
| 再試行の回数 | GETを最大3回、その後にPOST再送を1回(最初のPOSTと合わせて合計5リクエスト) |
| backoff | GETの間隔を1秒、2秒、4秒(上限8秒。短いjitterを加える) |
| 1操作の合計時間 | 約40秒を上限にする。超えたら止める |
| 完了記録の保存期間 | 確定してから10分 |
| 未解決操作の保存期間 | 結果が分かるまで残す。Honoの`requestId`保持期間(TTL)はBackend #68/#69で決まるまで未定。**決まるまで自動では `EXPIRED` にしない** |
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
- `GAVE_UP` の操作は、同じ `requestId` と同じ `productId` の再確認要求に限り、もう1サイクルだけ再試行する。再確認は1操作につき1回までとする(無限retryにしないため)。**実装**: 結果不明(`UNKNOWN`)で完了した記録を `GAVE_UP` として扱い、再確認の使用済みを記録に持つ。使用済みの記録は、保存した `UNKNOWN` を返す(「再確認できる状態」と「確定した `UNKNOWN`」を区別する)。
- `DONE` は完了から10分で消す。結果不明(`GAVE_UP`)の記録は時間では消さず、件数の上限でだけ古いものから消える。
- 未解決(`PENDING` / `RETRYING` / `GAVE_UP`)は**消さない**。切断・再起動をまたいで残し、結果が分かるかTTLを超えるまで同じ `requestId` で再確認できるようにする。新しい `requestId` を作らないので、Honoの冪等が効く。

## 終了条件

操作が終わるのは次のとき。

1. 確定した結果(`ACCEPTED` / 業務エラー)を得た
2. 再試行の上限に達し、`GAVE_UP` で止まった
3. 未解決のまま、Honoの冪等TTLを超えた(`EXPIRED`。購入履歴など別経路で確認する旨を表示する)。**TTLがAPI契約に明記されるまでは判定しない**

切断とServer停止では**終了しない**(下記)。

## Clientの結び付け

- 結果不明の間は、同じ `requestId` と `productId` を保持する。確定ボタンを連打しても、新しい `requestId` は作らず、保持中の操作を待つ。
- 未解決の操作は、config dir内に、接続先Server・player UUIDごとに分けてファイルへ保存する(`requestId`・`productId`・作成時刻だけ。原子的に更新し、tokenは含めない)。切断・Client再起動後も残る。
- 再接続したら、保存した操作を同じ `requestId` で再確認要求として送る。確定するまで、同じ商品の確定は同じ `requestId` で確認し直す。別の商品を確定した場合は、古い操作を手放して新しい `requestId` を作る(`EXPIRED` が決まるまで、利用者が他の商品を買えなくなるのを避けるため)。
- 確認し直しで `UNAVAILABLE`・`BUSY`・`AUTH_FAILED` を受けても、元の購入の結果は分からないので、保持と保存を続ける。新しい操作の最初の要求でこれらを受けた場合は、購入されていないので保持しない。
- `UNKNOWN` を受けた後の「再確認」は、保持している同じ `requestId` を送る。商品を変えて確定した場合だけ、新しい `requestId` を作る。
- 待っていない `requestId` の応答は無視する(#45から変更なし)。

## 切断・再起動と誤結合の防止

Honoの冪等は同じ `requestId` の再送にだけ効く。そのため、切断・再起動をまたいでも**同じ `requestId` を保ち続ける**。

- 操作の鍵は「player UUID + `requestId`」。別playerや別の購入の結果は混ざらない。
- **Clientが切断**: Clientは未解決の操作を保存したまま残す。Serverは再試行を続け、結果をregistryに保存する。再接続後にClientが同じ `requestId` を送ると、保存した結果(確定済みならその結果)を返す。
- **Server再起動**: registryの未解決操作を、world save内の `data/minetenant/pending-purchases.json` へ保存する(原子的に書き換える。内容は player UUID・`requestId`・`productId`・状態・試行回数・作成時刻。tokenは含めない)。起動時に読み込み、結果不明の操作として残す。Clientが同じ `requestId` を再送したときに、再確認(GET照会→POST再送)を行う(Serverが起動時に自動で再送することはしない)。再起動で失われた処理中の操作も、結果不明として扱う。ファイルが壊れていたらログに出し、該当の操作は破棄せず別名で退避する。
- **結果の確認方法**: 先にGET(結果照会)で確認し、不明なら冪等POSTを同じ `requestId` で再送する(契約の手順)。どちらも同じ取引を取得するだけで、新しい取引は作らない。GETはProduct・Transaction・店舗pointsを更新しない。
- 再試行の応答を受けたとき、`requestId` と `productId` が元の操作と一致しなければ破棄し、`UNKNOWN` とする(#46の `matches` と同じ)。
- Server側の保存が失われた場合(ファイル削除など)も、Clientが保存した同じ `requestId` を再送すれば、Honoの冪等で同じ取引を取得できる。

## ログと秘密情報

- Server tokenはServerだけが持つ。packet・Client・logに出さない。
- logは英語で、`requestId` と試行回数だけを出す。`productId` 以外の購入内容やtokenは出さない。

## テスト

障害テストは、fake の `PurchaseService`(または `HonoApiClient` のモック)と、差し替え可能な時計・schedulerで行う。実時間は待たない。

- 1回目が `Unknown`、GETが200で、`ACCEPTED` になる(応答消失・取引成立済み)
- GETが404のあとで200になる(commit前の404を取引なしと断定しない)
- GETが上限まで404/不明なら、同じbodyでPOSTを1回だけ再送する
- GETの応答が別の `requestId`・`productId` なら破棄する
- 応答が遅延してtimeoutし、再試行で確定する
- 再試行は同じ `requestId`・同じ `productId` を使う(毎回比較する)
- `BusinessError` と `NotSent` は再試行しない
- 上限(3回)に達したら `UNKNOWN` で止まり、それ以上送らない
- 連打しても、serviceへ届く `requestId` は1つ
- `GAVE_UP` の後の再確認は1回だけ再試行する
- 再試行の応答が別の `requestId`・`productId` なら破棄する
- 切断後も、Serverは再試行を続け、再接続したClientが同じ `requestId` で結果を受け取る(新しい `requestId` を作らない)
- 取引成立後に応答が消えて切断し、再接続後の再確認で同じ取引を取得する
- Serverを再起動しても、未解決操作が同じ `requestId` で再開される
- registryファイルが壊れていても起動でき、操作を退避する
- Clientを再起動しても、保存した `requestId` で再確認する
- 未解決の操作は保存期間で消えない(`EXPIRED` はTTLが契約に明記されてから)
- 完了記録は保存期間を過ぎたら消え、上限を超えたら古い完了から消える
- 別playerが同じ `requestId` を使っても混ざらない

2クライアントでの手動確認と、Hono側で応答を落とす試験(staging)も行う。

## 確認が必要な点

Issueの指示どおり、実装前にこの設計と障害テストを @kaketo113 と確認する。特に次を決める。

1. GET→POST再送の2段でよいか。GETの404(commit前)を `Unknown` 扱いで再試行する扱いでよいか(契約は確定済み、backend #68・#69は実装中)
2. 再試行の回数・backoff・保存期間の数値、registry・Clientの保存ファイルの置き場所
3. `GAVE_UP` 後の手動の再確認を許すか
4. Honoの冪等が、`requestId` のTTLをどれだけ保証するか(保存期間はそれ以下にする)

### 確認結果(PR 96、kaketo113)

1. GET→POSTの2段でOK。GETの404は不明扱いで再試行する。
2. GET最大3回(1/2/4秒+jitter)と同じ `requestId` でのPOST再送1回は初期値でOK。完了結果は10分、未解決の操作はHonoのTTLが決まるまで保持する。
3. `GAVE_UP` 後の手動再確認は、同じ `requestId`・`productId` で1回だけ許可する。
4. 現在の `docs/api.md` に `requestId` の保持期間はない。Backend #68/#69でTTLと `EXPIRED` の条件を決めて契約に明記する。それまでは自動で `EXPIRED` にしない。
5. 保存先は、Serverが world save 内の `data/minetenant/pending-purchases.json`、Clientが config dir 内で接続先Serverとplayer UUIDごとに分ける。原子的に更新し、tokenは保存しない。
