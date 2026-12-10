# Data Model: 手番通知サウンド

サーバー側のデータ変更はない（DB・API 変更なし）。

## サウンド設定（ブラウザ `localStorage`）

| キー | 型 | 既定 | 検証 |
|---|---|---|---|
| `enabled` | boolean | `false` | boolean 以外は既定値 |
| `volume` | number | `0.5` | 0〜1 に丸める。数値以外は既定値 |

保存先キー: `mapoker_turn_sound`（JSON）。

## 手番通知の状態（メモリ上、保存しない）

| 項目 | 説明 |
|---|---|
| `initialized` | ゲームと自席が確定した状態を観測済みか。初回は記録のみ |
| `prevActive` | 前回の `isMyTurn && status === 'in_progress' && !isSpectator` |
| `prevStreet` | 前回観測した API の `game.street` |

### 状態遷移

観測済みでサウンドが有効かつ今回が通知対象の場合、前回が通知対象外だったか、前回と今回の両方で `game.street` を取得できて値が異なれば 1 回再生する。観測値はサウンド無効時も更新する。ゲームまたは自席が未確定になったら前回の観測値を破棄する。
