# Tasks: オンライン卓のショーダウン自動解決

**Input**: `specs/20261215-232940-auto-showdown/` の spec.md、plan.md、research.md、data-model.md、contracts/showdown.md、quickstart.md
**Tests**: 憲章 III により必須
**Format**: `- [ ] T### [P] [US#] 説明（ファイルパス）`

## Phase 1: Setup

- [x] T001 ベースラインを確認する（`mapoker-backend` の `./mvnw test`、`mapoker-frontend` の `npm run lint` と `npm test`）

## Phase 2: Foundational（原子的な保存）

- [x] T002 [P] `GameRepository.update(id, state, List<ActionRecord>)` のテストを追加する。状態とアクション行がまとめて保存され、インメモリ実装で連番が保たれることを検証する（`mapoker-backend/src/test/java/com/mapoker/infrastructure/persistence/InMemoryGameRepositoryTest.java`）
- [x] T003 ポートに `update(String id, GameState state, List<ActionRecord> actions)` を追加し、`PostgresGameRepository`（単一 `@Transactional`、`updateGame` → `updatePlayers` → 各 `insertAction`）と `InMemoryGameRepository` に実装する（`mapoker-backend/src/main/java/com/mapoker/application/ports/GameRepository.java`、`infrastructure/persistence/PostgresGameRepository.java`、`infrastructure/persistence/InMemoryGameRepository.java`）

## Phase 3: User Story 1 - 最後のアクションでハンドが確定する (P1) 🎯 MVP

**Goal**: オンライン卓の最後のアクションで `finished` になり、勝者・配当・アクション記録・履歴・離席処理が確定する
**Independent Test**: リバー最後のアクションの応答が `finished` で `last_showdown` を含む（quickstart.md の 2）

- [x] T004 [P] [US1] `GameActionService.applyAction` の自動解決のテストを追加する。リバー完了で `finished`・配当反映・SHOWDOWN と PAYOUT が 1 回分、全員オールインの盤面公開、フォールド勝ちは従来どおり、解決の途中で失敗したら元の状態を保つこと、テーブルなしのゲームも自動解決、`showdown` が外から観測されないことを検証する（`mapoker-backend/src/test/java/com/mapoker/application/GameServiceTest.java`）
- [x] T005 [P] [US1] オフライン卓は `applyAction` で解決せず `showdown` で止まり、手動宣言で `finished` になるテストを追加する（`mapoker-backend/src/test/java/com/mapoker/application/GameServiceTest.java`）
- [x] T006 [US1] `GameActionService.applyAction` で、状態が `SHOWDOWN` かつオンライン卓（テーブルがない場合を含む）のとき、アクション、SHOWDOWN、PAYOUT を `update(id, state, actions)` で一度に確定し、続けてハンド履歴と離席処理を行い、`finished` を 1 回だけ配信する。解決の共通処理は既存の `resolveShowdown` と共有する（`mapoker-backend/src/main/java/com/mapoker/application/game/GameActionService.java`）

**Checkpoint**: `./mvnw test -Dtest=GameServiceTest` が通る

## Phase 4: User Story 3 - 既存の呼び出しとオフライン卓は壊れない (P2)

**Goal**: `POST /showdown` が冪等で、デプロイ前に止まった `showdown` のハンドも解決できる
**Independent Test**: `finished` に `POST /showdown` を 2 回送り、同じ結果でスタックが変わらない

- [x] T007 [P] [US3] 冪等のテストを追加する。`finished` で呼ぶと同じ `last_showdown` を返しスタック・履歴が変わらない、`showdown` のオンラインは従来どおり解決、`in_progress` はエラー（`mapoker-backend/src/test/java/com/mapoker/application/GameServiceTest.java`）
- [x] T008 [US3] `GameActionService.resolveShowdown` を冪等にする（`finished` かつ `lastShowdown` ありなら状態を変えずに返す）。`GameController` の `POST /showdown` が、その結果で `GameResponse` を返すことを確認する（`mapoker-backend/src/main/java/com/mapoker/application/game/GameActionService.java`、`mapoker-backend/src/main/java/com/mapoker/interfaces/http/GameController.java`）

## Phase 5: User Story 2 - 結果の表示はアニメーションの後に出る (P1)

**Goal**: フロントは解決を呼ばず、公開アニメーションが終わるまで結果表示を保持する
**Independent Test**: 純関数のテストと、2 ブラウザでの目視（quickstart.md の 3）

- [x] T009 [P] [US2] 保持の純関数（`shouldHoldResult`、`applyHold`、`revealEndsAt`）のテストを追加する。実ショーダウンの `finished` かつ終了時刻が未来のときだけ保持し、スタック・ポット・拠出額を直前の表示から引き継ぎ、`last_showdown` を外すこと。フォールド勝ち、終了時刻が過去、前の表示がない（再読み込み）、別ハンドでは保持しないこと（`mapoker-frontend/src/revealHold.test.ts`）
- [x] T010 [US2] `useRevealHold`（解除タイマーを持つフック。公開アニメ終了時刻の追跡も内包し、判定は追跡の直後に `useLayoutEffect` で行う）を追加する。純関数は `revealHold.ts` に置く（`turnSound.ts` と同じ流儀）（`mapoker-frontend/src/hooks/useRevealHold.ts`、`mapoker-frontend/src/revealHold.ts`）
- [x] T011 [US2] `useGameActions` から `runShowdown`、`apiShowdown` の呼び出し、`status === 'showdown'` を契機とした自動呼び出しを削除する（`mapoker-frontend/src/hooks/useGameActions.ts`）
- [x] T012 [US2] `App.tsx` の自動ショーダウンの `useEffect` と `runShowdown` の受け渡しを削除し、公開アニメ終了時刻の追跡を `useLayoutEffect` に変更する。画面表示・自動ハンド開始・派生値は、保持後の `game` / `showdown` を使う。オフライン卓の表示は変えない（`mapoker-frontend/src/App.tsx`）
- [x] T013 [US2] 使われなくなった `apiShowdown` を、オフラインでも使われないことを確認して削除する（`mapoker-frontend/src/api.ts`）

## Phase 6: Polish & 文書・検証

- [x] T014 [P] オンラインとオフラインの状態遷移を書き分ける（`docs/designs/GAME_FLOW.md`）
- [x] T015 [P] `POST /actions` の最後のアクションの応答、`POST /showdown` の冪等性、`status` が `showdown` を経由しないことを追記する（`docs/designs/API.md`）
- [x] T016 [P] 現在の振る舞いとして、自動解決、表示の保持、冪等性を追記する。「由来」に `20261215-232940-auto-showdown` を足す（`docs/specs/table-play.md`）
- [x] T017 `./mvnw verify`（JaCoCo 閾値は既知の既存失敗。テスト失敗がないこと）、フロントの `npm run lint`・`npm test`・`npm run build` を実行する
- [x] T018 `quickstart.md` の 2 を、`local` プロファイルで起動して `curl` で確認する
- [x] T019 `./harness/verify.sh` を実行し、失敗したチェックと終了コードを報告する

> 全タスク完了後、別手順として `/spec-archive` を行う。

## Dependencies & Execution Order

- Phase 2 → US1（T004・T005 → T006）→ US3（T007 → T008）。T006 と T008 は同じ共通処理を使う
- US2（フロント）は US1 のバックエンドとは独立に着手できるが、検証は US1 の後
- Polish は最後

### Parallel Opportunities

- T002 と T009、T004 と T005、T014〜T016

## Implementation Strategy

- MVP は Phase 2 と US1。バックエンドが先に自動解決しても、フロントが `runShowdown` を呼ぶと冪等（T008）で無害なので、順序の入れ替えで壊れない
- フロントは、バックエンドの自動解決と同じ PR で出す

> 実装メモ: `./mvnw verify` の JaCoCo は変更前の develop でも 78.65% で閾値 85% 未達（本変更後は 78.94%）。既存の問題。T008 の `GameController` は、解決後に状態を読み直す既存の作りで冪等に対応するため変更なし。T018 は `local` プロファイルでテーブルを作って確認した（`POST /v1/games` 単体のゲームは、変更前から `start` が機能しないため対象外）。
