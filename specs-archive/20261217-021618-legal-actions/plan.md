# Implementation Plan: 合法手をサーバーが返す

**Branch**: `feat/legal-actions` | **Date**: 2026-12-17 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/20261217-021618-legal-actions/spec.md`

> **着手条件**: 実装の開始時に `origin/develop` を取り込む。

## Summary

ドメインに、手番の人の合法手を状態から求める純粋な処理を追加し、`GameResponse.legal_actions` として返す。再オープンされていない場合の `raise` の拒否条件を `all_in` にそろえる。フロントは自前の `toCall` / `minRaise` / `maxBet` の計算をやめ、合法手だけから操作と額を組み立てる。

## Technical Context

**Language/Version**: Java 21 / Spring Boot 4.x、TypeScript / React 19

**Primary Dependencies**: 既存のみ

**Storage**: 変更なし（合法手は保存済みの状態から毎回求める）

**Testing**: JUnit（ドメインは Spring 非依存、`GameControllerTest`）、Vitest（額の組み立ての純関数）、`./mvnw verify`、`./harness/verify.sh`

**Target Platform**: 既存の Web サービスとブラウザ

**Project Type**: Web アプリケーション（backend / frontend）

**Performance Goals**: 追加の目標なし（プレイヤー 1 人分の定数時間の計算）

**Constraints**: ドメインは標準ライブラリのみ。`actions` API と DB は変えない

**Scale/Scope**: バックエンド 4 ファイル、フロント 6 ファイル、テスト（`GameResponse` を直接生成する既存テストはない）、文書 3〜4

## Constitution Check

| 原則 | 判定 | 根拠 |
|---|---|---|
| I. ゲームロジックはバックエンドのみ | 適合（是正） | 合法手と額の判定をフロントから移す |
| II. ドメイン層は非依存 | 適合 | 合法手の算出は標準ライブラリのみ |
| III. テストで守る | 適合 | 合法手と検証の一致を境界値で確認し、FR-007 は失敗するテストを先に書く |
| IV. Flyway 追記のみ | 適合 | マイグレーションなし |
| V. 機密をコミットしない | 適合 | 機密なし |

設計後の再評価: 適合（違反なし）。

## Project Structure

### Documentation (this feature)

```text
specs/20261217-021618-legal-actions/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/legal-actions.md
└── checklists/requirements.md
```

### Source Code

```text
mapoker-backend/src/main/java/com/mapoker/
├── domain/rules/LegalActions.java            # 新規: 合法手の型と算出
├── domain/rules/ActionValidator.java         # raise の再オープン条件。最小レイズ幅を LegalActions と共用
├── domain/game/GameState.java                # legalActions()、クラス説明の最小レイズ規則
└── interfaces/http/dto/GameResponse.java     # legal_actions と JSON 形を持つ LegalActionsDto

mapoker-frontend/src/
├── betting.ts（+ betting.test.ts）           # 新規: 合法手から額の範囲、送る種別、プリセットを作る
├── types.ts
├── App.tsx
└── components/GameScreen/{ActionPanel,index,OfflineGameScreen}.tsx

docs/designs/{API,RULES}.md、CLAUDE.md、docs/specs/table-play.md（完了時）
```

**Structure Decision**: 既存の構成に従う。

## Complexity Tracking

違反なし。
