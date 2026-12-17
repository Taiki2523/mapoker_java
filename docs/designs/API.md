# API リファレンス

Texas Hold'em ポーカー HTTP API の仕様。

## 基本方針

- ベース URL: `http://localhost:8080`（本番: `https://mapoker.marciadesign.org/api`）
- リクエスト / レスポンスは JSON
- HTTP はステートレス。ゲーム状態は `game_id` / `table_id` で読み込む
- 認証は Spring Security セッション Cookie（`JSESSIONID`）

## エラー形式

```json
{
  "error": {
    "code": "invalid_action",
    "message": "cannot raise: betting not reopened"
  }
}
```

---

## 認証 API — `/v1/auth`

セッション Cookie ベース。ローカルプロファイルでは認証が無効化される（`SPRING_PROFILES_ACTIVE=local`）。
認証は Google ID Token のみ。username/password 認証は廃止済み。

### Google ログイン

`POST /v1/auth/google`

Google ID Token をバックエンドで検証してセッションを確立する。
DB にはメールアドレスを保存しない（`sub` claim のみ使用）。

リクエスト:
```json
{ "id_token": "xxxxx.yyyyy.zzzzz" }
```

レスポンス `200 OK` + `Set-Cookie: JSESSIONID=...`:
```json
{
  "public_id": "8f6f0e3a-...",
  "username": "alice",
  "discriminator": "1234",
  "display_name": "alice#1234",
  "avatar_url": "https://example.com/avatar.png"
}
```

### 現在ユーザー取得

`GET /v1/auth/me`

レスポンス `200 OK` / `401 Unauthorized`:
```json
{
  "public_id": "8f6f0e3a-...",
  "username": "alice",
  "discriminator": "1234",
  "display_name": "alice#1234",
  "avatar_url": "https://example.com/avatar.png"
}
```

### ユーザー名変更

`PATCH /v1/auth/me/username`

認証必須。`username + discriminator` の組み合わせが既に存在する場合は `409 Conflict`。

リクエスト:
```json
{ "new_username": "alice2" }
```

レスポンス `200 OK`:
```json
{
  "public_id": "8f6f0e3a-...",
  "username": "alice2",
  "discriminator": "1234",
  "display_name": "alice2#1234",
  "avatar_url": "https://example.com/avatar.png"
}
```

### アバター変更

`POST /v1/auth/me/avatar`

`multipart/form-data` で画像ファイルを送信する。認証必須。

レスポンス `200 OK`:
```json
{
  "public_id": "8f6f0e3a-...",
  "username": "alice",
  "discriminator": "1234",
  "display_name": "alice#1234",
  "avatar_url": "/uploads/avatars/8f6f0e3a-....jpg"
}
```

### テーブル参加履歴

`GET /v1/auth/history`

直近のテーブル参加記録を返す。レスポンス `200 OK` / `401 Unauthorized`:
```json
[
  {
    "table_id": "550e8400-...",
    "table_name": "Cash Orbit Tokyo",
    "seat_index": 1,
    "visibility": "public",
    "status": "active",
    "flags": ["casual"],
    "joined_at": "2026-04-21T03:00:00Z",
    "left_at": null,
    "active": true
  }
]
```

### ハンド履歴

`GET /v1/auth/hand-history?limit=20`

直近のハンド履歴を返す。レスポンス `200 OK` / `401 Unauthorized`:
```json
[
  {
    "hand_id": "uuid",
    "table_id": "uuid",
    "pot": 200,
    "street": "river",
    "winners": [0],
    "players": [...],
    "finished_at": "2026-04-21T04:00:00Z"
  }
]
```

### ログアウト

`POST /v1/auth/logout`

セッションを破棄する。レスポンス `204 No Content`。

---

## テーブル API — `/v1/tables`

テーブル作成・一覧・参加・退室を管理する。

### テーブル作成

`POST /v1/tables`

リクエスト:
```json
{
  "table_name": "Cash Orbit Tokyo",
  "player_count": 6,
  "small_blind": 5,
  "big_blind": 10,
  "ante": 1,
  "visibility": "public",
  "flags": ["casual", "newbie"]
}
```

- `small_blind` 省略時は `big_blind / 2`
- `ante` 省略時は `big_blind / 10`（0 でアンティなし）
- `table_name` を指定すると前後の空白を除いた名前になる。省略、空文字、空白のみの場合は、リング卓・オフライン卓ともに `<作成者名>-<テーブル ID の先頭 6 文字>` になる。
- 認証済みの作成者名には `username` を使う。ゲストは任意の `creator_name`（最大 50 文字）で名前を指定でき、前後の空白は除かれる。ゲスト名が未指定または空白のみの場合は `Guest` を使う。`creator_name` は認証済みユーザーの命名には使わない。
- `game_type`: `ring`（デフォルト）または `offline`
- `visibility`: `public` または `private`
- `flags`: 小文字スネークケース、最大 8 件

レスポンス `201 Created`:
```json
{
  "id": "uuid",
  "room_id": "uuid",
  "name": "Cash Orbit Tokyo",
  "game_type": "ring",
  "stake": {
    "small_blind": 5,
    "big_blind": 10,
    "ante": 1
  },
  "min_buy_in": 200,
  "max_buy_in": 1000,
  "max_players": 6,
  "visibility": "public",
  "status": "waiting",
  "flags": ["casual", "newbie"],
  "invite_code": "857691",
  "members": [],
  "game": { ...GameResponse... }
}
```

- `invite_code`: オフラインテーブルのみ。数字 6 桁。リングゲームは `null`
```

### テーブル一覧

`GET /v1/tables?visibility=public&flags=casual`

### テーブル取得

`GET /v1/tables/{id}`

### テーブル参加者一覧

`GET /v1/tables/{id}/members`

### テーブル参加 / リバイ

`POST /v1/tables/{id}/join`

リクエスト（認証済みの場合 `name` はサーバー側で解決）:
```json
{ "name": "alice", "buy_in": 200 }
```

レスポンス:
```json
{
  "assigned_seat_index": 1,
  "members": [
    { "name": "alice", "seat_index": 1, "joined_at": "...", "pending_leave": false }
  ]
}
```

認証済みの場合は `publicId` が一致するメンバー、未認証の場合は `publicId` がなく参加時に正規化した名前が一致するゲストを既存メンバーとする。
`buy_in` の省略時は 0 とする。正の額は、新規参加・再参加を問わず、ウォレットの有無にかかわらず `min_buy_in` 以上かつ `max_buy_in` 以下であることを資金移動の前に検査する。新規参加では 0 で席を確保できる。

**リバイ（再バイイン）**

既存メンバーは再参加時に同じ席を使う。`buy_in` が 0 ならスタックとウォレット残高を維持する。
`buy_in > 0` でスタックが 0 の席だけが再バイインの対象で、指定額を既存席のスタックに設定する。スタックが正の席と、進行中のハンド（ショーダウン待ちを含む）に参加している席（オールインでスタックが 0 の席を含む）では、指定額を無視して再参加を成功させ、スタックとウォレット残高を維持する。後者はハンド終了後に再バイインできる。詳細は `docs/specs/table-membership.md` を参照。
認証済みでウォレットが利用可能な場合、新たに席へ入れる額はウォレットから差し引かれる。

### テーブル退室（キャッシュアウト）

`POST /v1/tables/{id}/leave`

未認証のリクエスト例

```json
{ "name": "alice", "seat_index": 1 }
```

認証済みの場合は `publicId` で本人の席を特定し、リクエストボディは省略できる。
未認証の場合はゲスト席を対象とし、`name` を必須とする。`seat_index`（0 以上の整数）は任意で、指定した場合は同じ席で両方の一致が必要になる。名前がない場合と対象が見つからない場合は参加者一覧をそのまま返す。

退室対象の席は、ハンドが進行していない場合に即退席する。ハンド進行中でも、スタックが 0、フォールド済み、そのハンド全体の拠出額が 0 のすべてを満たせば即退席する。進行中のほかの席は `pending_leave: true` がセットされ、ハンド終了後に自動退席する。即退席の判定は席の状態だけで行う。
退室時にスタックがあり、ウォレットが利用可能な場合はキャッシュアウト処理を行う。

チップが 0 になったプレイヤーはリバイの選択中も着席したままとなる。リバイをキャンセルしてロビーに戻る場合はこのエンドポイントを呼び出す。

---

## ルーム API — `/v1/rooms`

テーブルと同じ `id` を使う参加者管理 API。テーブル API とルーム API の未認証アクセスは `local` プロファイルで利用できる。既定のセキュリティ設定では認証を要求する。

### 参加者一覧

`GET /v1/rooms/{id}/members`

### 参加

`POST /v1/rooms/{id}/join`

参加者の照合、買い入れ額の検査、再バイインの条件はテーブル参加 API と同じ。レスポンスは参加者一覧を返す。

リクエスト:
```json
{ "name": "alice", "buy_in": 200 }
```

### 退室

`POST /v1/rooms/{id}/leave`

退室対象の照合と退席処理はテーブル退室 API と同じ。未認証のリクエスト例

```json
{ "name": "alice", "seat_index": 1 }
```

---

## ゲーム API — `/v1/games`

ゲームの作成・操作。テーブルを介さない直接ゲーム操作も可能（デバッグ / curl 検証用）。

### ゲーム作成

`POST /v1/games`

`local` プロファイル専用。それ以外では作成せず HTTP 403 を返す（リクエストの形式が不正な場合は HTTP 400）。卓は `/v1/tables` または `/v1/rooms` で作成する。

リクエスト:
```json
{
  "players": [
    { "id": "p1", "stack": 100 },
    { "id": "p2", "stack": 100 }
  ],
  "button_index": 0,
  "big_blind": 10,
  "seed": 42,
  "odd_chip_rule": "low_index"
}
```

レスポンス `201 Created`: → GameResponse

作成直後は `status: "finished"` で、ポットは 0、手札は未配布。応答の `button_index` は最初のハンドで使う、リクエストで指定した席番号（0 始まり）。開始前の `small_blind_idx`、`big_blind_idx`、`current_player` は `-1`。単体ゲームの ID は `game-` で始まる文字列で、以降のリクエストには応答の `id` をそのまま使う。

### ゲーム一覧

`GET /v1/games`

### ゲーム取得

`GET /v1/games/{id}?viewer_index=0&spectator=0`

- `viewer_index`: 認証を要求しない `local` プロファイルで未認証の利用者が席を指定するためのインデックス。認証済みの利用者の席はテーブルのメンバーシップから解決する。`local` 以外では未認証リクエストに HTTP 401 を返す。
- `spectator=1` または `spectator=true` では、全員に公開されるホールカードだけを返す。

### ハンド開始

`POST /v1/games/{id}/start`

リクエスト:
```json
{ "big_blind": 10, "straddle": false }
```

- 単体ゲームの最初の `start` でブラインドを投下し、手札を配る。最初のボタンは作成時の指定席で、2 ハンド目以降は次のアクティブな席に進む。手札は各プレイヤーの閲覧条件に応じてゲーム取得時に返る。
- `straddle` は省略可（デフォルト `false`）。ただし **サーバー側の `next_hand_straddle` が優先**されるため、通常は送信不要。

### ストラドル意思の保存

`POST /v1/games/{id}/straddle-intent`

リクエスト:
```json
{ "straddle": true }
```

- `next_utg_idx` プレイヤーがトグルを変更するたびに呼び出す
- 値はサーバーの `next_hand_straddle` に保存され、次の `startHand` 時に消費・リセットされる
- `status: in_progress` 中でも呼び出し可

### アクション適用

`POST /v1/games/{id}/actions?viewer_index=0`

リクエスト:
```json
{
  "player_index": 2,
  "action": { "type": "raise", "amount": 40 }
}
```

`bet` / `raise` の `amount` はそのストリートの合計拠出額。`call` は `amount=0` または追加支払額と同じ正の整数を受け付ける。追加支払額は、現在のベット額までの差額と残りスタックの小さい方。単体ゲームで初回のハンド開始前に呼ぶと HTTP 400（`error.code: "invalid_action"`）。

オンライン卓では、ショーダウンに進む最後のアクションの応答が、解決後の `status: "finished"` で、`last_showdown`（勝者・最強ハンド・配当）と配当後のスタックを含む。`status: "showdown"` は返らない（オフライン卓は従来どおり `showdown` で止まる）。

### アクション一覧

`GET /v1/games/{id}/actions`

```json
{
  "actions": [
    { "seq": 1, "player_index": 0, "type": "call", "amount": 10 }
  ]
}
```

### ショーダウン実行

`POST /v1/games/{id}/showdown`

- **リングゲーム**: オンライン卓は最後のアクション（`POST /actions`）の処理の中でサーバーが自動で解決するため、通常は呼ぶ必要がない。呼んだ場合、`finished` で確定済みの結果があれば何も変えず確定済みの結果を返す（冪等）。デプロイ前に `showdown` で止まったハンドは、この呼び出しで解決できる。body なし
- **単体ゲームの初回開始前**は HTTP 400（`error.code: "invalid_action"`）。
- **オフライン（手動宣言済み）**: `{ "declared_winners": [0, 2] }` を渡すと `HandEvaluator` をスキップしてそのまま分配

リクエスト（オフライン用、省略可）:
```json
{ "declared_winners": [0, 2] }
```

### オフラインショーダウン個別宣言

`POST /v1/games/{id}/showdown/declare`

オフラインモード専用。プレイヤーが自分の手の勝敗を個別に宣言する。全員宣言完了で自動的にポットを分配する。

リクエスト:
```json
{ "player_index": 1, "win": true }
```

レスポンス: GameResponse（`showdown_declarations` フィールドに現在の宣言状態が含まれる）

---

## オフラインセッション API — `/v1/games/{id}`（オフライン専用）

`game_type: "offline"` のゲームのみ有効。物理カードを使ったポーカーのチップ管理を補助する。

### オフライン着席

`POST /v1/games/{id}/seat`

指定席にプレイヤーを着席させ、バイイン額を記録する。リバイの場合は累積加算。招待コードが設定されたテーブルでは一致チェックを行う（リバイはスキップ）。
進行中のハンド（ショーダウン待ちを含む）に参加している席に正の `buy_in` を指定すると、スタックとバイイン記録を変えずに HTTP 400（`invalid_action`）を返す。ハンド終了後はリバイできる。

リクエスト:
```json
{
  "seat_index": 2,
  "name": "Alice",
  "buy_in": 3000,
  "invite_code": "123456"
}
```

レスポンス:
```json
{
  "seat_index": 2,
  "members": [
    { "name": "Alice", "seat_index": 2 }
  ]
}
```

### 利確（キャッシュアウト）

`POST /v1/games/{id}/cashout`

プレイヤーを利確させ、現在のスタックを `offline_cash_out` として記録する。スタックは 0 にリセットされ着席リストから除外される。

リクエスト:
```json
{ "seat_index": 2 }
```

レスポンス:
```json
{ "seat_index": 2, "cash_out": 5200 }
```

### セッションクローズ

`POST /v1/games/{id}/close-session`

ホストがセッションを手動クローズする。全員退席済み扱いにする。

レスポンス: `204 No Content`

### 収支サマリー

`GET /v1/games/{id}/session-summary`

セッション全体の収支一覧を返す。

レスポンス:
```json
{
  "game_id": "uuid",
  "players": [
    {
      "seat_index": 0,
      "name": "Alice",
      "buy_in": 3000,
      "cash_out": 5200,
      "profit": 2200,
      "settled": true
    }
  ]
}
```

- `settled`: `cashout_at IS NOT NULL`（利確確定済み）
- `profit` は `cash_out - buy_in`（API が計算して返す派生値）

---

## GameResponse 構造

```json
{
  "id": "uuid",
  "status": "in_progress",
  "street": "preflop",
  "button_index": 0,
  "small_blind_idx": 1,
  "big_blind_idx": 2,
  "current_player": 3,
  "current_bet": 20,
  "last_raise_size": 10,
  "big_blind": 10,
  "ante": 1,
  "straddle_enabled": true,
  "straddle_idx": 3,
  "next_utg_idx": 4,
  "pot_total": 30,
  "odd_chip_rule": "low_index",
  "can_start_hand": false,
  "viewer_membership_active": true,
  "can_rebuy": false,
  "players": [
    {
      "id": "p1",
      "stack": 80,
      "contributed": 20,
      "folded": false,
      "all_in": false,
      "hole": ["AS", "KH"],
      "current_hand": { "kind": "offsuit", "ranks": ["A", "K"] }
    }
  ],
  "community": ["2S", "3S", "4S"],
  "legal_actions": {
    "fold": true,
    "check": true,
    "raise": { "min": 40, "max": 100 },
    "all_in": { "amount": 100 }
  },
  "last_action": { "seq": 12, "player_index": 1, "type": "call", "amount": 20 },
  "last_showdown": {
    "winners": [0],
    "best_hand": { "rank": "Flush", "kickers": ["A", "T", "8", "5", "3"] },
    "payouts": [200, 0]
  },
  "showdown_declarations": { "0": true, "1": false }
}
```

- `players[].hole` は閲覧者本人に返すカード、または全員に公開されるカードの配列。どちらにも該当しないプレイヤーでは `null`。公開条件は[ホールカード可視性ルール](#ホールカード可視性ルール)を参照。
- `players[].current_hand`: 閲覧者本人の現在の手。認証済みの利用者の席はテーブルのメンバーシップから解決する。未認証で `viewer_index` による席指定ができるのは、認証を要求しない `local` プロファイルに限る。`local` 以外では、未認証の `GET /v1/games/{id}` は HTTP 401 を返す。本人以外、観戦者、席を解決できない場合（テーブルのメンバーでない認証済みの利用者や `viewer_index` 未指定の未認証の利用者など）、フォールド後、`showdown` / `finished`、オフライン卓では `null`。ホールのみ（コミュニティ 3 枚未満）は `{ "kind": "pocket_pair" | "suited" | "offsuit", "ranks": [高い方, 低い方] }`、フロップ以降は `best_hand` と同形の `{ "rank", "kickers" }`。使わない項目は出力しない。ロイヤルフラッシュは `StraightFlush`。ランクはカードと同じ 1 文字コード（`A`、`K`、`T`、`2` など）
- `straddle_enabled`: テーブルでストラドルが有効かどうか
- `straddle_idx`: 現ハンドのストラドラーのインデックス（ストラドルなし = `-1`）
- `next_utg_idx`: 次のハンドで UTG になるプレイヤーのインデックス（3人未満 = `-1`）
- `can_start_hand`: チップを持つプレイヤーが 2 人以上いるかを示す。ルーム卓では、テーブルの在席者（離席予定者を除く）も 2 人以上必要。在席数が変わる退室・離席予定の直後にも、ゲーム状態が再配信され、この値が更新される
- `can_rebuy`: 閲覧者がリバイ可能かどうか（着席中でスタックが 0、かつ進行中のハンドに参加していない場合 `true`。オールインでスタックが 0 の席は、そのハンドが終わるまで `false`）
- `viewer_membership_active`: 閲覧者がテーブルに着席中かどうか
- `legal_actions` は `current_player` の席が選べる操作を表す。ゲーム取得、アクションの応答、全員向け WebSocket 配信（`/topic/tables/{id}/game`）で、閲覧者によらず同じ状態には同じ値を返す。ハンドが進行中でない場合や、手番の席が行動できない場合は明示的に `null` を返す。
- 選べない操作のキーは省略する。`fold` と `check` は `true`、`call.amount` は追加支払額、`bet` と `raise` の `min` / `max` は合計拠出額の範囲（両端を含む）、`all_in.amount` は全額拠出後の合計額。額はアクション入力に使える。`fold` と `check` は `amount: 0` を送る。
- ベットとレイズの上限は、そのストリートの既拠出額と残りスタックの合計。最小ベット額は BB で、`current_bet` が 0 かつ上限が BB 以上の場合に `bet` を含める。最小 raise-to は `current_bet + max(big_blind, current_bet)`。短いオールインでベッティングが再オープンされていない場合、行動済みの席では `raise` と現在のベット額を上回る `all_in` を省略する。
- `last_action` はゲーム取得、アクション送信の応答、WebSocket の `/topic/tables/{id}/game` に共通する。 `seq` はゲーム全体で増加するアクション履歴の通し番号、`player_index` は行動した座席。 `type` は `fold`、`check`、`call`、`bet`、`raise`、`all_in` のいずれか。 `amount` はフォールドとチェックでは 0、コールではその行動で出した額、ベット・レイズ・オールインではそのストリートの合計拠出額。ハンド開始時とオフライン卓では `null`。ブラインド、アンティ、ショーダウン、配当では更新しない。
- `showdown_declarations`: オフラインショーダウン中の宣言状態。`{ "playerIndex": true/false }`。全員宣言完了前は未宣言プレイヤーのキーが存在しない。ショーダウン外は `null`

---

## バージョン API

### バージョン取得

`GET /v1/version`

認証不要。

レスポンス `200 OK`:
```json
{ "version": "1.0.2" }
```

バージョンは `spring.application.version` プロパティから取得する（Docker ビルド時に git タグで注入）。

---

## ウォレット API — `/v1/wallet`（postgresql プロファイルのみ）

### ウォレット残高取得

`GET /v1/wallet`

```json
{
  "chip_balance": 9500,
  "next_daily_bonus_at": "2026-04-22T03:00:00Z"
}
```

### 台帳履歴

`GET /v1/wallet/ledger?limit=20`

### デイリーボーナス

`POST /v1/wallet/daily-bonus`

クールダウン: 24 時間（`wallet.daily-bonus-cooldown-hours`）。

---

## 管理者 API — `/v1/admin`（postgresql プロファイルのみ）

### チップ付与

`POST /v1/admin/wallet/grants`

`wallet.admin-public-ids` にpublicIdが登録されたユーザーのみ実行可能。表示名による管理者判定は行わない。

リクエスト:
```json
{ "target_username": "alice", "amount": 5000 }
```

---

## 型定義

### アクション種別

`fold | check | call | bet | raise | all_in`

### Status

`in_progress | showdown | finished`

オンライン卓は `showdown` を経由せず `in_progress` から `finished` に変わる。`showdown` はオフライン卓と、デプロイ前に止まったハンドで使われる。

### Street

`preflop | flop | turn | river`

### OddChipRule

`low_index | button_left`

---

## ホールカード可視性ルール

- 本人専用のカードは、観戦モードではなく、閲覧者の席を特定できる場合に、フォールド後もその席の本人に返す。認証済みの場合はテーブルのメンバーシップから席を解決し、開発用の `local` プロファイルで未認証の場合は `viewer_index` を使う。
- 全員に公開されるカードは、観戦モードや閲覧者の席が特定できない場合も返す。
  - `in_progress` では、オールインでベッティングが閉じた場合に限り、フォールドしていないオールインのプレイヤーのカードを公開する。行動できるプレイヤーがいないか、行動できる 1 人の拠出額が現在のベット額に達しているときにベッティングが閉じる。
  - `showdown` と通常の `finished` では、フォールドしていない全プレイヤーのカードを公開する。フォールド勝ちでの `finished` では公開されるカードはない。

---

## WebSocket API

REST API とは別に、サーバー側からのリアルタイム push に WebSocket（STOMP over SockJS）を使用する。
アクション送信は引き続き REST POST を使う。WebSocket はサーバー → クライアントの push 専用。

### 接続エンドポイント

```
/ws  （SockJS エンドポイント）
```

フロントエンドは `@stomp/stompjs` の `Client` を使用し、`brokerURL` に `wss://{host}/ws/websocket` を指定する。

### トピック

| トピック | 対象 | 内容 |
|---|---|---|
| `/topic/tables/{tableId}/game` | 全員（broadcast） | ゲーム状態変化（全員に公開されるホールカードのみ含む） |
| `/topic/tables/{tableId}/members` | 全員（broadcast） | ロスター変化 |
| `/user/queue/hole-cards` | 本人のみ（個別 push） | 自分のホールカードと現在の手（ハンド開始時と、状態配信のたび） |

### ペイロード

**GameBroadcastPayload** (`/topic/tables/{tableId}/game`):
```json
{
  "game": { ...GameResponse... },
  "streetRevealedAt": "2026-05-01T12:00:00.000Z"
}
```

- `streetRevealedAt`: ストリート変化が発生したサーバー側の `Instant`。フロントエンドはこのタイムスタンプを基準にアニメーション開始時刻を計算することで全クライアントの演出を同期する。ストリート変化がない場合は `null`。

**MembersBroadcastPayload** (`/topic/tables/{tableId}/members`):
```json
{
  "tableId": "uuid",
  "members": [
    { "name": "alice", "seatIndex": 1, "joinedAt": "...", "pendingLeave": false }
  ]
}
```

**HoleCardsPayload** (`/user/queue/hole-cards`):
```json
{
  "tableId": "uuid",
  "seatIndex": 1,
  "hole": ["AS", "KH"],
  "current_hand": { "kind": "offsuit", "ranks": ["A", "K"] }
}
```

- `current_hand`: `GameResponse.players[].current_hand` と同じ形式。値がない状態（フォールド後、ショーダウン後、オフライン卓）では `null`。全員向け `/topic/tables/{tableId}/game` には含まれない。

### セキュリティ

- `local` プロファイル: 全 STOMP メッセージを許可
- `!local` プロファイル: CONNECT / SUBSCRIBE / MESSAGE すべてに認証必須（`WebSocketSecurityConfigProd` で設定）
- HTTP ハンドシェイク時に Spring Security セッションの `Principal` が WebSocket セッションへ自動引き継ぎされる

### フロントエンド実装

`mapoker-frontend/src/ws.ts` に以下の関数を公開している。

```typescript
createStompClient(): Client
subscribeGame(client, tableId, onMessage)
subscribeMembers(client, tableId, onMessage)
subscribeHoleCards(client, onMessage)
```

初回ロード・再接続時は REST GET で状態復元する（WebSocket はポーリングの代替であり REST エンドポイントは維持）。
