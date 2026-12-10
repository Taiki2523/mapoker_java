# Implementation Plan: 手番通知サウンド

**Branch**: `feat/turn-sound` | **Date**: 2026-12-08 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/20261208-230832-turn-sound/spec.md`

## Summary

フロントエンドのみの変更。既存の `isMyTurn`（`current_player === mySeat`）、`game.status`、観戦フラグ、API の `game.street` を使い、通知対象に変わった時と、通知対象のまま未観測のストリートを取得した時に短い通知音を 1 回鳴らす。音は Web Audio API で合成し（音源ファイルを持たない）、有効/無効と音量は `localStorage` に保存する。判定ロジックは副作用のない純関数に切り出し、ユニットテストで検証する。バックエンド・API・DB は変更しない。

## Technical Context

**Language/Version**: TypeScript 5.9 / React 19（Vite）

**Primary Dependencies**: 既存のみ。テスト用に Vitest を devDependency として追加（下記「決定事項」）

**Storage**: ブラウザ `localStorage`（`mapoker_turn_sound`: `{enabled, volume}`）。サーバー保存なし

**Testing**: Vitest（純関数 `observeTurnSound` と設定の読み書き）。`npm run lint`、`npm run build`、手動確認（quickstart.md）

**Target Platform**: モダンブラウザ（Chrome / Safari / Firefox）。モバイル Safari の自動再生制限を考慮

**Project Type**: web（既存 `mapoker-frontend`）

**Performance Goals**: 手番移行から 1 秒以内に再生（SC-001）。状態更新の受信後は同期的に再生要求

**Constraints**: ゲームロジックをフロントに足さない（CLAUDE.md）。新規の手番判定は作らず既存 `isMyTurn` を再利用。再生失敗は握りつぶしてゲーム操作を妨げない

**Scale/Scope**: 新規ファイル 3〜4、既存 `App.tsx` / `GameScreen` の小修正、i18n 文言追加

## Constitution Check

| 原則 | 判定 | 根拠 |
|---|---|---|
| I. ゲームロジックはバックエンドのみ | 適合 | 判定入力は API 由来の `current_player` / `status` / `game.street`。新たな進行判定を作らない（純関数は通知対象が続く間に観測した値との照合のみ） |
| II. ドメイン層は非依存 | 適合（対象外） | バックエンド変更なし |
| III. テストで守る | 適合 | 判定関数に Vitest。バックエンドの JaCoCo 85% は影響なし |
| IV. Flyway 追記のみ | 適合（対象外） | DB 変更なし |
| V. 機密をコミットしない | 適合 | 機密なし。音源ファイルを持たずライセンス問題も回避 |

設計後の再評価: 適合（違反なし、Complexity Tracking 不要）。

## Project Structure

### Documentation (this feature)

```text
specs/20261208-230832-turn-sound/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
└── checklists/requirements.md
```

`contracts/` は作らない（外部 API・メッセージ形式の変更がなく、公開する新規インターフェースがないため）。

### Source Code

```text
mapoker-frontend/src/
├── turnSound.ts                 # 新規: observeTurnSound（純関数）、設定の load/save、playTurnSound（Web Audio）
├── turnSound.test.ts            # 新規: Vitest
├── hooks/useTurnSound.ts        # 新規: isMyTurn の変化を監視して再生。初回観測では鳴らさない
├── App.tsx                      # 変更: useTurnSound を呼び、設定 state を GameScreen に渡す
├── components/GameScreen/index.tsx  # 変更: オン/オフ・音量 UI（既存の stackMode トグルの近く）
└── i18n.ts                      # 変更: 文言追加
mapoker-frontend/package.json    # 変更: vitest 追加、"test" スクリプト
harness/checks                   # 変更: フロントの lint / test を必須チェックに登録
```

**Structure Decision**: 既存の hooks / 単一ファイルユーティリティの流儀に合わせる。コンポーネントの新設はせず、既存の GameScreen にトグルを置く。

## 決定事項

1. **音の生成**: 音源ファイルではなく Web Audio API のオシレーターで短い 2 音を合成する。理由: ファイル配置・ライセンス・読み込み失敗がなくなり、`docs/features/turn-sound.md` の「音源を public/sounds に置く」案より単純。代替案（mp3 同梱）は研究メモ参照。
2. **自動再生制限の回避**: オンにするクリック時に `AudioContext` を作成・`resume()` する。設定が保存済みで再訪した場合は、最初のユーザー操作（pointerdown）で `resume()` する。
3. **初回観測では鳴らさない**: `useTurnSound` はゲームと自席が最初に確定した時点の通知対象状態と `game.street` を記録する（ページ読み込み直後・リロードで鳴らさない: spec Edge Cases）。
4. **ハンド開始時**: 既存の `prevIsMyTurnRef` は `startHand` でリセットされ、アクション量の初期化用途に使われている。通知音は別の ref を持ち、この挙動を変えない。
5. **テスト基盤**: Vitest を追加する（現状フロントにユニットテスト基盤がない）。Playwright は devDependency にあるが E2E で音は検証しづらいため使わない。**利用者の確認事項**: 新しい devDependency の追加。

## Complexity Tracking

違反なし。
