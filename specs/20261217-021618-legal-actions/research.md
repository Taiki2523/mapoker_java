# Research: 合法手をサーバーが返す

## 合法手の算出場所

- **Decision**: `domain/rules` の `LegalActions` が、`ActionValidator` と同じ `TableState` / `PlayerState` から求める。`GameState.legalActions()` は手番の人の状態を渡すだけにする。
- **Rationale**: 検証と同じ入力と同じ最小レイズ幅を使えば、規則が 2 か所に分かれにくい。一致はテストで保証する。
- **Alternatives**: 候補の操作を `validate` に通して例外で判定する案は、最小・最大を別に求める必要があり、例外を制御に使うため不採用。DTO 層で計算する案は、ルール判定がドメインの外に出るため不採用。

## 応答の形

- **Decision**: 操作名をキーにしたオブジェクト。打てない操作はキーを省く。
- **Rationale**: 画面と `curl` の利用者が、操作の有無を 1 回の参照で判定できる。
- **Alternatives**: `[{type, amount, min, max}]` の配列は、利用側で毎回検索が必要なため不採用。
- **JSON の形**: ドメインの型に注釈を付けず、`LastActionDto` と同じく `GameResponse` 内の DTO に変換する。打てない操作は `@JsonInclude(NON_NULL)` で省き、真偽の項目は打てないとき `null` にする。`legal_actions` 自体は `null` を出力する。

## 進行中で打てる人がいない場合

- **Decision**: 手番の席がオールインなどで打てない状態なら `legal_actions` は `null`。画面は `status` と手番に加えて、`legal_actions` がある場合だけ操作を出す。
- **Rationale**: 進行の仕組みは変えず、画面が値のない状態で操作を出さないようにする。

## 再オープンされていない場合の raise

- **Decision**: `!raiseOpen && hasActed` のときだけ拒否する（`all_in` と同じ）。エラー文言は変えない。
- **Rationale**: FR-007。`GameState` の `RAISE` は `raiseOpen=true` に戻し、他の人の `acted` を消すので、反映側の変更は不要。

## 送信する種別と額

- **Decision**: 画面は `raise` があれば `raise`、なければ `bet` を送る。コールは今までどおり `amount: 0` を送る。
- **Rationale**: 画面の送信内容を変えずに済む。

## 画面の選択額

- **Decision**: 手番の開始時に最小額にし、表示と送信の直前に現在の範囲に収める。
- **Rationale**: 手番が続いたままストリートが変わると、前の額が範囲外になることがある。

## プリセット

- **Decision**: 候補は今の式（プリフロップは現在ベットの 2〜4 倍、以降はポット比）のまま。最小未満は切り上げ、最大超は除く。全額のプリセットは範囲の最大を使う。
- **Rationale**: どの額を勧めるかは見せ方である（FR-010）。

## 対象外

- 単体ゲームのハンド開始前の扱いは #122 で変更済みで、テーブルのゲームと同じく `finished` で始まる。開始前の合法手は `null` になる。
