# Data Model: last_action

## LastAction（ドメインの値）

| 項目 | 型 | 説明 |
|---|---|---|
| seq | int | アクション記録と同じ通し番号。ゲーム全体で単調増加 |
| playerIndex | int | 行動した座席 |
| type | ActionType | `fold` / `check` / `call` / `bet` / `raise` / `all_in`（`showdown` / `payout` は含まない） |
| amount | int | 実際の金額（下表） |

| type | amount |
|---|---|
| fold / check | 0 |
| call | このアクションで実際に出したチップ額 |
| bet / raise | そのストリートの合計額（raise-to） |
| all_in | そのストリートの合計額 |

## 保存

- `games.last_action`: jsonb、null 可。`{"seq":12,"player_index":1,"type":"call","amount":20}`
- `GameState.startHand` で null に戻る。
- 既存の行は null のまま（マイグレーションで値は入れない）。

## 返す条件

| 状態 | last_action |
|---|---|
| ハンドの最初の行動の前 | null |
| 行動の後 | その行動 |
| ショーダウン、配当の後 | 最後のプレイヤーの行動のまま |
| 新しいハンドの開始後 | null |
| オフライン卓 | null |
