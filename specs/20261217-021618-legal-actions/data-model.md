# Data Model: 合法手をサーバーが返す

## LegalActions（保存しない）

| 項目 | 型 | 打てる条件 | 値 |
|---|---|---|---|
| fold | 真偽 | 常に | - |
| check | 真偽 | `toCall == 0` | - |
| call | 額 | `toCall > 0` | `min(toCall, stack)`（追加で払う額） |
| bet | 範囲 | `currentBet == 0` かつ `stack >= BB` | `BB` 〜 `stack` |
| raise | 範囲 | `currentBet > 0`、`raiseOpen` または未行動、`cap >= minTo` | `minTo` 〜 `cap` |
| all_in | 額 | `cap <= currentBet`、`raiseOpen`、未行動のいずれか | `cap` |

- `toCall = max(currentBet - contributed, 0)`
- `cap = contributed + stack`
- `minTo = currentBet + max(currentBet, BB)`（`long` で計算する。`cap` を超える場合は `raise` を含めないので、あふれた値は返らない）

## 全体が null になる条件

`status` が `in_progress` でない、または手番の人がフォールド済み・オールイン・残り 0。

## 不変条件

- 含まれる操作は `ActionValidator` が受け付け、含まれない操作は拒否する。
- `bet` と `raise` は同時に含まれない。`check` と `call` は同時に含まれない。
