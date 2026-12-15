# Contract: current_hand

## GET /v1/games/{id}?viewer_index=N

`players[N]` に `current_hand` が加わる。他の座席は `null`。

フロップ以降（`best_hand` と同形）:

```json
{ "rank": "OnePair", "kickers": ["A", "T", "8", "5"] }
```

プリフロップ:

```json
{ "kind": "suited", "ranks": ["A", "K"] }
```

`kind` は `pocket_pair` / `suited` / `offsuit`。`pocket_pair` の `ranks` は同じ値が 2 つ並ぶ。

`null` になる条件は [data-model.md](../data-model.md) を参照。

## WebSocket `/user/queue/hole-cards`

```json
{
  "tableId": "uuid",
  "seatIndex": 1,
  "hole": ["AS", "KH"],
  "current_hand": { "kind": "offsuit", "ranks": ["A", "K"] }
}
```

- 本人にだけ送る。ストリートが進むたび、フォールドとショーダウンのときも送る（値が無いときは `null`）。
- 全員向け `/topic/tables/{id}/game` には含めない。

## 互換性

追加項目のみで、既存の項目は変えない。`current_hand` を知らないクライアントは無視できる。
