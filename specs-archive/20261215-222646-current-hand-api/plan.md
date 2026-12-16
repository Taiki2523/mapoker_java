# Implementation Plan: 進行中の手札評価（current_hand）の API 化

**Branch**: `feat/current-hand-api` | **Date**: 2026-12-15 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/20261215-222646-current-hand-api/spec.md`

## Summary

本人の現在の手（フロップ以降は役とキッカー、プリフロップは分類と 2 枚のランク）をバックエンドで評価し、`GET /v1/games/{id}` の本人分プレイヤー情報と、WebSocket の本人宛ホールカード通知で返す。フロントは値を表示するだけにし、`handEval.ts` を削除する。ドメイン層に評価関数を追加し（5〜7 枚対応）、既存の `HandEvaluator.eval5` を再利用する。

## Technical Context

**Language/Version**: Java 21 / Spring Boot 4.x（バックエンド）、TypeScript 5.9 / React 19（フロント）

**Primary Dependencies**: 既存のみ。新規依存なし

**Storage**: 変更なし（`current_hand` は保存せず、都度計算する。DB・Flyway は触らない）

**Testing**: JUnit（ドメインは Spring 非依存）、`GameControllerVisibilityTest` 系の可視性テスト、`GameEventPublisher` のテスト。`./mvnw verify`（JaCoCo 85%）、フロントは lint と build

**Target Platform**: 既存の HTTP API と STOMP

**Project Type**: web（`mapoker-backend` と `mapoker-frontend`）

**Constraints**: ホールカードの可視性ルール（本人のみ）に従う。`GameBroadcastPayload`（全員向け）には載せない。ドメインは Java 標準ライブラリのみ

**Scale/Scope**: ドメイン 2 ファイル、DTO 2、配信 2、フロント 4 ファイル、文書 2

## Constitution Check

| 原則 | 判定 | 根拠 |
|---|---|---|
| I. ゲームロジックはバックエンドのみ | 適合（この Feature が是正） | カード評価をフロントから移す |
| II. ドメイン層は非依存 | 適合 | 評価関数は `com.mapoker.domain.hand` に置き、標準ライブラリのみ |
| III. テストで守る | 適合 | ドメインのユニットテスト、可視性テスト、配信テストを追加 |
| IV. Flyway 追記のみ | 適合（対象外） | DB 変更なし |
| V. 機密をコミットしない | 適合 | 機密なし |

設計後の再評価: 適合（Complexity Tracking 不要）。

## Project Structure

### Documentation (this feature)

```text
specs/20261215-222646-current-hand-api/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/current-hand.md
└── checklists/requirements.md
```

### Source Code

```text
mapoker-backend/src/main/java/com/mapoker/
├── domain/hand/HandEvaluator.java        # 変更: evalBest(Card[])（5〜7 枚）を追加
├── domain/hand/CurrentHand.java          # 新規: 現在の手（made / preflop）の値オブジェクトと評価関数
├── interfaces/http/dto/GameResponse.java # 変更: PlayerResponse に current_hand。from() で本人分のみ算出
├── interfaces/ws/dto/HoleCardsPayload.java # 変更: current_hand を追加
└── infrastructure/messaging/GameEventPublisher.java # 変更: 本人宛通知に current_hand を載せる
mapoker-backend/src/main/java/com/mapoker/application/game/
└── GameActionService.java                # 変更: 状態配信のたびに本人宛通知も送る
mapoker-backend/src/test/java/com/mapoker/   # 追加: CurrentHandTest、可視性・配信のテスト
mapoker-frontend/src/
├── handEval.ts                           # 削除
├── App.tsx                               # 変更: bestHandName / myHandName を current_hand の表示に置換
├── types.ts, ws.ts, hooks/useGameConnection.ts # 変更: 型と、本人宛通知・全員向け更新での current_hand の保持
└── i18n.ts                               # 変更: プリフロップ分類の文言
docs/designs/API.md, docs/specs/table-play.md # 変更: 契約と振る舞いを反映
```

**Structure Decision**: 既存の層構造に沿う。評価はドメイン、可視性の制御は DTO 生成（HTTP 層）と本人宛配信（infrastructure）に置く。

## 決定事項

1. **評価関数**: `HandEvaluator.eval7` は 7 枚固定でフロップ（5 枚）・ターン（6 枚）に使えない。5〜7 枚を受ける `evalBest` を追加し、`eval7` の組み合わせ列挙を共通化する。
2. **値の形**: `current_hand` は 1 つの JSON オブジェクト。フロップ以降は `{rank, kickers}`（`best_hand` と同形）、プリフロップは `{kind, ranks}`。使わない側の項目は出力しない。`ranks` と `kickers` は既存の `Rank` と同じ 1 文字コード（`A`、`T` など）で、数値ではない。
3. **配信の追加**: 現状、本人宛ホールカード通知はハンド開始時だけ送られる。`current_hand` はストリートが進むたびに変わるため、`GameActionService` の状態配信のたびに本人宛通知も送る（通知にはホールカードと `current_hand` を入れる）。フォールド・ショーダウン後は `current_hand` が `null` の通知になり、画面側の値が消える。
4. **フロントの保持**: 全員向け更新は他人の `current_hand` を持たない。既存のホールカード保持と同じ方式で、本人の直前の `current_hand` を引き継ぎ、本人宛通知で上書きする。
5. **オフライン卓**: 役名表示がないため、フロントは `null` を渡し続ける。API の挙動は変えない（`viewer_index` 未指定と同じ扱い）。
6. **文言**: 役名は既存の辞書（`HighCard` など）を使う。プリフロップは「ポケットAA」「AKスーテッド」「AKオフスート」の文言と、ランクの表示記号（A, K, T など）を辞書側に置く。表示記号への変換は整形であり評価ではない。

## Complexity Tracking

違反なし。
