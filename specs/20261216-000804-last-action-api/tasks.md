# Tasks: 直近アクション（last_action）の API 化

**Input**: spec.md、plan.md、research.md、data-model.md、contracts/last-action.md、quickstart.md
**Tests**: 憲章 III により必須
**着手条件**: #164、#165、#166 が develop にマージされた後。開始時に develop を取り込み、Flyway の最新番号を再確認する

## Phase 1: Setup

- [ ] T001 develop を取り込み、ベースラインを確認する（`./mvnw test`、`npm run lint`、`npm test`）。`db/migration` の最新番号を確認する

## Phase 2: Foundational

- [ ] T002 [P] `GameState.applyAction` が実際の金額を返すことのテストを追加する。fold・check は 0、call は増分、スタック不足のコールは出せた額、ストリートを進める最後のコールは増分、bet・raise は raise-to、all_in はストリートの合計額（`mapoker-backend/src/test/java/com/mapoker/domain/game/GameStateLastActionTest.java`）
- [ ] T003 `LastAction` レコードを追加し、`GameState` に `lastAction` の保持と `startHand` でのリセットを追加する。`applyAction` が適用した行動（種別と実際の金額）を返す。金額は `data-model.md` の `LastAction.amount` に従い、拠出額がリセットされる前に算出する（`mapoker-backend/src/main/java/com/mapoker/domain/game/LastAction.java`、`GameState.java`）
- [ ] T004 Flyway に `games.last_action`（jsonb、null 可）を追加する新規マイグレーションを作る。既存の `V*.sql` は編集しない（`mapoker-backend/src/main/resources/db/migration/V<次の番号>__add_last_action.sql`）
- [ ] T005 `PostgresGameRepository` で `last_action` の保存（`updateGame`）と復元（`toGameState`）を実装する。Testcontainers の統合テストで、保存と復元、null、ハンド開始でのリセットを確認する（`PostgresGameRepository.java`、`mapoker-backend/src/integrationTest/...`）

## Phase 3: User Story 1 - 誰が何をしたかを正確に吹き出しで見る (P1) 🎯 MVP

**Goal**: `last_action` を取得、アクション応答、配信で返す
**Independent Test**: `curl` で全種別の行動後に `last_action` を確認する

- [ ] T006 [P] [US1] `GameActionService.applyAction` が、アクション記録と同じ通し番号を `last_action.seq` に付けて保存すること、ショーダウン・配当・ブラインドでは更新されないこと、オフライン卓は null のままであることのテストを追加する（`mapoker-backend/src/test/java/com/mapoker/application/GameServiceTest.java`）
- [ ] T007 [US1] `GameActionService.applyAction` で `GameState.lastAction` に識別子を付けて保存する。#160 の自動解決の経路でも、プレイヤーの最後の行動が残ること（`GameActionService.java`）
- [ ] T008 [P] [US1] 応答のテストを追加する。`GameResponse.last_action` の形（`seq`、`player_index`、`type`、`amount`）、null の条件、WebSocket 配信で同じ値が出ること（`mapoker-backend/src/test/java/com/mapoker/interfaces/http/GameControllerTest.java`、`infrastructure/config/StompCompatibilityTest.java`）
- [ ] T009 [US1] `GameResponse` に `last_action` を追加し、`GameState.lastAction` から作る（`GameResponse.java`）

## Phase 4: User Story 2 - 吹き出しは新しい行動のときだけ出る (P1)

**Goal**: 画面は、未観測の seq のときだけ吹き出しを出し、差分推測を持たない
**Independent Test**: 純関数のテストと、2 ブラウザでの目視

- [ ] T010 [P] [US2] 観測の純関数のテストを追加する。初回は記録のみ、未観測の seq は表示、同じ seq は表示しない、null への変化は表示しない。種別と金額から文言（フォールド、チェック、コール、ベット、レイズ、オールイン）（`mapoker-frontend/src/lastAction.test.ts`）
- [ ] T011 [US2] `lastAction.ts` に純関数を実装し、`types.ts` に `LastAction` 型を追加する（`mapoker-frontend/src/lastAction.ts`、`types.ts`）
- [ ] T012 [US2] `TableArea.tsx` の差分推測の effect（`prevCurrentPlayerRef`、`prevPlayersRef`、`prevCurrentBetRef`、`prevStreetRef`）を削除し、`last_action` の観測に置き換える。表示の 1 秒の遅れと 4 秒後に消えるタイマーは残す（`mapoker-frontend/src/components/GameScreen/TableArea.tsx`）

## Phase 5: User Story 3 - 新しいハンドでは前のハンドの行動が残らない (P2)

- [ ] T013 [P] [US3] `startHand` 後に `last_action` が null になることのテストを、ドメインと取得結果の両方で追加する（`GameStateLastActionTest.java`、`GameServiceTest.java`）

## Phase 6: Polish & 文書・検証

- [ ] T014 [P] `last_action` の形式、金額の意味、null の条件を追記する（`docs/designs/API.md`）
- [ ] T015 [P] `games.last_action` の列を追記する（`docs/designs/db_schema.md`、必要なら `docs/designs/FLYWAY.md` の履歴）
- [ ] T016 [P] 現在の振る舞いとして、吹き出しが API の値で表示されること、初回は出ないことを追記する。「由来」に `20261216-000804-last-action-api` を足す（`docs/specs/table-play.md`）
- [ ] T017 `./mvnw verify`（JaCoCo の閾値は既知の既存失敗。テスト失敗がないこと）、`npm run lint`・`npm test`・`npm run build` を実行する
- [ ] T018 `quickstart.md` の 2 を `local` で確認し、`.specify/feature.json` が存在しない Feature を指さないことを確認する
- [ ] T019 `./harness/verify.sh` を実行し、失敗したチェックと終了コードを報告する

> 全タスク完了後、別手順として `/spec-archive` を行う。

## Dependencies & Execution Order

- T001 → Phase 2（T002 → T003、T004 → T005）→ US1（T006、T008 → T007、T009）→ US2（T010 → T011 → T012）→ US3 → Polish
- フロント（US2）は、バックエンドの API が固まった後に検証する

### Parallel Opportunities

- T002 と T004、T006 と T008、T010、T014〜T016
