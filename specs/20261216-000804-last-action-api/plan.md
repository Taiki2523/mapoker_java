# Implementation Plan: 直近アクション（last_action）の API 化

**Branch**: `feat/last-action-api` | **Date**: 2026-12-16 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/20261216-000804-last-action-api/spec.md`

> **着手条件**: #164（#159）、#165（#160）、#166（#161）が develop にマージされた後に実装を始める。同じ `GameResponse`、`GameActionService.applyAction`、`App.tsx` の近くを触るため。仕様・plan・tasks は先に作る。実装の開始時に、develop を取り込み、Flyway の最新番号を再確認する。

## Summary

`GameState.applyAction` が、実際に適用した行動（種別と実際の金額）を返し、`GameActionService` が識別子（アクション記録と同じ通し番号）を付けて `GameState.lastAction` に保存する。`games` テーブルに `last_action`（jsonb）の列を新しい Flyway マイグレーションで追加して永続化し、`startHand` で消す。`GameResponse.last_action` として、取得、アクション応答、WebSocket 配信のすべてで同じ値を返す。フロントは、`last_action.seq` が未観測のときだけ吹き出しを出し、差分からの推測を削除する。

## Technical Context

**Language/Version**: Java 21 / Spring Boot 4.x、TypeScript 5.9 / React 19

**Primary Dependencies**: 既存のみ

**Storage**: `games.last_action`（jsonb、null 可）を追加。Flyway の新規マイグレーション（既存は編集しない）

**Testing**: JUnit（ドメインは Spring 非依存）、Vitest（吹き出しの観測の純関数）、`./harness/verify.sh`、`PostgresPersistenceIntegrationTest`（Testcontainers）で永続化を確認

**Constraints**: ドメインは標準ライブラリのみ。`actions` テーブルとその API は変えない。オフライン卓は変更しない。Flyway の既存マイグレーションは編集しない

**Scale/Scope**: バックエンド 6〜7 ファイル（マイグレーション 1 を含む）、フロント 3〜4 ファイル、文書 4

## Constitution Check

| 原則 | 判定 | 根拠 |
|---|---|---|
| I. ゲームロジックはバックエンドのみ | 適合（この Feature が是正） | 「誰が何をしたか」をフロントの推測からバックエンドの値にする |
| II. ドメイン層は非依存 | 適合 | `LastAction` と実際の金額の算出はドメイン。標準ライブラリのみ |
| III. テストで守る | 適合 | 金額の算出（全種別、ストリートまたぎ、スタック不足）、リセット、永続化のテスト |
| IV. Flyway 追記のみ | 適合 | 新規 `V*.sql` で列を追加する。既存は編集しない。`docs/designs/FLYWAY.md` の手順に従う |
| V. 機密をコミットしない | 適合 | 機密なし |

設計後の再評価: 適合（違反なし）。

## Project Structure

### Documentation (this feature)

```text
specs/20261216-000804-last-action-api/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/last-action.md
├── tasks.md
└── checklists/requirements.md
```

### Source Code

```text
mapoker-backend/src/main/
├── resources/db/migration/V<次の番号>__add_last_action.sql   # 新規: games.last_action jsonb
├── java/com/mapoker/domain/game/LastAction.java              # 新規: seq, playerIndex, type, amount
├── java/com/mapoker/domain/game/GameState.java               # 変更: applyAction が実際の金額を返す。lastAction の保持。startHand でリセット
├── java/com/mapoker/application/game/GameActionService.java  # 変更: 識別子（記録と同じ seq）を付けて保存
├── java/com/mapoker/infrastructure/persistence/PostgresGameRepository.java  # 変更: last_action の保存と復元
├── java/com/mapoker/interfaces/http/dto/GameResponse.java    # 変更: last_action を追加
mapoker-backend/src/test/...                                  # 追加: ドメイン、応答、永続化
mapoker-frontend/src/
├── lastAction.ts                                             # 新規: 観測の純関数（未観測の seq か）と、種別と金額から吹き出しの文言
├── lastAction.test.ts                                        # 新規: Vitest
├── types.ts                                                  # 変更: LastAction 型
├── components/GameScreen/TableArea.tsx                       # 変更: 差分推測の effect を削除し、last_action の観測に置換
docs/designs/API.md, docs/designs/db_schema.md, docs/specs/table-play.md  # 変更
```

**Structure Decision**: 既存の層構造に沿う。実際の金額の算出はドメイン、識別子の付与はアプリ層（アクション記録の通し番号と同じ値）、永続化は既存の jsonb 列と同じ方式。

## 決定事項

1. **保存**: `GameState.lastAction` を持たせ、`games.last_action`（jsonb）で永続化する。`actions` テーブルの `amount`（リクエスト値）は変えない。
2. **実際の金額**: `GameState.applyAction` が、適用前後の拠出額から算出する。`fold`/`check` は 0、`call` は拠出額の増分、`bet`/`raise`/`all_in` は適用後のそのストリートの拠出額の合計。適用結果をドメインの値として返し、状態は変えない。
3. **識別子**: `GameActionService.applyAction` が、アクション記録と同じ通し番号（`findActionsByGameId(id).size() + 1`）を `last_action.seq` にする。ゲーム全体で単調増加し、ハンドをまたいで重複しない。
4. **リセット**: `GameState.startHand` で `lastAction = null`。オフライン卓は `applyAction` を経由しないので常に null。
5. **配信**: `GameResponse.from` が `GameState.lastAction` から `last_action` を作る。取得、アクション応答、WebSocket 配信は同じ変換を通る（#160 の `GameActionService` の保存の後に配信されるので、追加の配信は不要）。
6. **#160 の自動解決との関係**: 最後のアクションの後、ショーダウンと配当の記録が続いても、`last_action` はプレイヤーの最後の行動のまま（ショーダウン・配当では更新しない）。
7. **フロント**: `lastAction.ts` の純関数 `observeLastAction(prevSeq, next)` が、初回は記録のみ、未観測の seq のときだけ「表示する」を返す（`turnSound.ts` と同じ流儀）。文言は種別と金額から辞書で作る。表示の 1 秒遅れと 4 秒後に消えるタイマーは、`TableArea.tsx` に残す。

## Complexity Tracking

違反なし。
