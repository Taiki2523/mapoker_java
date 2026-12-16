# Contract: last_action

## GameResponse

```json
{
  "id": "uuid",
  "status": "in_progress",
  "last_action": { "seq": 12, "player_index": 1, "type": "call", "amount": 20 }
}
```

- `last_action` は `GET /v1/games/{id}`、`POST /v1/games/{id}/actions` の応答、WebSocket `/topic/tables/{id}/game` の `game` で同じ形式。
- 行動の前、新しいハンドの開始後、オフライン卓は `null`。
- `type`: `fold | check | call | bet | raise | all_in`
- `amount` の意味は [data-model.md](../data-model.md) を参照。

## 互換性

項目の追加のみ。既存の項目と `GET /v1/games/{id}/actions` は変えない。
