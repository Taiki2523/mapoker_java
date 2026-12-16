# Tasks: 直近アクション（last_action）の API 化

**Input**: spec.md、plan.md、research.md、data-model.md、contracts/last-action.md、quickstart.md
**Tests**: 憲章 III により必須
**着手条件**: #164、#165、#166 が develop にマージされた後。開始時に develop を取り込み、Flyway の最新番号を再確認する

## Phase 1: Setup

- [X] T001 develop を取り込み、ベースラインを確認する（`./mvnw test`、`npm run lint`、`npm test`）。`db/migration` の最新番号を確認する。実装前は V17。フロントのベースラインは通過。バックエンドは Java エージェントを明示して実行し、ローカルポートを使う既存テスト 2 件はサンドボックス制約で失敗した。

## Phase 2: Foundational

- [X] T002 [P] `GameState.applyAction` が実際の金額を返すことのテストを追加する。fold・check は 0、call は増分、スタック不足のコールは出せた額、ストリートを進める最後のコールは増分、bet・raise は raise-to、all_in はストリートの合計額（`mapoker-backend/src/test/java/com/mapoker/domain/game/GameStateLastActionTest.java`）
- [X] T003 `LastAction` レコードを追加し、`GameState` に `lastAction` の保持と `startHand` でのリセットを追加する。`applyAction` が適用した行動（種別と実際の金額）を返す。金額は `data-model.md` の `LastAction.amount` に従い、拠出額がリセットされる前に算出する（`mapoker-backend/src/main/java/com/mapoker/domain/game/LastAction.java`、`GameState.java`）
- [X] T004 Flyway に `games.last_action`（jsonb、null 可）を追加する新規マイグレーションを作る。既存の `V*.sql` は編集しない（`mapoker-backend/src/main/resources/db/migration/V<次の番号>__add_last_action.sql`）
- [X] T005 `PostgresGameRepository` で `last_action` の保存（`updateGame`）と復元（`toGameState`）を実装する。Testcontainers の統合テストで、保存と復元、null、ハンド開始でのリセットを確認する（`PostgresGameRepository.java`、`mapoker-backend/src/test/java/com/mapoker/PostgresPersistenceIntegrationTest.java`）。統合テストは Docker ソケットにアクセスできず未実行。

## Phase 3: User Story 1 - 誰が何をしたかを正確に吹き出しで見る (P1) 🎯 MVP

**Goal**: `last_action` を取得、アクション応答、配信で返す
**Independent Test**: `curl` で全種別の行動後に `last_action` を確認する

- [X] T006 [P] [US1] `GameActionService.applyAction` が、アクション記録と同じ通し番号を `last_action.seq` に付けて保存すること、ショーダウン・配当・ブラインドでは更新されないこと、オフライン卓は null のままであることのテストを追加する（`mapoker-backend/src/test/java/com/mapoker/application/GameServiceTest.java`）
- [X] T007 [US1] `GameActionService.applyAction` で `GameState.lastAction` に識別子を付けて保存する。#160 の自動解決の経路でも、プレイヤーの最後の行動が残ること（`GameActionService.java`）
- [X] T008 [P] [US1] 応答のテストを追加する。`GameResponse.last_action` の形（`seq`、`player_index`、`type`、`amount`）、null の条件、WebSocket 配信で同じ値が出ること（`mapoker-backend/src/test/java/com/mapoker/interfaces/http/GameControllerTest.java`、`infrastructure/config/StompCompatibilityTest.java`）
- [X] T009 [US1] `GameResponse` に `last_action` を追加し、`GameState.lastAction` から作る（`GameResponse.java`）

## Phase 4: User Story 2 - 吹き出しは新しい行動のときだけ出る (P1)

**Goal**: 画面は、未観測の seq のときだけ吹き出しを出し、差分推測を持たない
**Independent Test**: 純関数のテストと、2 ブラウザでの目視

- [X] T010 [P] [US2] 観測の純関数のテストを追加する。リセット後の最初の受理状態は HTTP・WebSocket を問わず記録のみとし、取りこぼさず判定することを接続・再接続とゲーム切り替えの経路で確認する。初回 null も記録済みとし、以降は記録より大きい seq のみ表示する。通常の新ハンド開始では表示待ちを取り消し、最初の行動の WebSocket 配信よりハンド開始時点の GET が遅れた場合は表示待ちを維持することを確認する。表示済みは既存のタイマーで消える。seq と種別は `data-model.md` を参照。種別と金額から文言（フォールド、チェック、コール、ベット、レイズ、オールイン）（`mapoker-frontend/src/lastAction.test.ts`）
- [X] T011 [US2] `lastAction.ts` に純関数を実装し、`types.ts` に `LastAction` 型を追加する。seq と種別は `data-model.md` を参照する（`mapoker-frontend/src/lastAction.ts`、`types.ts`）
- [X] T012 [US2] `TableArea.tsx` の差分推測の effect（`prevCurrentPlayerRef`、`prevPlayersRef`、`prevCurrentBetRef`、`prevStreetRef`）を削除し、`last_action` の観測に置き換える。接続・再接続（onConnect）とゲーム切り替えで観測をリセットし、HTTP・WebSocket の最初の受理状態を記録する。seq と種別は `data-model.md` を参照。直前に受理した状態が `finished` で、次の状態が `finished` 以外かつ `last_action` が null の場合に限り、表示待ちを取り消す。判定は `lastAction.ts` の観測側で行う。表示の 1 秒の遅れと 4 秒後に消えるタイマーは残す（`mapoker-frontend/src/components/GameScreen/TableArea.tsx`）

## Phase 5: User Story 3 - 新しいハンドでは前のハンドの行動が残らない (P2)

- [X] T013 [P] [US3] `startHand` 後に `last_action` が null になることのテストを、ドメインと取得結果の両方で追加する（`GameStateLastActionTest.java`、`GameServiceTest.java`）

## Phase 6: Polish & 文書・検証

- [X] T014 [P] `last_action` の形式、金額の意味、null の条件を追記する（`docs/designs/API.md`）
- [X] T015 [P] `games.last_action` の列を追記する（`docs/designs/db_schema.md`、必要なら `docs/designs/FLYWAY.md` の履歴）
- [X] T016 [P] 現在の振る舞いとして、吹き出しが API の値で表示されること、初回は出ないことを追記する。「由来」に `20261216-000804-last-action-api` を足す（`docs/specs/table-play.md`）
- [x] T017 `./mvnw -q -o spotless:check test` と `npm run lint`・`npm test`・`npm run build` を実行する。フロントの 3 チェックは通過。バックエンドは Spotless を解決できず終了コード 1。Java エージェントを明示しローカルポートを必要とする既存の 2 テストを除いた `test` は通過。PostgreSQL 統合テストは Docker にアクセスできず未実行。
- [x] T018 `quickstart.md` の 2 を `local` で確認し、`.specify/feature.json` が存在しない Feature を指さないことを確認する
- [x] T019 `./harness/verify.sh` を実行し、失敗したチェックと終了コードを報告する

> 全タスク完了後、別手順として `/spec-archive` を行う。

## Dependencies & Execution Order

- T001 → Phase 2（T002 → T003、T004 → T005）→ US1（T006、T008 → T007、T009）→ US2（T010 → T011 → T012）→ US3 → Polish
- フロント（US2）は、バックエンドの API が固まった後に検証する

### Parallel Opportunities

- T002 と T004、T006 と T008、T010、T014〜T016

## Phase 7: Convergence

- [x] T020 `docs/specs/table-play.md` の契約節に、`last_action` の応答・配信経路、形式、種別ごとの金額の意味、`games.last_action` への永続化とハンド開始時のリセットを反映し、詳細は `docs/designs/API.md` と `docs/designs/db_schema.md` を参照できるようにする（FR-010 / partial）。
