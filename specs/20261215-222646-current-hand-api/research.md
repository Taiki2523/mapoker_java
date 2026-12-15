# Research: 進行中の手札評価の API 化

## 1. 5〜7 枚の評価

- Decision: `HandEvaluator.evalBest(Card[])` を追加する。5〜7 枚から全 5 枚組み合わせを評価して最良を返す。
- Rationale: 既存の `eval7` は 7 枚固定でループ上限を直書きしており、フロップ・ターンでは使えない。`eval5` は再利用できる。
- Alternatives: 不足分をダミーカードで埋めて `eval7` を使う案は、評価結果を汚すため却下。

## 2. 本人宛通知の頻度

- Finding: `publishHoleCards` は `GameLifecycleService.startHand` だけで呼ばれる。ストリート進行では呼ばれない。
- Decision: `GameActionService` の状態配信と同じ箇所で本人宛通知も送る。
- Rationale: `GameBroadcastPayload` は全員共通のため本人専用値を載せられない（可視性ルール）。
- Alternatives: 全員向け更新を受けたフロントが GET を再取得する案は、往復が増え、更新の競合も起きるため却下。

## 3. ロイヤルフラッシュ

- Decision: 区別しない。`HandRank` に値を足さない。
- Rationale: `best_hand`（ショーダウン）と一貫させる。フロントのロイヤル特別表示は廃止する。

## 4. プリフロップの値

- Decision: `kind`（`pocket_pair` / `suited` / `offsuit`）と `ranks`（高い方が先の 2 つ）。
- Rationale: 文言は表示の責務。API は構造値だけを返し、多言語辞書の差し替えに影響しない。

## 5. 保存の要否

- Decision: 保存しない。リクエストと配信のたびに現在のカードから計算する。
- Rationale: 状態の二重管理を避ける。計算量は最大 21 通りの 5 枚評価で十分小さい。
