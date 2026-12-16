# Feature Specification: 進行中の手札評価（current_hand）の API 化

**Feature Branch**: `feat/current-hand-api`

**Created**: 2026-12-15

**Status**: Draft

**Input**: User description: "進行中の自分の手札評価（current_hand）を API で返し、フロントの handEval.ts を廃止する（#159）。方針決定は #157。"

## User Scenarios & Testing *(mandatory)*

### User Story 1 - 自分の現在の手を API の値で表示する (Priority: P1)

プレイヤーはハンド進行中、自分のホールカードとコミュニティカードから成る現在の手（例: 「ワンペア」「フラッシュ」）を画面で確認できる。この手の評価はバックエンドが行い、画面はその値を表示するだけである。

**Why this priority**: #157 の方針（カード評価はバックエンド）に沿う中心的な変更であり、フロントの独自評価を無くすために必須。

**Independent Test**: `viewer_index` を指定してゲーム状態を取得し、フロップ以降で本人の `current_hand` が返ることを `curl` だけで確認できる。

**Acceptance Scenarios**:

1. **Given** フロップ以降で本人が折りたたんでいない `in_progress`、**When** 本人の `viewer_index` で状態を取得する、**Then** 本人の `current_hand` に `best_hand` と同じ形式（役とキッカー）の現在の手が入る。
2. **Given** 同じ状況、**When** 画面が表示される、**Then** 役名は API の役の値を既存の多言語辞書で変換して表示し、フロントはカードの評価を行わない。
3. **Given** 本人が 5 枚目のコミュニティカードで役が変わる、**When** 状態が更新される、**Then** 更新後の `current_hand` が返り、画面に反映される。

---

### User Story 2 - プリフロップでも手札の分類を表示する (Priority: P2)

ホールカード 2 枚だけの段階（プリフロップ）では、手札の分類（ポケットペア、スーテッド、オフスート）と 2 枚のランクを API が返し、画面は「ポケットAA」「AKスーテッド」のように表示する。

**Why this priority**: 現状の表示を保ちつつ、ランク比較と同スート判定もバックエンドへ移すため。

**Independent Test**: プリフロップで `viewer_index` 指定の取得を行い、AA なら分類がポケットペア、同スートの AK ならスーテッド、異スートの AK ならオフスートで返ることを確認する。

**Acceptance Scenarios**:

1. **Given** プリフロップでホールが同ランク 2 枚、**When** 本人が取得する、**Then** 分類はポケットペアで、ランクが返る。
2. **Given** プリフロップでホールが同スート 2 枚、**When** 本人が取得する、**Then** 分類はスーテッドで、高い方・低い方の順にランクが返る。
3. **Given** プリフロップでホールが異スート 2 枚、**When** 本人が取得する、**Then** 分類はオフスートで、高い方・低い方の順にランクが返る。

---

### User Story 3 - リアルタイム更新でも同じ値が届く (Priority: P2)

プレイヤーは WebSocket の更新（本人にだけ届くホールカード通知）でも `current_hand` を受け取り、取得し直さなくても表示が最新になる。他の参加者や観戦者には届かない。

**Why this priority**: 通常の卓は WebSocket で更新されるため、HTTP だけでは実際の画面に効かない。

**Independent Test**: 2 人の接続で、本人の接続にだけ `current_hand` を含む通知が届き、相手の接続には含まれないことを確認する。

**Acceptance Scenarios**:

1. **Given** ストリートが進む、**When** 本人にホールカード通知が配信される、**Then** その通知に最新の `current_hand` が含まれる。
2. **Given** 全員向けのゲーム状態の配信、**When** 他の参加者が受信する、**Then** 他人の `current_hand` は含まれない。

---

### Edge Cases

- 本人が折りたたんだ後、観戦者、`viewer_index` 未指定、オフライン卓では `current_hand` は `null`。
- `status` が `showdown` / `finished` のときは `current_hand` を返さず、既存の `showdown.best_hand` が役を示す。
- ロイヤルフラッシュはストレートフラッシュとして返す（`best_hand` と同じ）。画面ではロイヤルの特別表示が無くなる。
- ホールカードが 2 枚に満たない（未配布など）場合は `null`。
- コミュニティが 1〜2 枚という状態は通常存在しない。3 枚未満はプリフロップの分類として扱う。

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: システムは、`viewer_index` で指定された本人が折りたたんでおらず、ゲームが `in_progress` の間、本人の `current_hand` を返さなければならない。
- **FR-002**: コミュニティカードが 3 枚以上のとき、`current_hand` は `best_hand` と同じ形式（役とキッカー）で、ホール＋コミュニティの最良 5 枚から評価した値でなければならない。
- **FR-003**: ホールカードのみ（コミュニティ 3 枚未満）のとき、`current_hand` は手札の分類（ポケットペア / スーテッド / オフスート）と 2 枚のランク（高い方が先）を返さなければならない。
- **FR-004**: ロイヤルフラッシュはストレートフラッシュとして返さなければならない。
- **FR-005**: API は日本語などの表示文言を返してはならない。文言への変換はフロントの多言語辞書で行う。
- **FR-006**: `current_hand` は本人にだけ返さなければならない。他の参加者、観戦者、全員向けのゲーム状態の配信には含めてはならない。
- **FR-007**: `GET /v1/games/{id}` では、本人分のプレイヤー情報に `current_hand` を含めなければならない。WebSocket では本人宛のホールカード通知に含めなければならない。
- **FR-008**: 折りたたみ後、観戦者、`viewer_index` 未指定、オフライン卓、`showdown` / `finished` では `current_hand` は `null` でなければならない。
- **FR-009**: フロントは `current_hand` の値を表示するだけにし、`handEval.ts` と、それを呼ぶ処理を削除しなければならない。
- **FR-010**: API の変更内容を `docs/designs/API.md` と永続仕様（`docs/specs/`）に反映しなければならない。

### Key Entities

- **current_hand**: 本人の現在の手。コミュニティ 3 枚以上では「役とキッカー」、それ未満では「分類と 2 枚のランク」。本人にだけ返す。
- **best_hand**: 既存のショーダウン結果の最良ハンド。形式は current_hand の「役とキッカー」と共通。

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: フロントのソースにカード評価の処理が残らない（`handEval.ts` が存在せず、役名の算出が API の値のみになる）。
- **SC-002**: `curl` だけで、本人のプリフロップからリバーまでの全ストリートの現在の手を確認できる。
- **SC-003**: 本人以外（他の参加者・観戦者）のどの取得・配信にも `current_hand` が含まれない。
- **SC-004**: プリフロップとフロップ以降の主要な役（ハイカードからストレートフラッシュ）の評価を、自動テストで網羅する。

## Assumptions

- ドメイン層の既存のハンド評価器を再利用し、新しい評価ロジックは作らない。
- 役の日本語名は既存の多言語辞書を使い、プリフロップの分類文言は辞書に追加する。
- オフライン卓は元々役名を表示していないため、挙動は変わらない。
- ロイヤルフラッシュの特別表示は廃止する（`best_hand` との一貫性を優先）。
- 方針決定は #157、本 Feature は #159。吹き出し（#152）、ショーダウン自動化（#160）、`can_start_hand`（#161）は対象外。
