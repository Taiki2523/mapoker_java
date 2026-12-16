# Implementation Plan: オンライン卓のショーダウン自動解決

**Branch**: `feat/auto-showdown` | **Date**: 2026-12-15 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/20261215-232940-auto-showdown/spec.md`

## Summary

オンライン卓で、`GameState.applyAction` が `SHOWDOWN` に進んだ直後に、`GameActionService.applyAction` が同じ処理で解決（勝者、配当、アクション記録、ハンド履歴、離席処理）まで行い、`FINISHED` で応答・配信する。ゲーム状態、スタック、アクション記録（アクション本体、ショーダウン、配当）は、リポジトリの単一トランザクションで確定する。`POST /showdown` は冪等にする。フロントは自動解決の呼び出しを廃止し、表示用の保持フック `useRevealHold` で、カード公開アニメーションが終わるまでスタック・ポット・勝者表示を直前のまま保つ。

## Technical Context

**Language/Version**: Java 21 / Spring Boot 4.x、TypeScript 5.9 / React 19

**Primary Dependencies**: 既存のみ。新規依存なし

**Storage**: 変更なし（DB スキーマ・Flyway は触らない）

**Testing**: JUnit（ドメイン・アプリ層は Spring 非依存）、Vitest（表示保持の純関数）、`./harness/verify.sh`

**Target Platform**: 既存の HTTP API と STOMP

**Project Type**: web（`mapoker-backend` と `mapoker-frontend`）

**Constraints**: ドメインは標準ライブラリのみ。オフライン卓は変更しない。サーバーにタイマーを持たない。`local` プロファイル（DataSource なし）でも動くこと

**Scale/Scope**: バックエンド 3〜4 ファイル、フロント 4〜5 ファイル、文書 3

## Constitution Check

| 原則 | 判定 | 根拠 |
|---|---|---|
| I. ゲームロジックはバックエンドのみ | 適合（この Feature が是正） | 進行判断（ショーダウンの解決の呼び出し）をフロントから外す。表示保持は演出のみで、値は計算せず API の直前の値を使う |
| II. ドメイン層は非依存 | 適合 | ドメインの変更は最小限。トランザクション境界はリポジトリ（infrastructure）に置く |
| III. テストで守る | 適合 | 解決の自動化、冪等、失敗時の非確定、オフライン非回帰、表示保持をテストする |
| IV. Flyway 追記のみ | 適合（対象外） | DB 変更なし |
| V. 機密をコミットしない | 適合 | 機密なし |

設計後の再評価: 適合（Complexity Tracking は下記に 1 件）。

## Project Structure

### Documentation (this feature)

```text
specs/20261215-232940-auto-showdown/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/showdown.md
└── checklists/requirements.md
```

### Source Code

```text
mapoker-backend/src/main/java/com/mapoker/
├── application/ports/GameRepository.java          # 変更: update(id, state, List<ActionRecord>) を追加
├── infrastructure/persistence/PostgresGameRepository.java  # 変更: 上記を @Transactional で実装
├── infrastructure/persistence/InMemoryGameRepository.java  # 変更: 同上（インメモリ）
├── application/game/GameActionService.java        # 変更: applyAction で自動解決。resolveShowdown を冪等に
└── interfaces/http/GameController.java            # 変更: POST /showdown が finished のとき確定済みの結果を返す
mapoker-backend/src/test/java/com/mapoker/         # 追加: 自動解決・冪等・非回帰のテスト
mapoker-frontend/src/
├── hooks/useRevealHold.ts                         # 新規: 公開アニメが終わるまで結果表示を保持する
├── hooks/useRevealHold.test.ts                    # 新規: Vitest（純関数 computeHeldGame）
├── hooks/useGameActions.ts                        # 変更: runShowdown と自動呼び出しを削除
├── App.tsx                                        # 変更: 自動ショーダウンの useEffect を削除。表示用 game/showdown を保持フックから得る
docs/designs/GAME_FLOW.md, docs/designs/API.md, docs/specs/table-play.md  # 変更
```

**Structure Decision**: 既存の層構造に沿う。解決の起動はアプリ層（`GameActionService`）、原子性は永続化層、表示保持はフロントの hooks。

## 決定事項

1. **自動解決の起点**: `GameActionService.applyAction` で `state.getStatus() == SHOWDOWN` かつ「オンライン卓」のとき、同じ呼び出しの中で `resolveShowdown` 相当を行う。オンライン卓の判定は、テーブル情報があれば `gameType != "offline"`、テーブル情報がない（`POST /v1/games` だけで作ったゲーム、または `local` 構成）なら、オンライン扱いにする。これでフロントなしの `curl` 運用も自動解決になる。
2. **原子性**: `GameRepository.update(id, state, List<ActionRecord>)` を追加し、ゲーム状態、プレイヤー、アクション記録（アクション本体、SHOWDOWN、PAYOUT）を単一トランザクションで保存する。解決で例外が出たら、永続化の前に中断するため、元の状態が保たれる（`readService.getGame` は呼び出しごとに読み直す）。
3. **履歴・離席処理の扱い**: ハンド履歴の保存と離席処理は、リポジトリのトランザクションの後に続けて実行する（既存の `resolveShowdown` と同じ順序）。離席処理は、メンバーのデータがメモリ上にあり、`local` では DataSource がなくトランザクション管理がない。全体を 1 つの DB トランザクションにはできない。**spec の FR-002 を「状態・スタック・アクション記録は単一トランザクション、履歴と離席処理は確定直後に実行」に合わせる**（Complexity Tracking 参照）。
4. **冪等**: `resolveShowdown(id)` は、`finished` で `lastShowdown` があれば、状態を変えずに `lastShowdown` を返す。`showdown` ならこれまでどおり解決する。それ以外（`in_progress`）は従来どおりエラー。配当済みの `finished` にもう一度配当しない。
5. **オフライン**: `resolveOfflineShowdown`、`declareOfflineResult`、`resolveShowdownManual` は変更しない。オフラインでは `applyAction` でも解決しない。
6. **配信**: 自動解決後の `publishGame` は `finished` の状態を 1 回だけ送る（途中の `showdown` は送らない）。`streetRevealedAt` は従来どおりストリートが進んだときの時刻を付ける。
7. **フロントの保持**: 全員向け更新と POST 応答は `rawGame` に入る。`useRevealHold` が、`in_progress` から実ショーダウンの `finished`（`last_showdown.best_hand` あり）に変わり、公開アニメの終了時刻が未来のときだけ、保持状態を作る。保持中の表示は、`rawGame` を土台に、`pot_total`、各プレイヤーの `stack` と `contributed` を直前の表示から引き継ぎ、`last_showdown` を外し、`status` を従来の見た目に合わせて `showdown` にする。終了時刻に解除する。フォールド勝ちと再読み込み後の取得は保持しない。値の計算はせず、直前の表示の値を使うだけにする。
8. **次ハンドの自動開始**: 表示用の状態（保持後）の `finished` を契機にする。保持中に始めない。

## Complexity Tracking

| 項目 | 理由 | 却下した代案 |
|---|---|---|
| FR-002 を「履歴と離席処理は確定直後」に狭める | 離席処理のメンバーはメモリ上で、`local` は DataSource がなくトランザクション管理がない。全体を `@Transactional` にすると `local` で動かない | `applyAction` 全体に `@Transactional`（`local` で失敗、メモリ上の状態は巻き戻らない） |
