# Tasks: 進行中の手札評価（current_hand）の API 化

**Input**: `specs/20261215-222646-current-hand-api/` の spec.md、plan.md、research.md、data-model.md、contracts/current-hand.md、quickstart.md
**Tests**: 憲章 III により必須（ドメインは Spring 非依存、可視性と配信も検証する）
**Format**: `- [ ] T### [P] [US#] 説明（ファイルパス）`。`[P]` は別ファイルで依存がなく並行可能

## Phase 1: Setup

- [x] T001 ベースラインを確認する。`mapoker-backend/` で `./mvnw test`、`mapoker-frontend/` で `npm run lint` が成功することを記録する

## Phase 2: Foundational（全ストーリーの前提）

- [x] T002 [P] `HandEvaluator.evalBest` のテストを追加する。5・6・7 枚の入力、ロイヤルフラッシュが `STRAIGHT_FLUSH` になること、5 枚未満・8 枚以上で `IllegalArgumentException` になることを検証する（`mapoker-backend/src/test/java/com/mapoker/domain/hand/HandEvaluatorTest.java`）
- [x] T003 `HandEvaluator.evalBest(Card[])`（5〜7 枚）を追加する。`eval7` の組み合わせ列挙を共通化し、`eval5` を再利用する。5〜7 枚以外は `IllegalArgumentException`（`mapoker-backend/src/main/java/com/mapoker/domain/hand/HandEvaluator.java`）
- [x] T004 [P] `CurrentHand` と `PreflopKind` の評価テストを追加する。フロップ以降の全 9 役（ハイカードからストレートフラッシュ）の `rank`・`kickers`、プリフロップの `kind`・`ranks`（高い方が先、ポケットペアは同値 2 つ）、ホール 2 枚未満・コミュニティ 6 枚以上は値なし（`Optional.empty`）を検証する（`mapoker-backend/src/test/java/com/mapoker/domain/hand/CurrentHandTest.java`）
- [x] T005 `CurrentHand` 値オブジェクトと評価関数 `evaluate(hole, community)` を追加する。項目は `data-model.md` の `CurrentHand.rank`、`CurrentHand.kickers`、`CurrentHand.kind`、`CurrentHand.ranks` に従い、`rank` と `kind` は同時に持たない。標準ライブラリのみに依存する（`mapoker-backend/src/main/java/com/mapoker/domain/hand/CurrentHand.java`）

**Checkpoint**: ドメインのテストが通る（`./mvnw test -Dtest=HandEvaluatorTest,CurrentHandTest`）

## Phase 3: User Story 1 - 自分の現在の手を API の値で表示する (P1) 🎯 MVP

**Goal**: フロップ以降の `current_hand` を `GET /v1/games/{id}` の本人分で返し、画面は値を表示するだけにする
**Independent Test**: `viewer_index` 指定の取得で、フロップ以降の本人にだけ `rank`・`kickers` が返る（quickstart.md の 2）

- [x] T006 [P] [US1] 可視性テストを追加する。本人のみ値あり、他座席・観戦者・`viewer_index` 未指定・折りたたみ後・`showdown` / `finished` は `null` を検証する（`mapoker-backend/src/test/java/com/mapoker/interfaces/http/GameControllerVisibilityTest.java`）
- [x] T007 [US1] `PlayerResponse` に `current_hand` を追加する。形は `contracts/current-hand.md` に従い、使わない項目は出力しない。`GameResponse.from` で、`in_progress` かつ本人が未フォールドのときだけ `CurrentHand.evaluate` の値を入れる（`mapoker-backend/src/main/java/com/mapoker/interfaces/http/dto/GameResponse.java`）
- [x] T007a [US1] オフライン卓では `viewer_index` を指定されても `current_hand` を返さない。`GameController` の `gameType == "offline"` 判定の箇所で、`GameResponse.from` に渡す前に本人指定を外す（`mapoker-backend/src/main/java/com/mapoker/interfaces/http/GameController.java`、テストは `mapoker-backend/src/test/java/com/mapoker/interfaces/http/GameControllerVisibilityTest.java`）。ホールカードの既存の表示は変えない
- [x] T008 [P] [US1] `Player` 型に `current_hand` を追加する（`mapoker-frontend/src/types.ts`）
- [x] T009 [US1] `bestHandName` / `myHandName` の算出を、本人の `current_hand.rank` を辞書（`HighCard` など）で変換する表示に置き換える。`handEval.ts` を削除し、import を除く（`mapoker-frontend/src/App.tsx`、`mapoker-frontend/src/handEval.ts`）

**Checkpoint**: `curl` で値を確認でき、画面にフロップ以降の役名が出る

## Phase 4: User Story 2 - プリフロップでも手札の分類を表示する (P2)

**Goal**: プリフロップの `{kind, ranks}` を返し、画面に「AKスーテッド」などを出す
**Independent Test**: プリフロップで AA、同スート AK、異スート AK が、それぞれポケットペア・スーテッド・オフスートで返る

- [x] T010 [P] [US2] プリフロップの可視性・値のテストを追加する（本人のみ、`kind` と高い方が先の `ranks`）（`mapoker-backend/src/test/java/com/mapoker/interfaces/http/GameControllerVisibilityTest.java`）
- [x] T011 [P] [US2] `Player.current_hand` の型を `{rank, kickers}` と `{kind, ranks}` の両方に対応させる（`mapoker-frontend/src/types.ts`）
- [x] T012 [US2] プリフロップ分類の文言（ポケット・スーテッド・オフスート）とランクの表示記号を辞書に追加し、`App.tsx` の表示に反映する（`mapoker-frontend/src/i18n.ts`、`mapoker-frontend/src/App.tsx`）

## Phase 5: User Story 3 - リアルタイム更新でも同じ値が届く (P2)

**Goal**: 本人宛の WebSocket 通知に `current_hand` を載せ、ストリートが進むたびに送る
**Independent Test**: 本人の接続にだけ `current_hand` 付き通知が届き、全員向けの配信には含まれない

- [x] T013 [P] [US3] 配信テストを追加する。`HoleCardsPayload` に `current_hand` が入ること、全員向け `GameBroadcastPayload` に他人の値が含まれないこと、フォールド後・ショーダウン後は `null` を検証する（`mapoker-backend/src/test/java/com/mapoker/infrastructure/messaging/GameEventPublisherTest.java`）
- [x] T014 [US3] `HoleCardsPayload` に `current_hand` を追加し、`publishHoleCards` で本人の値を計算して載せる（`mapoker-backend/src/main/java/com/mapoker/interfaces/ws/dto/HoleCardsPayload.java`、`mapoker-backend/src/main/java/com/mapoker/infrastructure/messaging/GameEventPublisher.java`）
- [x] T015 [US3] `GameActionService` の状態配信のたびに本人宛通知も送る。アクション後・ストリート進行・ショーダウンで呼ばれることを検証するテストを追加する（`mapoker-backend/src/main/java/com/mapoker/application/game/GameActionService.java`、`mapoker-backend/src/test/java/com/mapoker/application/GameServiceTest.java`）
- [x] T016 [P] [US3] `HoleCardsPayload` の型に `current_hand` を追加する（`mapoker-frontend/src/ws.ts`）
- [x] T017 [US3] 本人宛通知で `players[seat].current_hand` を更新し、全員向け更新でも本人の直前の値を引き継ぐ。通知の `null` で値が消えること（`mapoker-frontend/src/hooks/useGameConnection.ts`）

## Phase 6: Polish & 文書・検証

- [x] T018 [P] `current_hand`（HTTP と WebSocket）、`null` の条件、ロイヤルをストレートフラッシュとして返すことを契約に追記する（`docs/designs/API.md`）
- [x] T019 [P] 現在の振る舞いとして、進行中の手の表示と返す条件を追記する。変更の経緯は書かず、「由来」に `20261215-222646-current-hand-api` を足す（`docs/specs/table-play.md`、必要なら `docs/specs/README.md`）
- [x] T020 `./mvnw spotless:apply`（pom に未設定のため実行不可）の後、`./mvnw verify`（JaCoCo 85%）と、フロントの `npm run lint`・`npm run build` を実行する
- [x] T021 `quickstart.md` の手順で確認する。`handEval.ts` が存在せず、フロントにカード評価が残らないことを `grep` で確かめる
- [x] T022 `./harness/verify.sh` を実行し、失敗したチェックと終了コードを報告する

> 全タスク完了後、別手順として `/spec-archive` で永続仕様への反映とアーカイブを行う（AGENTS.md「仕様のライフサイクル」）。

## Dependencies & Execution Order

- Phase 2 は全ストーリーの前提。T002 と T004 は並行可、T003 は T002 の後、T005 は T004 の後（T005 は T003 に依存）
- US1（T006〜T009）→ US2（T010〜T012）→ US3（T013〜T017）の順。US2 のバックエンドは T005 と T007 で実現済みのため、テストと表示の追加が中心
- US3 は T007 の算出処理を再利用する（`GameResponse` と `publishHoleCards` で同じ評価関数を使う）
- Polish は全ストーリーの後

### Parallel Opportunities

- T002 と T004、T006 と T008、T013 と T016、T018 と T019

## Implementation Strategy

- MVP は Phase 2 と US1（T001〜T009）。ここで `curl` と画面のフロップ以降の役名が揃う
- US2、US3 を順に足し、各 Checkpoint でテストを通す
- 文書（T018・T019）は挙動が確定してから書く

> 実装メモ: `./mvnw verify` の JaCoCo は、変更前の develop でも全体 78.65% で閾値 85% を満たさない（本変更後は 79.18%）。既存の問題として別途扱う。新規の `CurrentHand` は 97%、`HandEvaluator` は 99%。
