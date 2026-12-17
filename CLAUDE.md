# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Status

Java 実装は完成・稼働中（v1.1.2）。Go プロジェクト（`/home/taiki/projects/mapoker`）は参照実装として残すが、主体は本リポジトリの Java 実装に移っている。

## Commands

コマンドは `mapoker-backend/` ディレクトリ内で `./mvnw` を使って実行する。
ホスト環境（WSL2）に OpenJDK 21 + Maven wrapper が設定済みのため、Claude Code から直接実行できる。

```bash
# Format
./mvnw spotless:apply
./mvnw spotless:check

# Test
./mvnw test
./mvnw verify                              # unit + integration tests
./mvnw test -Dtest=SomeTest                # single test class

# Run
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run

# Run with PostgreSQL
SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/mapoker \
SPRING_DATASOURCE_USERNAME=mapoker \
SPRING_DATASOURCE_PASSWORD=mapoker \
SPRING_PROFILES_ACTIVE=local,postgresql \
./mvnw spring-boot:run

# DB migration (runs automatically on startup; manual override)
./mvnw flyway:migrate
```

> **注意**: PostgreSQL が必要なテスト（integration test）や `spring-boot:run` の postgresql プロファイルは、
> Docker コンテナが起動している必要がある。ユニットテスト（`./mvnw test`）はホスト環境で単独実行可能。

## フロントエンド設計方針

**ゲームロジックはバックエンド（API）にのみ置くこと。**

- フロントエンドは表示とユーザー操作の中継のみを担当する
- ゲームの進行判定・状態遷移・勝敗判定・カード評価はすべて Java 側で完結させる
- API のレスポンスだけで次にすべき操作がわかるように設計する（`can_start_hand`, `current_player`, `status` 等）
- フロントなしでも `curl` だけでゲームを完全に実行できる状態を維持すること
- フロントが「ショーダウンかどうか」「誰のターンか」などを独自に計算する実装は禁止
- 許容ライン: ルール判定・カード評価（役名を含む）・「誰が何をしたか」・進行判断はすべて API が返す。フロントに許すのは見せ方（アニメ、演出の待ち時間、表示タイマー）だけ
- 進行中の自分の役名（`current_hand`）、直近アクション（吹き出し用）、ショーダウンの解決、次ハンド開始の可否（離席予定者を除く在席数を含む `can_start_hand`）は、API 側に寄せる方針（移行中はフロントの `handEval.ts` 等が残る。実装は項目ごとの Issue で進める）

**ホールカードの可視性もバックエンドで制御する：**
- ハンド進行中：`viewer_index` クエリパラメータで指定されたプレイヤーのカードのみ返す
- ショーダウン・終了時：折りたたんでいない全プレイヤーのカードを返す（`status: showdown / finished`）
- フロントが独自にカードを隠す実装は禁止

## Architecture

**Texas Hold'em poker engine** — Spring Boot 4.x HTTP API managing game state by `game_id` (stateless HTTP; no in-memory sessions).

### Package structure

```
com.mapoker.domain          # Pure poker logic: Card, Deck, Hand, evaluator, action validation
com.mapoker.application     # Use-case orchestration, service layer
com.mapoker.infrastructure  # Persistence (PostgreSQL + in-memory), auth (Spring Security), Flyway
com.mapoker.interfaces.http # Controllers, DTOs, Jackson serialization, exception mapping
com.mapoker.interfaces.ws   # WebSocket DTOs (GameBroadcastPayload, HoleCardsPayload, MembersBroadcastPayload)
```

Source roots:
- `src/main/java`, `src/main/resources`
- `src/test/java` (unit tests)
- `src/integrationTest/java` (Testcontainers-based PostgreSQL tests)
- DB migrations: `src/main/resources/db/migration` (Flyway)

### Flyway migration rule

- `src/main/resources/db/migration/V*.sql` は、一度でも適用されたら編集しないこと。既存 migration の変更は禁止。
- スキーマ変更やデータ補正が必要な場合は、必ず新しい versioned migration を追加すること。
- `V` の番号が増えること自体は問題として扱わない。履歴を短くしたい場合は既存 `V` を潰さず、`B*.sql` の baseline migration を追加すること。
- checksum mismatch が出た場合、まず既存 migration の編集有無を疑う。安易に `repair` しない。
- `flyway repair` はローカル開発や合意済み環境の例外対応に限定し、理由を `docs/designs/FLYWAY.md` か PR に残すこと。
- 詳細ルールは `docs/designs/FLYWAY.md` を参照。

### Key design decisions

- **Domain is framework-free.** `com.mapoker.domain` has zero Spring dependencies; all poker rules are plain Java 21.
- **Repository port.** Application layer depends on a `GameRepository` interface. Two implementations: in-memory (tests/local) and PostgreSQL (prod). Swap via Spring profile.
- **Transactional writes.** Updating `games`/`players` and inserting into `actions` must happen in a single transaction. See `docs/designs/db_schema.md`.
- **Explicit SQL.** Use `JdbcTemplate` / Spring JDBC — no ORM. JSON columns serialized/deserialized with Jackson.
- **`bet`/`raise` amount is raise-to total** (not the increment). `call` with `amount=0` is auto-call.
- **Minimum raise increment** = `max(big blind, current bet)`, so the minimum raise-to is `current bet + max(big blind, current bet)`. Sub-min all-in is allowed but does not reopen betting (`raiseOpen=false`): players who already acted cannot raise, players who have not can. The current player's legal actions are returned as `legal_actions`.
- **Odd chip rule** is configurable per game (`low_index` default, `button_left` optional).
- **Hole card visibility**: show only to the owning player during a hand; reveal all at showdown. Visibility enforcement belongs in the HTTP layer, not the domain.
- **Auth**: Google ID token verification in infrastructure layer. `SPRING_PROFILES_ACTIVE=local` disables auth for development.

### Game state machine

```
CreateGame → StartHand → [preflop → flop → turn → river] → showdown → finished
```

Status values: `in_progress`, `showdown`, `finished`. See `docs/designs/GAME_FLOW.md` for full Mermaid diagrams of each transition.

### HTTP API (13 endpoints)

```
POST   /v1/games
GET    /v1/games
GET    /v1/games/{id}
POST   /v1/games/{id}/start
POST   /v1/games/{id}/actions
GET    /v1/games/{id}/actions
POST   /v1/games/{id}/showdown
GET    /v1/rooms/{id}/members
POST   /v1/rooms/{id}/join
POST   /v1/rooms/{id}/leave
POST   /v1/auth/google
GET    /v1/auth/me
POST   /v1/auth/logout
```

### Database schema (4 tables)

`games`, `players`, `actions`, `users` — see `docs/designs/db_schema.md` for DDL. Key: `deck`, `community`, `hole`, `acted` are JSON columns.

### Testing priorities (85% coverage target)

カバレッジは JaCoCo で計測（`./mvnw verify` で `target/site/jacoco/index.html` が生成される）。
設定クラス・DTO・PostgresRepository は除外済み。`./mvnw verify` が 85% 未達の場合はビルドが失敗する。

**優先順位の方針**: 変更頻度 × 複雑度で優先する。バグが出たら即テスト追加（リグレッション防止）。

**テストファイルの分割規則**（`GameState` を例に）:
- `GameStateTest.java` — 基本フロー（ハンド開始・ブラインド・ボタン移動）
- `GameStateSidePotTest.java` — サイドポット計算・showdown 解決・odd chip
- `GameStateBettingTest.java` — raiseOpen・ストリート進行・ベット額境界

**モックを使う場合**: `UserService` 等アプリ層は `InMemoryUserRepository` をそのまま使うと Spring 不要で速い。
`ObjectProvider` 依存がある場合は Mockito で stub する。

**ドメイン層のテストは Spring 不要**: `GameState`, `ActionValidator`, `HandEvaluator` は `@SpringBootTest` なしで書く（起動が速い）。

Emphasize: action validation, street progression, showdown/side-pot distribution, repository transaction behavior.

### Reference implementation

When porting logic, read the Go source at `/home/taiki/projects/mapoker/internal/core/`. The Java domain layer should be a direct port of that logic.

## コーディング規約

### 定数・設定値の管理

- **ポーカールール固有の定数**（デッキ枚数・ハンド枚数など）は `com.mapoker.domain.PokerConstants` に Java 定数として定義する。設定ファイルに出してはいけない（ルールは変わらないため）。
- **環境依存の設定**（CORS、ゲームデフォルト値など）は `application.properties` に `@ConfigurationProperties` レコードで取得する。マジックナンバーをコード中に直書きしない。
- `CorsProperties` (`cors.*`) と `GameProperties` (`game.*`) が定義済み。新しい設定カテゴリが増えたら同様のレコードを追加すること。
- `@ConfigurationPropertiesScan` は `MapokerApplication` に付与済み。新しい `@ConfigurationProperties` クラスは自動検出される。

### インポート

- FQCN（`java.util.HashSet` などをコード中に直書き）は禁止。すべて `import` 文に書くこと。
- `com.mapoker.domain` パッケージは Spring 非依存を維持すること（import は Java 標準ライブラリのみ）。

### 個人情報・機密情報の扱い

**詳細は `docs/designs/ENVIRONMENT.md` を参照。**

- CLAUDE.md（およびリポジトリにコミットするすべてのファイル）に個人名・メールアドレス・APIキーなどを直書きしない。
- 環境依存の機密値は `.env` / `.env.local` で注入し、`.gitignore` に追加すること。
- 秘密情報用テンプレート：
  - バックエンド: `mapoker-backend/.env.example` をコピーして `.env.local` を作成
  - フロントエンド: `mapoker-frontend/.env.example` をコピーして `.env.local` を作成
- 設定ファイル構成：
  - `application.properties` — 共通設定（コミット可）
  - `application-secret.properties` — 秘密情報（`.gitignore`、作成しない）
  - `.env.local` — ローカル環境変数（`.gitignore`、作成しない）

### その他

- エラーメッセージ文字列はコード中に直書きで構わない（設定化しない）。
- `@Profile("local")` でローカル開発用の実装を切り替える。本番コードに開発用の分岐を混在させない。


@AGENTS.md

# Claude の進め方

このプロジェクトは Claude を主担当とする。判断や設計は Claude が行い、手順が決まった作業と実装・レビューは Codex に任せる。目的は Claude のトークン節約。

## 分担と順序

| 順 | 作業 | 担当 | 使う場面 |
|---|---|---|---|
| - | `/speckit-constitution` | Claude | 憲章の制定、原則やレビュー方針の改定 |
| 1 | `/grilling` | Claude | 機能仕様の作成前に `要件定義書.md` を確認する |
| 2 | `/speckit-specify` | Claude | 機能要求を仕様と受け入れ条件にまとめる |
| 3 | `/speckit-clarify` | Claude | 仕様に重要な曖昧さがある場合 |
| 4 | `/speckit-checklist` | Claude | 要件の抜けを観点別に点検する場合 |
| 5 | `/speckit-plan` | Claude | 技術設計と実装計画 |
| 6 | `$speckit-tasks` | Codex | 依存順のタスクに分解する |
| 7 | `$speckit-analyze` | Codex | 実装前に矛盾や漏れを調べる |
| 8 | `$speckit-implement` | Codex | tasks.md に沿った実装と検証 |
| 9 | コードレビュー | Codex | 実装とは別のセッションで行う |
| 10 | `$speckit-converge` | Codex | 残作業を tasks.md に追加する |

- 対話、Git 操作、`./harness/verify.sh` の実行、結果の確認は Claude が行う。
- Spec Kit の対象にならないコードの実装・修正とレビューも Codex に任せる。
- Codex の指摘や質問が仕様や設計に関わる場合は、Claude が判断し、必要なら利用者に確認する。

## 調査の分担

- Codex: コードの広い調査（影響範囲、原因の切り分け）と、大量の資料の収集・照合
- Claude: 数ファイルの確認や1〜2回の検索で済む調査、出典の信頼性の判断、技術選定、plan の結論
- Codex には結論と根拠（ファイルの行、出典 URL）だけを短く報告させる。Claude は判断に影響する根拠だけを確認する。

## 節目の手順

- 要件定義書: 利用者が内容に合意したら、決定事項と合意日を記録し、`python3 harness/requirements.py` を実行する。
- 分析後: 実装を妨げる指摘は修正して再分析し、解消を確認する。対象機能の `spec.md`、`plan.md`、`tasks.md` と関連する変更を一つのコミットにまとめ、別件は含めない。
- マージ前: `./harness/verify.sh` の成功と Codex のレビュー結果を利用者に報告する。レビューできない場合は理由を PR に記録する。マージは利用者が行い、Claude は指示がある場合だけ実行する。
- Feature の完了: `AGENTS.md` の「仕様のライフサイクル」に従い、`/spec-archive` を使う。永続仕様の変更案は Codex に作らせ、矛盾の判断、利用者への確認、アーカイブの Git 操作は Claude が行う。
- 実装への移行: コミット後も同じチャットで続ける。実装は Codex かサブエージェントに任せ、結果だけを受け取る。利用者が新しいチャットを希望する場合だけ、実行したスキル、ブランチ名、コミット SHA、仕様ディレクトリ、残った軽微な指摘、次の作業とその目的を、そのまま貼れる形で提示する。

## Codex への依頼

- 実装と文書作業: `codex exec -s workspace-write -o <結果ファイル> - < <依頼ファイル> > <ログ> 2>&1`
- 調査: `codex exec -s read-only -o <結果ファイル> - < <依頼ファイル> > <ログ> 2>&1`（Web 調査は `-c 'web_search="live"'` を加える）
- レビュー: `codex exec review --base origin/<PR の向き先> -c 'sandbox_mode="read-only"' -o <結果ファイル> > <ログ> 2>&1`（通常のブランチは `origin/develop`、リリース PR（develop → main）は `origin/main`。未コミット分は `--base origin/<PR の向き先>` を `--uncommitted` に替える）
- ビルドやテストのキャッシュがサンドボックス外にある場合は、`-c 'shell_environment_policy.set.<変数名>="/tmp/<ディレクトリ>"'` で書き込める場所を指定する。
- 依頼には使うスキル、目的、仕様ディレクトリまたは対象パス、完了条件、検証コマンドを書き、ファイル内容は貼らない。
- 長い処理はバックグラウンドで実行する。読むのは結果ファイルだけにし、ログは失敗時に該当箇所を読む。
- 依頼には、テストは静かなモード（`./mvnw -q` など）で実行し、長い出力は失敗箇所だけを読むことを書く。
- レビューは実装がまとまってから1回行う。指摘を直した後の再レビューは、重大な指摘（P0・P1）があった場合だけにする。`AGENTS.md` の「仕様のライフサイクル」が求める最終差分のレビューは、この制限の対象外とする。
- 実装結果は `git status --short`（新規ファイル）、`git diff --stat` と検証結果で確認し、差分全体を読み直さない。
- Codex が使えない場合（利用上限、障害など）は、Claude が代わりに作業してよい。代行した作業と理由を利用者に報告する。Claude が実装した内容を同じセッションで確認しても、レビュー済みには数えない。
- `project-orchestrator` を使う場合、Codex の協調ツールは Claude Code のサブエージェントに読み替える。
