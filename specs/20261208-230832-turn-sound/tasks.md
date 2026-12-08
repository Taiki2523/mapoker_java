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

- [ ] T001 `mapoker-frontend/package.json` に devDependency `vitest` を追加し、`"test": "vitest run"` スクリプトを追加する。`mapoker-frontend/package-lock.json` を `npm install` で更新する
- [ ] T002 `mapoker-frontend/vite.config.ts` に Vitest の設定（`test.environment: 'node'`、`include: ['src/**/*.test.ts']`）を追加し、`npm test` が 0 件でも設定エラーにならないことを確認する

---

## Phase 2: Foundational（全ストーリーの前提）

- [ ] T003 `mapoker-frontend/src/turnSound.ts` を新規作成し、純関数 `shouldPlayTurnSound({ initialized, prevActive, active, enabled })` を実装する。`initialized && enabled && !prevActive && active` のときだけ true を返す（research.md R3、data-model.md の状態遷移）
- [ ] T004 [P] `mapoker-frontend/src/turnSound.test.ts` を新規作成し、`shouldPlayTurnSound` の全組み合わせを検証する（初回観測は false、継続中は false、false→true のみ true、無効時は false）
- [ ] T005 `mapoker-frontend/src/hooks/useTurnSound.ts` を新規作成する。引数は `{ isMyTurn, status, isSpectator, enabled, onPlay }`。`active = isMyTurn && status === 'in_progress' && !isSpectator` を計算し、`useRef` で `initialized` と `prevActive` を保持して `useEffect` 内で `shouldPlayTurnSound` を呼び、true なら `onPlay()` する。最初の観測では記録のみ。既存の `prevIsMyTurnRef`（`App.tsx`）は変更しない
- [ ] T006 `mapoker-frontend/src/App.tsx` で `useTurnSound` を呼び出す。`isMyTurn`・`game?.status`・`isSpectator` は既存の値を渡し、新たな手番判定を追加しない（FR-002）

**Checkpoint**: `npm run lint` と `npm test` が成功する。この時点では `onPlay` は何もしなくてよい

---

## Phase 3: User Story 1 - 手番になったら音で気づける (Priority: P1) 🎯 MVP

**Goal**: 手番が自分に移った瞬間に通知音が 1 回鳴る。

**Independent Test**: quickstart.md の手動確認 4〜6。サウンド有効の状態で相手のアクション後に 1 回鳴り、再取得・リロード・観戦・終了時には鳴らない。

- [ ] T007 [US1] `mapoker-frontend/src/turnSound.ts` に `playTurnSound(volume)` を追加する。`AudioContext` はモジュール内で遅延生成し、`state !== 'running'` なら何もしない。`OscillatorNode` 2 音（約 0.3 秒）と `GainNode`（`volume` 適用）で合成し、例外は握りつぶす（FR-006、research.md R1・R2）
- [ ] T008 [P] [US1] `mapoker-frontend/src/turnSound.test.ts` に `playTurnSound` のテストを追加する。`AudioContext` をスタブし、suspended では発音しないこと、例外を投げないことを検証する
- [ ] T009 [US1] `mapoker-frontend/src/turnSound.ts` に `unlockTurnSound()`（`AudioContext` を生成して `resume()`）を追加し、`mapoker-frontend/src/App.tsx` で保存済み設定が有効な場合に最初の `pointerdown` で一度だけ呼ぶ（research.md R2）
- [ ] T010 [US1] `mapoker-frontend/src/App.tsx` の `useTurnSound` の `onPlay` に `playTurnSound(settings.volume)` を接続する。`settings` はこの段階では `{ enabled: true, volume: 0.5 }` の暫定値でよい（T012 で置き換える）

**Checkpoint**: 暫定で有効にした状態で、手番移行時に 1 回鳴ることを手動確認する

---

## Phase 4: User Story 2 - サウンドのオン/オフを選べる (Priority: P2)

**Goal**: 初回は無効。切り替え操作で有効化でき、設定は保持される。

**Independent Test**: quickstart.md の手動確認 3 と 7（再読み込み後も設定が残る）。

- [ ] T011 [US2] `mapoker-frontend/src/turnSound.ts` に `loadTurnSoundSettings()` と `saveTurnSoundSettings()` を追加する。キーは `mapoker_turn_sound`（JSON）。`enabled` と `volume` の既定値と検証は `data-model.md` の `サウンド設定.enabled`、`サウンド設定.volume` に従う。読み込み失敗・不正値は既定値に戻す（FR-003、FR-004）
- [ ] T012 [P] [US2] `mapoker-frontend/src/turnSound.test.ts` に設定の読み書きテストを追加する。`localStorage` をスタブし、未保存で `enabled=false`、不正 JSON・範囲外 `volume`・型違いで既定値に戻ること、保存した値が復元されることを検証する（`サウンド設定.enabled`、`サウンド設定.volume`）
- [ ] T013 [US2] `mapoker-frontend/src/App.tsx` で設定を `useState`（初期値は `loadTurnSoundSettings()`）として保持し、変更時に `saveTurnSoundSettings()` を呼ぶ。T010 の暫定値を置き換え、`useTurnSound` の `enabled` に渡す
- [ ] T014 [P] [US2] `mapoker-frontend/src/i18n.ts` に文言（サウンド、手番通知音のオン/オフ）を追加する。既存の i18n の形式に合わせる
- [ ] T015 [US2] `mapoker-frontend/src/components/GameScreen/index.tsx` に Props（`turnSoundEnabled`、`onToggleTurnSound`）を追加し、既存のスタックモード切替の近くにトグルを置く。オンにするクリックの中で `unlockTurnSound()` を呼ぶ（自動再生制限の回避）。`mapoker-frontend/src/App.tsx` から Props を渡す

**Checkpoint**: 初回は無音。トグルを有効にすると鳴り、再読み込み後も設定が保たれる

---

## Phase 5: User Story 3 - 音量を調整できる (Priority: P3)

**Goal**: 通知音の音量を変更できる。

**Independent Test**: quickstart.md の手動確認 7（音量スライダー）。

- [ ] T016 [US3] `mapoker-frontend/src/components/GameScreen/index.tsx` に音量スライダー（`input type="range"`、0〜1）を追加し、`turnSoundVolume` と `onChangeTurnSoundVolume` を Props に追加する。トグルが有効のときだけ表示する
- [ ] T017 [P] [US3] `mapoker-frontend/src/i18n.ts` に音量の文言を追加する
- [ ] T018 [US3] `mapoker-frontend/src/App.tsx` で音量変更ハンドラを実装し、`saveTurnSoundSettings()` で保存する。`サウンド設定.volume` の範囲（0〜1）に丸める

**Checkpoint**: 音量を変えると鳴る大きさが変わり、再読み込み後も保たれる

---

## Phase 6: Polish & 統合

- [ ] T019 `harness/checks` に `cd mapoker-frontend && npm ci && npm run lint` と `cd mapoker-frontend && npm test` を追加する（接頭辞なし = ローカルのみ）
- [ ] T020 `cd mapoker-frontend && npm run lint && npm test && npm run build` を実行し、すべて終了 0 を確認する
- [ ] T021 リポジトリルートで `./harness/verify.sh` を実行し、全チェックの終了 0 を確認する
- [ ] T022 quickstart.md の手動確認（ブラウザ 2 つ）を実施し、結果を報告する。実施できない項目は理由とともに未検証として報告する
- [ ] T023 `docs/features/turn-sound.md` のステータスを実装状況に合わせて更新し、音源を同梱せず Web Audio で合成する決定（plan.md 決定事項 1）を追記する

---

## Dependencies & Execution Order

- Setup（T001-T002）→ Foundational（T003-T006）→ US1 → US2 → US3 → Polish
- US2 は T010 の暫定値を置き換えるため US1 の後。US3 は US2 の設定保存を使うため US2 の後
- 並列: T004（T003 の後）、T008、T012、T014、T017 は別ファイル（`turnSound.test.ts` の追加は同一ファイルのため、同時編集は避ける）

## Implementation Strategy

- **MVP**: Phase 1〜3（US1）。暫定で有効にした状態で手番通知が動作する。ただし本番に出す最小単位は US2 まで（初回無効・切替が必須）
- 各 Checkpoint で `npm run lint` と `npm test` を実行する
