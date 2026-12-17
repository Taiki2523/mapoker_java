# Contract: `legal_actions`

`GameResponse` の追加項目。ゲーム取得、アクション送信などの応答、WebSocket `/topic/tables/{id}/game` で同じ値を返す。閲覧者によって変わらない。対象は `current_player` の席。

```json
"legal_actions": {
  "fold": true,
  "call": { "amount": 100 },
  "raise": { "min": 200, "max": 1000 },
  "all_in": { "amount": 1000 }
}
```

- 打てない操作はキーを出力しない。進行中でなければ `legal_actions` は `null`。
- `call.amount`: 追加で払う額。
- `bet.min` / `bet.max` / `raise.min` / `raise.max` / `all_in.amount`: そのストリートの合計拠出額。`POST /v1/games/{id}/actions` の `amount` にそのまま使える。
- `bet` は `current_bet` が 0 で、そのストリートの既拠出額と残りスタックの合計が BB 以上の場合に含める。`bet.min` は BB、`bet.max` はその合計額とする。
- `fold` / `check`: `amount` は 0 を送る。
