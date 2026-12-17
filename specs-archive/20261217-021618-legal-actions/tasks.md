---
description: "合法手をサーバーが返すための実装タスク"
---

# Tasks: 合法手をサーバーが返す

**設計文書** [spec.md](spec.md)、[plan.md](plan.md)、[data-model.md](data-model.md)、[research.md](research.md)、[API 契約](contracts/legal-actions.md)、[quickstart.md](quickstart.md)

## Phase 1 — 着手準備

- [X] T001 Claude 担当。実装開始時に `origin/develop` の取り込み状況を確認し、必要なら取り込む。`specs/20261217-021618-legal-actions/plan.md` の着手条件と `docs/specs/table-play.md` を基準に、既存のコール、開始時の自動進行、接続・吹き出しのテストを確認する。

## Phase 2 — 共通の前提

- [X] T002 `mapoker-backend/src/main/java/com/mapoker/domain/rules/ActionValidator.java` と `mapoker-backend/src/main/java/com/mapoker/domain/game/GameState.java` で既存の最小レイズ幅 `max(BB, currentBet)` を共用し、通常レイズとオールインでの比較基準を維持する。後続の `LegalActions` も同じ計算を使う。`GameState` のクラス説明にはレイズ幅と raise-to 下限を区別して記載する（FR-006、FR-012）。

## Phase 3 — US1 画面で選べる額と操作がサーバーの判定と一致する（P1）

**独立テスト** オンライン卓とオフライン卓で、既投入 100・残り 900 のレイズ上限が 1000 になり、送信後に残りが 0 になることを確認する。チェック時のフォールド、再オープンされない行動済み席、最小レイズ未満の残り、30 の短いオールイン後の下限 130 も確認する。

- [X] T009 [P] [US1] `mapoker-frontend/src/betting.test.ts` に、送信種別の選択、範囲なし、最小＝最大、手番を維持したままの範囲変更、プリセット候補の下限への切り上げと上限超過の除外、全額プリセットが raise-to 上限になることのテストを先に書く。
- [X] T010 [P] [US1] `mapoker-frontend/src/types.ts` の `GameState` に、[API 契約](contracts/legal-actions.md)どおりの nullable な `legal_actions` と省略可能な操作キーを型付けする。
- [X] T011 [US1] `mapoker-frontend/src/betting.ts` に合法手から額の範囲と `bet` / `raise` の送信種別を選ぶ純関数を実装する。現行のプリフロップ倍率とポット比を使い、FR-010 の範囲処理と全額プリセットを実装する（T009、T010 の後）。
- [X] T012 [US1] `mapoker-frontend/src/App.tsx`、`mapoker-frontend/src/components/GameScreen/index.tsx`、`mapoker-frontend/src/components/GameScreen/OfflineGameScreen.tsx`、`mapoker-frontend/src/components/GameScreen/ActionPanel.tsx` で既存の独自計算を合法手に置き換える。手番・進行中・観戦の既存ガードに合法手の有無を加え、チェック時は画面でフォールドを無効化する。コール額を表示して `amount: 0` を送る。範囲がなければ額の選択を無効化し、手番開始時は最小額に設定し、表示・送信時には最新の範囲に収める（T008、T011 の後）。
- [x] T013 [US1] `specs/20261217-021618-legal-actions/quickstart.md` と US1 の受け入れシナリオに沿って両卓を確認する。`mapoker-frontend/src/App.tsx` と `mapoker-frontend/src/hooks/useGameConnection.ts` の既存の状態受理経路で、HTTP・共通配信の合法手が最新の状態に追随し、本人宛手札通知後も保持されることを確認する。既存の `mapoker-frontend/src/hooks/useGameConnection.test.ts` と `mapoker-frontend/src/hooks/useGameConnection.lastAction.test.ts` で古い取得の扱い、初回接続・再接続・吹き出しの回帰を確認する。

## Phase 4 — US2 API の応答だけで打てる手が分かる（P2）

**独立テスト** GET の `current_player` と `legal_actions` でアクションを選び、画面なしで 1 ハンドを終了まで進める。GET・アクション応答・共通配信の同一状態を照合し、拒否時に状態が変わらないこと、行動可能な手番がない場合や非進行中に `null` が返ることを確認する。

- [X] T005 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/domain/game/GameStateLegalActionsTest.java` に合法手の往復テストを先に書く。各候補を同じ初期状態から `applyAction` に送り、掲載されない操作と額の境界外を拒否して状態が変わらないことを確認する。ベット・レイズの最小、最大、最小−1、最大＋1、最小＝最大、BB がチェックできる手番、ストラドル、BB 未満のスタック、短いオールイン後の行動済み・未行動、コール相当のオールインを含める。BB 未満・ベットなしのケースで期待するキーは `fold`・`check`・`all_in` とする。`minTo` が `int` の上限を超える大きな BB では `raise` が含まれないことを確認する。拒否する額は FR-005 に従い、`fold`・`check`・`all_in` の入力額の扱いは変えない。「小さいブラインドを拠出済みで残りが足りる」など同じストリートが継続する状態で、掲載された `call.amount` と `0` を別々に送り、どちらも **コール後の `contributed` が `current_bet` と一致する**ことを確認する。残りが差額以下の場合は残り全額を払い、`call` と `all_in` の両方を返すことも確認する。不一致の正額と負値は拒否を確認する。
- [X] T006 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/interfaces/http/GameControllerTest.java` と `mapoker-backend/src/test/java/com/mapoker/infrastructure/messaging/GameEventPublisherTest.java` に契約テストを先に書く。同一状態の GET（着席者・観戦者）、POST の応答と `/topic/tables/{id}/game` 配信で値が一致し、操作キーの省略とトップレベルの明示的な `null` を確認する。単体ゲームの初回開始前、開始時の強制拠出だけでリバー・ショーダウンまで進むオンラインハンド（ボード 5 枚）、終了後を含める。オフラインの開始時自動進行ではカードの未配布と合法手 `null` を確認する。
- [X] T007 [US2] `mapoker-backend/src/main/java/com/mapoker/domain/rules/LegalActions.java` に既存の検証と同じ `TableState` / `PlayerState` に基づく純粋な算出を追加する。[data-model.md](data-model.md#legalactions保存しない) の `LegalActions.fold`、`LegalActions.check`、`LegalActions.call`、`LegalActions.bet`、`LegalActions.raise`、`LegalActions.all_in` の型・出現条件・値を実装する。`mapoker-backend/src/main/java/com/mapoker/domain/game/GameState.java` に `legalActions()` を追加し、現行のアクション検証と同じ手番・状態を使い、[data-model.md の null 条件](data-model.md#全体が-null-になる条件)を適用する（T004、T005 の後）。
- [X] T008 [US2] `mapoker-backend/src/main/java/com/mapoker/interfaces/http/dto/GameResponse.java` の共通変換に合法手 DTO を追加する。HTTP と WebSocket の既存の `GameResponse.from` 経路を使い、[API 契約](contracts/legal-actions.md)のキー省略、額、トップレベルの明示的な `null` を実装する。閲覧者別のホールカードや `last_action` の既存条件を維持する（T006、T007 の後）。

## Phase 5 — US3 未行動の人は短いオールインの後もレイズできる（P3）

**独立テスト** A がベット、B が最小未満でオールインした後、未行動の C が最小以上でレイズでき、再オープンされることを確認する。C がコールする分岐では行動済みの A のレイズが拒否されることを確認する。

- [X] T003 [US3] `mapoker-backend/src/test/java/com/mapoker/domain/game/GameStateBettingTest.java` に上記 2 分岐の回帰テストを先に書く。未行動の C のレイズを受理するテストが現行コードで失敗することを確認し、行動済みの A の拒否と、C のレイズ後に他の席が再びレイズ可能になることも検証する。
- [X] T004 [US3] `mapoker-backend/src/main/java/com/mapoker/domain/rules/ActionValidator.java` の `raise` の再オープン条件を `!raiseOpen && hasActed` に変更する。拒否時のエラー文言と `GameState.applyAction` の既存の再オープン処理を維持し、T003 を通す（FR-007）。

## 最終 Phase — 文書・検証・アーカイブ

- [x] T014 [P] Claude 担当。`CLAUDE.md` の最小レイズを FR-006 に合わせ、最小レイズ幅 `max(BB, currentBet)` と raise-to 下限 `currentBet + max(BB, currentBet)` を区別する。
- [X] T015 [P] `docs/designs/API.md` と `docs/designs/RULES.md` に合法手の契約、現行の `call` 入力と支払額、raise-to 下限、短いオールイン後の行動済み・未行動の扱いを反映する。
- [x] T016 `specs/20261217-021618-legal-actions/quickstart.md` に沿って Maven、Vitest、フロントのビルドと lint、curl、ブラウザを確認する。Claude が `harness/verify.sh` を実行し、失敗チェックと終了コードを記録する。
- [x] T017 Claude が収束確認と利用者の確認を経て `docs/specs/table-play.md` に合法手・画面・FR-007 を反映する。現行のコール、開始時の自動進行、接続・吹き出しの規定を維持する。`AGENTS.md` の仕様ライフサイクルと `.agents/skills/spec-archive/SKILL.md` に従って Feature をアーカイブし、反映とアーカイブを含む最終差分で `harness/verify.sh` の成功と別セッションのレビューを確認する。

## 依存関係と実行順

- フェーズ見出しは仕様の優先順位順。実行は T001 → T002 → US3（T003–T004）→ US2（T005–T008）→ US1 の画面統合・確認（T012–T013）→ T014–T017。
- US3 は API や画面なしで検証できる。US2 は FR-007 の判定に依存するが、画面なしで検証できる。US1 は公開 API に依存し、短いオールインのシナリオは FR-007 に依存する。
- テストを先に書き、新規の振る舞いについて失敗を確認してから対応する実装に進む。

## 並行作業の例

- US1 の T009 と T010 は、API 契約を基に別ファイルで進められる。T011 までをバックエンド作業と並行できる。
- US2 の T005 と T006 は、ドメイン往復と HTTP・配信のテストを別ファイルで進められる。
- US3 の T003 → T004 は同じ回帰条件を使うため直列とし、US1 の T009・T010 と並行できる。
- 共通文書の T014 と T015 は別ファイルで進められる。T016 は全ストーリーと文書の完了後に行う。

## 実装戦略

最初に US3 のルールを単独で検証し、次に US2 の API を curl で確認する。利用者向け MVP は US1 の両卓での操作までとし、その成立に必要な US2 と US3 を含める。

## Phase 7: Convergence

- [x] T018 `docs/specs/table-play.md` に、ベットもレイズもできない手番では額を選べないことを明記する。短いオールイン後に未行動の席がレイズできるのは、最小レイズ額に届くなど通常の条件を満たす場合であることも明記する（FR-006、FR-007、FR-010、FR-012、T017、partial）。
