# Research: 直近アクションの API 化

## 1. 保存方法

- Finding: `actions` テーブルの `amount` はリクエストの値（`call` は 0、`all_in` も 0）で、実際に動いた額ではない。`actions` は卓全体の通し番号で、ハンドの境界がない。
- Decision: `GameState` に `lastAction` を持たせ、`games.last_action`（jsonb）に保存する。`startHand` で消す。
- Alternatives: `actions` の最新行から導く案は、金額の意味を変える必要があり、ハンド境界の目印も要るため却下。保存せず配信だけの案は、再取得で消えるため却下。

## 2. 実際の金額

- Finding: `GameState.applyAction` は、`call` の `amount == 0` を自動コールとして内部で補い、`all_in` はスタック全額に補う。実際に動いた額は適用前後の `contributed` から出せる。ストリートまたぎは、次のストリートへ進む前（拠出額がリセットされる前）に算出する。
- Decision: 適用の直後、ストリートを進める処理の前に算出する。

## 3. 識別子

- Decision: アクション記録の通し番号を使う。記録の通し番号はすでにゲーム全体で単調増加し、サービスが採番している。

## 4. 永続化の方式

- Finding: 既存の `last_showdown`、`showdown_declarations` は jsonb 列で、Jackson で変換している（V17 が追加した最新の例）。
- Decision: 同じ方式で `last_action` jsonb（null 可）を追加する。

## 5. 吹き出しの観測

- Decision: 接続・再接続（onConnect）とゲーム切り替えで観測状態をリセットする。リセット後に最初に受理したゲーム状態は、HTTP・WebSocket のどちらでも記録のみとし、null も記録済みとして扱う。以後は記録より大きい seq の行動だけを表示する。
- Decision: 直前に受理した状態の `status` が `finished` で、次の状態が `finished` 以外かつ `last_action` が null の場合に限り、表示待ちを取り消す。ハンドの最初の行動が WebSocket で届いた後にハンド開始時点の GET が届いても、表示待ちは維持する。表示済みの吹き出しは既存のタイマーで消す。
