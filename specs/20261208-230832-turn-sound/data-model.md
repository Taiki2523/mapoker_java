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
| `initialized` | 最初に `game` を観測したか。false の間は鳴らさず記録のみ |
| `prevActive` | 前回の `isMyTurn && status === 'in_progress' && !isSpectator` |

### 状態遷移

`prevActive=false` かつ `active=true` かつ `initialized=true` かつ `enabled=true` のときだけ再生する。それ以外は再生しない。
