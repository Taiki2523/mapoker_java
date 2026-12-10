---
description: "手番通知サウンドのタスク一覧"
---

# Tasks: 手番通知サウンド

**Input**: `specs/20261208-230832-turn-sound/` の plan.md, spec.md, research.md, data-model.md, quickstart.md

**Prerequisites**: plan.md, spec.md

**Tests**: plan.md の決定事項 5 に従い、判定ロジックと設定の読み書きに Vitest を使う。

**Organization**: ユーザーストーリー単位で独立して実装・検証できるようにする。すべてフロントエンド（`mapoker-frontend/`）の変更で、バックエンドは変更しない（FR-008）。

## Format: `[ID] [P?] [Story] Description`

## Phase 1: Setup

- [X] T001 `mapoker-frontend/package.json` に devDependency `vitest` を追加し、`"test": "vitest run"` スクリプトを追加する。`mapoker-frontend/package-lock.json` を `npm install` で更新する
- [X] T002 `mapoker-frontend/vite.config.ts` の先頭に `/// <reference types="vitest/config" />` を追加し、Vitest の設定（`test.environment: 'node'`、`include: ['src/**/*.test.ts']`）を足す。`npm run build`（`tsc -b`）がテストファイルで型エラーにならないこと（必要なら `mapoker-frontend/tsconfig.app.json` の `exclude` に `src/**/*.test.ts` を追加）と、`npm test` が 0 件でも設定エラーにならないことを確認する

---

## Phase 2: Foundational（全ストーリーの前提）

- [X] T003 `mapoker-frontend/src/turnSound.ts` を新規作成し、純関数を 2 つ実装する。(a) `isTurnSoundActive({ isMyTurn, status, isSpectator })` は `isMyTurn && status === 'in_progress' && !isSpectator` を返す（FR-005）。(b) `shouldPlayTurnSound({ initialized, prevActive, active, enabled })` は `initialized && enabled && !prevActive && active` のときだけ true を返す（research.md R3、data-model.md の状態遷移）
- [X] T004 `mapoker-frontend/src/turnSound.test.ts` を新規作成し、`shouldPlayTurnSound` の全組み合わせ（初回観測は false、継続中は false、false→true のみ true、無効時は false）と、`isTurnSoundActive` が観戦・`showdown`・`finished`・他者の手番で false になることを検証する
- [X] T005 `mapoker-frontend/src/hooks/useTurnSound.ts` を新規作成する。引数は `{ isMyTurn, status, isSpectator, enabled, onPlay }`。`isTurnSoundActive` で `active` を求め、`useRef` で `initialized` と `prevActive` を保持して `useEffect` 内で `shouldPlayTurnSound` を呼び、true なら `onPlay()` する。最初の観測では記録のみ。既存の `prevIsMyTurnRef`（`App.tsx`）は変更しない
- [X] T006 `mapoker-frontend/src/App.tsx` で `useTurnSound` を呼び出す。`isMyTurn`・`game?.status`・`isSpectator` は既存の値を渡し、新たな手番判定を追加しない（FR-002）

- [X] T011 `mapoker-frontend/src/turnSound.ts` に `loadTurnSoundSettings()` と `saveTurnSoundSettings()` を追加する。キーは `mapoker_turn_sound`（JSON）。`enabled` と `volume` の既定値と検証は `data-model.md` の `サウンド設定.enabled`、`サウンド設定.volume` に従う。読み込み失敗・不正値は既定値に戻す（FR-003、FR-004）
- [X] T012 `mapoker-frontend/src/turnSound.test.ts` に設定の読み書きテストを追加する。`localStorage` をスタブし、未保存で `enabled=false`、不正 JSON・範囲外 `volume`・型違いで既定値に戻ること、保存した値が復元されることを検証する（`サウンド設定.enabled`、`サウンド設定.volume`）

**Checkpoint**: `npm run lint` と `npm test` が成功する。この時点では `onPlay` は何もしなくてよい

---

## Phase 3: User Story 1 - 手番になったら音で気づける (Priority: P1) 🎯 MVP

**Goal**: 手番が自分に移った瞬間に通知音が 1 回鳴る。

**Independent Test**: quickstart.md の手動確認 4〜6。サウンド有効の状態で相手のアクション後に 1 回鳴り、再取得・リロード・観戦・終了時には鳴らない。

- [X] T007 [US1] `mapoker-frontend/src/turnSound.ts` に `playTurnSound(volume)` を追加する。`AudioContext` はモジュール内で遅延生成し、`state !== 'running'` なら何もしない。`OscillatorNode` 2 音（約 0.3 秒）と `GainNode`（`volume` 適用）で合成し、例外は握りつぶす（FR-006、research.md R1・R2）
- [X] T008 [US1] `mapoker-frontend/src/turnSound.test.ts` に `playTurnSound` のテストを追加する。`AudioContext` をスタブし、suspended では発音しないこと、例外を投げないことを検証する
- [X] T009 [US1] `mapoker-frontend/src/turnSound.ts` に `unlockTurnSound()`（`AudioContext` を生成して `resume()`）を追加し、`mapoker-frontend/src/App.tsx` で `loadTurnSoundSettings().enabled` が true の場合に最初の `pointerdown` で一度だけ呼ぶ（research.md R2）
- [X] T010 [US1] `mapoker-frontend/src/App.tsx` の `useTurnSound` の `onPlay` に `playTurnSound(settings.volume)` を接続する。`settings` は `loadTurnSoundSettings()` の結果を `useState` で保持する（US1 の動作確認は `localStorage` に `{"enabled":true,"volume":0.5}` を手で入れて行う。トグル UI は US2 の T015）

**Checkpoint**: `localStorage` を手で有効にした状態で、手番移行時に 1 回鳴ることを手動確認する

---

## Phase 4: User Story 2 - サウンドのオン/オフを選べる (Priority: P2)

**Goal**: 初回は無効。切り替え操作で有効化でき、設定は保持される。

**Independent Test**: quickstart.md の手動確認 3 と 7（再読み込み後も設定が残る）。

- [X] T013 [US2] `mapoker-frontend/src/App.tsx` で、T010 の設定 state の更新時に `saveTurnSoundSettings()` を呼ぶハンドラを実装し、`useTurnSound` の `enabled` に渡す
- [X] T014 [US2] `mapoker-frontend/src/i18n.ts` に文言（サウンド、手番通知音のオン/オフ）を追加する。既存の i18n の形式に合わせる
- [X] T015 [US2] `mapoker-frontend/src/components/GameScreen/index.tsx` に Props（`turnSoundEnabled`、`onToggleTurnSound`）を追加し、既存のスタックモード切替の近くにトグルを置く。オンにするクリックの中で `unlockTurnSound()` を呼ぶ（自動再生制限の回避）。`mapoker-frontend/src/App.tsx` から Props を渡す

**Checkpoint**: 初回は無音。トグルを有効にすると鳴り、再読み込み後も設定が保たれる

---

## Phase 5: User Story 3 - 音量を調整できる (Priority: P3)

**Goal**: 通知音の音量を変更できる。

**Independent Test**: quickstart.md の手動確認 7（音量スライダー）。

- [X] T016 [US3] `mapoker-frontend/src/components/GameScreen/index.tsx` に音量スライダー（`input type="range"`、0〜1）を追加し、`turnSoundVolume` と `onChangeTurnSoundVolume` を Props に追加する。トグルが有効のときだけ表示する
- [X] T017 [US3] `mapoker-frontend/src/i18n.ts` に音量の文言を追加する
- [X] T018 [US3] `mapoker-frontend/src/App.tsx` で音量変更ハンドラを実装し、`saveTurnSoundSettings()` で保存する。`サウンド設定.volume` の範囲（0〜1）に丸める

**Checkpoint**: 音量を変えると鳴る大きさが変わり、再読み込み後も保たれる

---

## Phase 6: Polish & 統合

- [X] T019 `harness/checks` に `cd mapoker-frontend && npm ci && npm run lint` と `cd mapoker-frontend && npm test` を追加する（接頭辞なし = ローカルのみ。既存 CI は `.github/workflows/ci.yml` が担当）
- [X] T019a `.github/workflows/ci.yml` の `frontend-lint` ジョブの lint の後に `npm test` のステップを追加する。ジョブ名や他のジョブは変更しない
- [X] T020 `cd mapoker-frontend && npm run lint && npm test && npm run build` を実行し、すべて終了 0 を確認する
- [X] T021 リポジトリルートで `./harness/verify.sh` を実行し、全チェックの終了 0 を確認する
- [X] T022 quickstart.md の手動確認（ブラウザ 2 つ）を実施し、結果を報告する。手番移行から音が鳴るまでが 1 秒以内に感じられること（SC-001）も観察する。実施できない項目は理由とともに未検証として報告する
  - 2026-12-10 結果: 利用者が確認し、確認観点に問題なし。同じプレイヤーがストリートの最後と次の最初に続けて行動する場合は鳴らない（spec.md の Edge Cases どおり）
- [X] T023 `docs/features/turn-sound.md` のステータスを実装状況に合わせて更新し、音源を同梱せず Web Audio で合成する決定（plan.md 決定事項 1）を追記する

---

## Dependencies & Execution Order

- Setup（T001-T002）→ Foundational（T003-T006 と設定の読み書き T011-T012）→ US1 → US2 → US3 → Polish
- US2 は T010 の設定 state にトグルとハンドラを足すため US1 の後。US3 は US2 の設定保存を使うため US2 の後
- 並列: T014（`i18n.ts`）と T017（`i18n.ts` の別追記）は互いに別タスクとして順に行う。`turnSound.test.ts` と `App.tsx` を触るタスクはすべて直列

## Implementation Strategy

- **MVP**: Phase 1〜3（US1）。`localStorage` を手で有効にした状態で手番通知が動作する。US1 単独ではマージせず、本番に出す最小単位は US2 まで（初回無効・切替が必須）
- 各 Checkpoint で `npm run lint` と `npm test` を実行する

## Phase 7: Convergence

- [X] T024 `mapoker-frontend/src/turnSound.ts` に純関数 `isTurnSoundReady({ hasGame, mySeat })`（`hasGame && mySeat !== null`）を追加し、`mapoker-frontend/src/turnSound.test.ts` で `mySeat` 未確定・`game` なしでは false、両方あれば true になることを検証する per plan: R4 純関数でテスト (partial)
- [X] T025 `mapoker-frontend/src/App.tsx` の `useTurnSound` の `ready` を `isTurnSoundReady({ hasGame: game !== null, mySeat })` に変更し、`mySeat` が `game` より遅れて確定しても、読み込み直後に鳴らないようにする per spec Edge Cases・US1/AC2 (partial)

## Phase 8: ストリート移行時の通知

T003〜T005 は当初の実装を記録したもので、現在の判定は T026 を参照する。

- [X] T026 API の `game.street` を使い、自分の手番のままストリートが進んだ時も 1 回通知する。通知対象が続く間の観測済みストリートを記録し、古い GET による往復で重複再生しないことを単体テストで検証する。関連文書を更新する。
- [X] T027 quickstart.md に沿って、オンライン・オフラインテーブルでストリート移行と再取得時の通知音を手動確認する。
  - 2026-12-10 結果: 利用者が 4 点（ストリート移行で自分の手番が続く時、相手の行動で手番が移ると同時にストリートが進む時、同一ストリートの再読み込み、オフラインテーブル）を確認し、問題なし
