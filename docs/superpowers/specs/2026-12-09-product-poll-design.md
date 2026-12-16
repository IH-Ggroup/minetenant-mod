# 商品状態のpoll設計(#49)

## 目的
Serverが商品状態を2〜3秒ごとにHonoから再取得し、Server cacheへ保存する。Hono停止中は最後に成功した値を残す。

## ゴール
- 2.5秒間隔で、重複せずpollする。
- availableからsoldへの変更が反映される。
- 失敗中は最後の正常値を保つ。
- Server停止時にschedulerも終了する。

## ノンゴール
建築jobのpoll、GUIへのpush通知、WebSocket、Clientへの配信をcacheへ切り替えること。

## 制約
- 取得先は `GET /api/v1/minecraft/stores/{storeId}/products`。tokenは`HonoApiClient`が付ける(Clientへ渡さない)。
- `HonoApiClient`の同時実行数上限(8)は購入POSTなどと共有する。pollで枠を使い切らない。
- ログと例外メッセージは英語。

## 方式(決定済み)
- 全体skip: poll全体で実行中フラグを1つ持ち、前回が未完了なら次回は何もしない。
- 店舗は順番に1件ずつ取得する(同時実行数を圧迫しない)。
- cacheは店舗単位のimmutableスナップショット。成功した店舗だけ入れ替える。
- 検討して採用しなかった案: 店舗ごとに独立してpoll。遅い店舗の影響は避けられるが、今は店舗数が少なく実装が増えるため見送り。

## 私の判断(要確認)
- 間隔は2.5秒。`Clock`/schedulerを注入してfake clockでテストする。
- 店舗の供給元は`Supplier<Set<String>>`。今はfixture、#39のあとに登録店舗へ差し替える。
- 404 `MINECRAFT_STORE_NOT_FOUND`: その店舗のcacheを消す(確定した結果のため)。
- 500・timeout・認証失敗: 前回値を残し、ログだけ出す(認証失敗はerror)。

## フェーズ
1. `ProductCache`
2. `ProductPoller`(1回分のpoll、skip、失敗時の値保持)
3. `PollingLifecycle`(開始・停止・再開、fake clock)
4. `Minetenantserver`への組み込みとdocs
5. サブエージェントによるセルフレビュー
