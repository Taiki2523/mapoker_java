# Implementation Plan: Spring Boot 4 系への移行

**Branch**: `claude/hopeful-cannon-gl2awu`（実行環境が指定する作業ブランチ。憲章の `type/topic` からの例外。PR の件名は `chore(deps): ...` とする） | **Date**: 2026-12-09 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/20261209-105703-spring-boot-4-migration/spec.md`

## Summary

Spring Boot 3.5.16 を **4.1 系の実施時点の最新パッチ（2026-12-09 時点は 4.1.3。以降の `4.1.3` と各版の数値は、この時点の参考値）**（Spring Framework 7.0.11、Spring Security 7.1.3、Jackson 3.1.8、Tomcat 11.0.27）へ更新し、`.trivyignore.yaml` の Spring Web MVC 向け例外 2 件を不要にする。外部から見える振る舞い（HTTP の全ルート、STOMP、認証・CSRF・CORS、DB の JSON 列）は変えない。

進め方の核は次の 2 点。

1. **移行前に特性化テストを足す**: 現行（3.5.16）で成功する、シリアライズ表記と主要な契約のテストを先に追加してコミットする。移行後は、このテストを**アサーションを変えずに**通すことを同一性の証拠とする（FR-011、FR-012、SC-005）。
2. **Jackson 3 へ完全移行する**: 互換用の `spring-boot-jackson2` は使わない。DB の既存 JSON（Jackson 2 が書いたもの）を Jackson 3 で読める固定データのテストを加える（FR-008、SC-006）。

詳細な判断は [research.md](research.md)。

## Technical Context

**Language/Version**: Java 21（変更しない）。Boot 4.1 の基準は Java 17 以上で、21 は対応範囲内

**Primary Dependencies**: Spring Boot 4.1.3（Spring Framework 7.0.11、Spring Security 7.1.3、Jackson 3.1.8、Tomcat 11.0.27、Flyway 12.4.0、PostgreSQL JDBC 42.7.14）。直接依存: bucket4j-core 8.10.1、google-api-client 2.7.2、Lombok

**Storage**: PostgreSQL（Flyway。既存 `V*.sql` は不変）。JSON 列 `deck` / `community` / `hole` / `acted` と、`last_showdown` などを Jackson で読み書き

**Testing**: 現行は JUnit 5（Boot 3.5 の管理版）。移行後は Boot 4.1.3 の管理版 JUnit 6.0.3（テストの記述は JUnit Jupiter の API で互換の見込み。実施時に確認）、Mockito、Spring Security Test、Testcontainers（`src/test/java` 配下の統合テスト）、JaCoCo 85%

**Target Platform**: Linux コンテナ（`eclipse-temurin:21-jre-alpine`）。CI の container-scan (backend)（Trivy）

**Project Type**: web-service（backend のみが対象。frontend は変更しない）

**Performance Goals**: 劣化させない。移行前後で起動時間とテスト時間に大きな差が出ないことの目視確認に留める

**Constraints**: API と DB 表記の同一性、Flyway 追記のみ、ドメイン層は Spring 非依存、公開リポジトリのため悪用情報を書かない

**Scale/Scope**: main の Java ファイル約 30 本が `com.fasterxml.jackson` を import（うち移行が必要なのは `ObjectMapper` 系の約 4 本とテスト 2 本。注釈のパッケージは維持される。詳細は research.md）、`@SpringBootTest` 4 ファイル、MockMvc 系 5 ファイル

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| 原則 | 判定 | 根拠 |
|---|---|---|
| I. ロジックはバックエンドのみ | 適合 | フロント変更なし。API 契約不変 |
| II. ドメイン層はフレームワーク非依存 | **既存の逸脱あり（本 Feature の範囲外）** | `domain` は既に Jackson の注釈（`@JsonCreator`、`@JsonValue`）を import しており、憲章の「Java 標準ライブラリのみ」から逸脱している。注釈パッケージは Jackson 3 でも `com.fasterxml.jackson.annotation` のため、本 Feature では変更不要。**本 Feature で悪化させない**（Jackson 注釈以外の import を増やさないことを検査テストで担保）。注釈を境界層へ移す是正は、API の表記を変えうる別件として、別 Issue で扱う |
| III. テストで守る | 適合 | 特性化テストを先に追加。JaCoCo は移行前の実測値（0.773）から下げない（85% の未達は既存の状態で、別 Issue） |
| IV. マイグレーションは追記のみ | 適合（要検証） | `V*.sql` は編集しない。Flyway 11→12 の major 更新で checksum 不一致が出ないことを検証する。出ても `repair` は使わない |
| V. 機密情報をコミットしない | 適合 | 設定値の追加なし |
| 技術制約「Spring Boot 3.x」 | **不適合（改定で解消）** | 本 Feature で 4.x になるため、憲章を `/speckit-constitution` で 1.1.0 に改定する。**フェーズ B の前に完了する**（tasks.md T019）。理由は本計画 |

ゲート判定: 不適合は技術制約の文言のみで、憲章の改定をフェーズ B の前に行うことで解消する。原則 II の既存の逸脱は本 Feature の範囲外として記録し、悪化させない。

## Project Structure

### Documentation (this feature)

```text
specs/20261209-105703-spring-boot-4-migration/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   └── compatibility.md
└── tasks.md             # $speckit-tasks（Codex）が作成する
```

### Source Code (repository root)

```text
mapoker-backend/
├── pom.xml                                  # 親 4.1.3、starter 名変更、固定の整理
├── src/main/java/com/mapoker/
│   ├── infrastructure/persistence/          # Postgres*Repository の ObjectMapper→JsonMapper、例外型
│   ├── infrastructure/config/               # SecurityConfig、WebSocketSecurityConfig*（API 差分の確認）
│   ├── interfaces/http/                     # 注釈のみ。パッケージ変更なし
│   └── domain/                              # 変更しない（注釈の import は維持）
├── src/test/java/                           # 特性化テストの追加、2 ファイルの ObjectMapper 利用
├── src/test/java/com/mapoker/               # Testcontainers を使う PostgresPersistenceIntegrationTest（Flyway 12 と JSON 読み出しの確認）。`src/integrationTest/` は現状存在しない
└── Dockerfile                               # 変更見込みなし（Java 21 のまま）
.trivyignore.yaml                            # 2 件を削除
docs/designs/SECURITY.md                     # 更新
.specify/memory/constitution.md              # 改定（1.1.0）
要件定義書.md                                 # 技術記述の更新（利用者合意後に harness/requirements.py）
CLAUDE.md、README.md、docs/designs/DECISIONS.md   # 「Spring Boot 3.x」の記述を 4.x に更新
```

**Structure Decision**: 既存の backend 構成を維持する。コードの構造変更はしない。

## 実施の順序（フェーズ）

| フェーズ | 内容 | 検証 |
|---|---|---|
| A. 基準の固定 | 3.5.16 で特性化テストを追加（全 HTTP ルート、JSON 表記、DB の既存 JSON 読み出し、CSRF、STOMP、エラー形式、Google ID トークン検証の境界、domain の import 検査）。ベースラインの `./mvnw verify` 結果を記録 | 現行で全成功。命令カバレッジの実測値を記録（0.773）。DB テストがスキップされていない |
| 憲章の改定 | 技術制約を 4.x に改定（Claude） | B の前に完了 |
| B. 基盤の更新 | 親を 4.1 系最新パッチに、starter を改名。固定の整理。Security 7・Tomcat 11 の設定調整 | 依存解決の成功、Framework 7.0.9 以降。Boot 4 は Jackson 2 を含まないため、**コンパイルの成功は要求しない**。コンパイルエラーが Jackson 型に起因するものだけであることを記録 |
| C. Jackson 3 | `ObjectMapper`/`JsonProcessingException`/`TypeReference` を `tools.jackson` 系へ。注釈は維持 | `test-compile` の成功と、A のテストの**アサーションが無改変**で全件成功 |
| D. 検査と文書 | `.trivyignore.yaml` から 2 件削除、SECURITY.md 更新、要件定義書更新（憲章の改定は B の前に完了済み） | container-scan が例外なしで成功 |
| E. 最終確認 | `./harness/verify.sh`、`./mvnw verify`、コンテナ起動（postgresql/production）、別セッションのレビュー | quickstart.md の全項目 |

## Complexity Tracking

| 追加する複雑さ | 理由 | 却下した単純な案 |
|---|---|---|
| domain の import 検査テスト | 原則 II の既存の逸脱を悪化させないため | 検査せず運用で気を付ける |
| 移行前に特性化テストを追加 | 「挙動が同一」を客観的に示すため。Jackson 3 の既定値差を機械的に検出する | 既存テストのみで判断する（既存は表記の同一性を直接検査していない見込み） |
| Jackson 2 互換ブリッジ（`spring-boot-jackson2`）を使わない | 非推奨の一時措置で、将来の Boot で消える。移行を二度手間にしない | ブリッジで暫定対応する |
