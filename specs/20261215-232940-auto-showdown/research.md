# Research: オンライン卓のショーダウン自動解決

## 1. 解決をどこで起動するか

- Finding: `GameState.applyAction` は最後のベットラウンドで `status = SHOWDOWN` にするだけで、配当は `resolveShowdown` + `applyPayouts` が行う。フロントが `POST /showdown` で後から呼んでいる。
- Decision: `GameActionService.applyAction` が、`SHOWDOWN` を検出した直後に解決まで行う。
- Rationale: アプリ層はテーブル種別（オフライン）を知っており、アクション記録・履歴・離席処理も同じ場所にある。ドメインは種別を知らないままにできる。

## 2. 原子性

- Finding: `PostgresGameRepository.update(id, state, action)` は `@Transactional` でゲーム・プレイヤー・アクションを 1 つにしている。ただし `appendAction`（SHOWDOWN、PAYOUT）は別呼び出しで、現状の解決は複数トランザクションに分かれている。
- Decision: アクションのリストを受けて 1 つのトランザクションで保存する `update` を足す。
- 全体のトランザクション化（履歴・離席処理を含める）は不可: 離席処理のメンバーはメモリ上、`local` は DataSource なし。

## 3. オンライン卓の判定

- Finding: `GameActionService` は `tableQueryProvider`（なければ null）を持つ。`POST /v1/games` だけのゲームはテーブルがない。
- Decision: テーブルがあり `gameType == "offline"` のときだけ手動宣言。それ以外は自動解決。

## 4. 冪等

- Decision: `finished` かつ `lastShowdown != null` なら、そのまま返す。二重配当を防ぐ。
- 重複した最後のアクションは、`GameState.applyAction` が状態不正（`in_progress` でない）で拒否する。

## 5. 表示の保持

- Finding: 解決後は `pot_total = 0`、スタックに配当が加算される。直前のポットは API にない。公開アニメの終了時刻は `cardRevealEndsAtRef`（コミュニティの増加枚数から算出）。
- Decision: 保持フック `useRevealHold` が、直前に表示した状態からスタック・ポット・拠出額を引き継ぐ。保持の判定時刻を、公開アニメの終了時刻が決まった直後（`useLayoutEffect`）に取る。
- Alternatives: 配当の差し引きでスタックを復元する案は、フロントが計算することになるので却下。API に「配当前の値」を足す案は、今回の範囲外。

## 6. 既存の停止ハンド

- Decision: `POST /showdown` が `showdown` のオンラインハンドを従来どおり解決できるので、デプロイ時に止まったハンドは、これで解決できる。
