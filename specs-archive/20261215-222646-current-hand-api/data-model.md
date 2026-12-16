# Data Model: current_hand

永続化するデータはない。レスポンスと通知に載る値だけを定義する。

## CurrentHand（値オブジェクト、ドメイン）

| 項目 | 型 | 説明 |
|---|---|---|
| rank | HandRank | 役。コミュニティ 3 枚以上のときだけ |
| kickers | List&lt;Rank&gt; | キッカー。`best_hand` と同じ意味。rank と対 |
| kind | PreflopKind | `pocket_pair` / `suited` / `offsuit`。プリフロップのときだけ |
| ranks | List&lt;Rank&gt; | 高い方が先の 2 つ。kind と対 |

- rank と kind は同時に存在しない。使わない項目は出力しない。
- 評価入力はホールカード（2 枚）とコミュニティカード（0〜5 枚）。ホールが 2 枚に満たない場合は値を作らない。
- ロイヤルフラッシュは `STRAIGHT_FLUSH` として評価される。

## 返す条件

| 条件 | current_hand |
|---|---|
| `in_progress`、本人が未フォールド、`viewer_index` が本人 | 値あり |
| 折りたたみ後、観戦者、`viewer_index` 未指定、`showdown` / `finished` | `null` |

## 載る場所

- `GET /v1/games/{id}`: `players[viewer_index].current_hand`（他の座席は常に `null`）
- WebSocket `/user/queue/hole-cards`: `HoleCardsPayload.current_hand`（本人宛のみ）
- `GameBroadcastPayload`（全員向け）: 載せない
