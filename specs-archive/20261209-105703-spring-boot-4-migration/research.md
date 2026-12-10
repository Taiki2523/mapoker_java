# Research: Spring Boot 4 系への移行

調査日: 2026-12-09。Codex が認証エラー（401）で使えなかったため、Claude が代行した。根拠は Maven Central の BOM（`spring-boot-dependencies-<版>.pom`）と spring.io の公式ページ。サブエージェント経由で読んだ公式ページの内容は要約を含むため、版の数値は BOM を直接取得して確認した。

## R1. 移行先の版

| 候補 | Framework | Security | Flyway | 評価 |
|---|---|---|---|---|
| 4.0.10 | 7.0.11 | 7.0.9 | 11.14.1 | 修正版を含む。4.0 系の OSS サポート終了が近い可能性（2026-12-31 とする記事あり。**公式では未確認**） |
| **4.1.3（採用）** | 7.0.11 | 7.1.3 | 12.4.0 | 修正版を含む。4.1 系の最新パッチ。4.2 より変更量が小さく、4.0 より長く保守される見込み |
| 4.2.0 | 7.1.0 | 7.2.0 | 12.11.0 | 最新だが Framework が 7.1 系で変更が大きい。GA 直後 |

- 4.1.0 の公式リリースノートは Framework 7.0.8（修正版 7.0.9 より前）。**4.1.0 は不可、4.1.1 以降が必要**。4.1.3 は 7.0.11 で、`mvn dependency:tree` で実測する（タスク化）。
- Decision: Spring Boot 4.1.3。ただし実施時点で 4.1 系にさらに新しいパッチがあれば、それを使う。
- Rationale: 修正版を含み、メジャー更新の変更量を最小化しつつ、サポート期間も確保できる。
- Alternatives: 4.0.10（サポート終了が近い）、4.2.0（変更量が大きい）。
- 未確認: Boot 4.0 / 4.1 の OSS サポート終了日（公式ページに記載なし）。

## R2. 脆弱性の分類

- CVE-2026-47884: Medium（spring.io）。CVE-2026-47890: Low（spring.io）。OSS の修正版はどちらも Framework 7.0.9。6.2 系の修正は Enterprise Support のみ。
- 対応目標（vulnerability-response）: Medium は 30 日、Low は 90 日。検出確認日は 2026-12-09 の例外承認日以前。Medium の 30 日目標と、spec の SC-002（2027-01-31）の整合を確認する。起点が 2026-12-09 なら 30 日は 2027-01-08 で、2027-01-31 の目標のほうが遅い。**利用者の承認済み例外（再評価期限 2027-03-31）の範囲内なので、目標超過を Issue に記録して進める**。
- 公開区分: 公開済み CVE の依存更新 → 公開 Issue。本文に悪用条件は書かない。

## R3. Jackson 3 への移行

事実:
- Boot 4 は Jackson 3（`tools.jackson` パッケージ）を優先し、`JsonMapper` を自動構成する。`ObjectMapper` Bean を定義しても自動構成を置き換えない（公式移行ガイド）。
- 注釈 `jackson-annotations` は `com.fasterxml.jackson.annotation` のまま（公式移行ガイド）。したがって DTO と domain の `@JsonProperty` / `@JsonCreator` の import は変更不要。
- BOM に `jackson-2-bom.version=2.21.8` と `jackson-bom.version=3.1.8` が併存する。

影響箇所（このリポジトリ）:
- `ObjectMapper` を DI で受けるのは `PostgresGameRepository`、`PostgresHandHistoryRepository`、`PostgresUserTableHistoryRepository` と、テスト 2 ファイル（`AuthSecurityTest`、`TableControllerIntegrationTest`）。
- `JsonProcessingException`（チェック例外）は Jackson 3 で `JacksonException`（非チェック）になる。各 `catch` の書き換えが必要。
- `new TypeReference<...>() {}`（`PostgresGameRepository` 338 行目付近）はパッケージが変わる。

Decision: 完全移行（`spring-boot-jackson2` を使わない）。`JsonMapper` を注入する。
Rationale: 暫定ブリッジは非推奨で、後で必ず作業が発生する。影響箇所が少ない。
Alternatives: ブリッジ使用（却下）。

**未確認で、テストで検出するもの**（断定しない）:
- Jackson 3 で既定値が変わる設定（プロパティの出力順、日付、null、未知プロパティ、列挙の扱い）が、API 応答と DB の JSON 列の表記を変えるか。→ 特性化テストで比較する。変わる場合は設定で現行の表記に合わせる。
- Jackson 2 が書いた既存の JSON 列を Jackson 3 で読めるか。→ 固定データのテスト。

## R4. 依存の固定（pom.xml）

| 固定 | 現在 | 4.1.3 の BOM | 判断 | 理由 |
|---|---|---|---|---|
| `jackson-bom.version` | 2.21.8 | 3.1.8（`jackson-2-bom.version` が 2.21.8） | **削除** | 残すと Jackson 3 の BOM を Jackson 2 の版で上書きし、壊れる。2 系は BOM が同じ版を管理 |
| `tomcat.version` | 10.1.61 | 11.0.27 | **削除** | 10.x の固定は Tomcat 11 と不整合 |
| `postgresql.version` | 42.7.14 | 42.7.14 | **削除** | 同一 |
| `log4j2.version` | 2.25.5 | 2.25.5 | **削除** | 同一（4.1.3）。4.2.0 は 2.26.1 |
| `guava.version` | 33.7.2-jre | 管理なし | **維持** | google-api-client 経由の修正版固定。BOM に `guava.version` はない。`dependencyManagement` の固定を残す |

実施時に再確認: 実際の `mvn dependency:tree` と Trivy の結果で、固定の削除が検出を再発させないこと（SC-007）。

## R5. 依存の改名・追加（公式移行ガイド）

- `spring-boot-starter-web` → `spring-boot-starter-webmvc`
- Flyway は `spring-boot-starter-flyway` が必要（現在は `flyway-core` と `flyway-database-postgresql` を直接依存）。
- テスト: `@WithMockUser` などは `spring-boot-starter-security-test`。`@SpringBootTest` は MockMvc を自動構成しなくなるため `@AutoConfigureMockMvc` を足す。`@MockBean`/`@SpyBean` は削除（`@MockitoBean`/`@MockitoSpyBean`）。
- 一括互換の `spring-boot-starter-classic` は使わない。
- 具体的な starter 名は実施時にコンパイルエラーと依存解決で確定する（未確認の部分）。

## R6. Spring Security 7 / WebSocket

- `SecurityConfig` は lambda DSL を使用済みで、`WebSecurityConfigurerAdapter` は使っていない（確認済み）。
- `@EnableWebSocketSecurity` と `MessageMatcherDelegatingAuthorizationManager` の API は 7 系で維持されているか**未確認**。`WebSocketSecurityTest` で検出する。
- CSRF の既定動作（遅延トークン、`/ws/**` の除外、セッション更新時のトークン再発行）は移行前後で同一でなければならない。既存の CSRF テストに加え、特性化テストで担保する。
- 再ログインは許容済み（spec の Clarifications）。ただしログイン後の挙動は同一。

## R7. Tomcat 10.1 → 11（Servlet 6.1）

- Boot 4 で Tomcat 11 になる。Cookie 設定（`server.servlet.session.cookie.*`）、`server.forward-headers-strategy=framework`、Jakarta WebSocket の挙動は特性化テストと起動確認で確認する。

## R8. 第三者ライブラリ

- google-api-client 2.7.2: Jackson に依存せず gson / Guava を使う（POM で確認）。Spring Boot の版とは独立。**実際の Google ID トークン検証の動作確認は本番外では不可のため、ユニットテストの範囲で確認**し、残るリスクとして記録する。
- T027 は検証器に渡す設定と結果に対するアプリ側の挙動をモックで固定した。署名・期限・audience の暗号的判定は第三者ライブラリの責務であり、本番の実トークンでの動作確認は未実施（残るリスク）。
- bucket4j-core 8.10.1: Spring 非依存の見込み。`LoginRateLimitFilter` のテストで確認。

## R9. 検査（Trivy）

- 例外の対象パスは `spring-webmvc-6.2.19.jar`。移行後は `spring-webmvc-7.0.11.jar` になり、旧パスの例外は無効。2 件を削除する。
- Tomcat 11.0.27 や Flyway 12 などで新たな指摘が出る可能性がある。出たら内容を記録し、修正するか、承認を得た期限付き例外とする（spec のシナリオ 3）。
- 検査の実行はコンテナ検査と同じ Trivy イメージ（`ghcr.io/aquasecurity/trivy@sha256:790fd66d...`）で行う。この環境で docker が動くかは**未確認**。動かなければ CI の結果で確認する。

## R10. 文書・規約の更新

- 憲章の技術制約「Spring Boot 3.x」→「4.x」。`/speckit-constitution` で 1.1.0 に改定（Claude が実施）。
- `要件定義書.md` の「Spring Boot 3.x」を更新し、利用者の合意後に `python3 harness/requirements.py` を実行する。
- `docs/specs/` の永続仕様: 振る舞いが変わらないため更新しない。理由（挙動同一の移行）を PR に記録する。
- 「Spring Boot 3.x」の記述の更新対象（grep で確認済み）: `CLAUDE.md` 58 行目、`README.md` 3 行目、`docs/designs/DECISIONS.md` 5 行目（採用理由の記録。経緯は上書きせず、4.x への変更と日付を追記する）、`要件定義書.md` 25 行目。`docs/designs/SECURITY.md` の「3.5.13 から 3.5.16」は過去の変更記録として残し、今回の変更を追記する。
