---
description: "Spring Boot 4 系への移行の実装・検証タスク"
---

# Tasks — Spring Boot 4 系への移行

[仕様](spec.md)、[計画](plan.md)、[調査](research.md)、[データモデル](data-model.md)、[互換性契約](contracts/compatibility.md)、[検証手順](quickstart.md) に従う。パスはリポジトリ直下からの相対パスとする。Maven Wrapper は `mapoker-backend/` で実行する。

全フェーズで Java 21、DB スキーマ、フロントエンドを維持する。既存の Flyway `V*.sql` は編集せず、`flyway repair` は使わない。`com.mapoker.domain` に Spring や Jackson 3 の import を追加せず、既存の Jackson 注釈は維持する。公開するタスク、コードコメント、コミット、Issue、PR、文書、ログには攻撃手順、悪用条件、認証情報や検出ツールの本文を記載しない。

## フェーズ A — 3.5.16 での特性化（US2・US4）

**完了条件**　基盤更新より前に現行の契約を自動テストで固定する。特性化テストは Jackson のメジャーに依存させず、`jsonPath`、文字列比較、または DB の読み出し結果の比較を使う。Jackson 2 / 3 の `ObjectMapper` をテストから直接使わない。

- [ ] T001 [P] [US2] `CLAUDE.md` に列挙された HTTP 13 本について既存テストの網羅範囲を確認し、`mapoker-backend/src/test/java/com/mapoker/interfaces/http/HttpCompatibilityTest.java` に不足分を追加する。移行前のステータス、リクエスト形式、応答の項目名・型、エラー本文、日付・数値・null・列挙の表記、進行中とショーダウン時のホールカードの可視性を固定する。
- [ ] T002 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/interfaces/http/AuthCsrfCompatibilityTest.java` に認証・CSRF・CORS の不足分を追加する。CSRF 取得と `no-store`、正しいトークンでの変更、欠落・不正・ログイン前の旧トークンの拒否、ログイン時のセッション ID とトークンの更新、ログアウト、Cookie 属性、CORS 応答、local プロファイルの挙動を現行結果で固定する。
- [ ] T003 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/infrastructure/config/StompCompatibilityTest.java` に、CSRF を伴う CONNECT の成功と拒否、認証済み購読と権限外の購読・送信の拒否、`GameBroadcastPayload`・`HoleCardsPayload`・`MembersBroadcastPayload` の項目名・型と手札の公開範囲の特性化テストを追加する。
- [ ] T004 [P] [US4] `mapoker-backend/src/test/java/com/mapoker/PostgresPersistenceIntegrationTest.java` に、3.5.16 が生成した固定 JSON を既存マイグレーション適用済みの Testcontainers PostgreSQL から読み、現行リポジトリでの書き出しも比較するテストを追加する。`docs/designs/db_schema.md`、`mapoker-backend/src/main/resources/db/migration/`、リポジトリ実装で履歴列を特定し、固定データは `mapoker-backend/src/test/resources/compatibility/` に置く。
- [ ] T005 T001〜T004 の後、`mapoker-backend/pom.xml` が 3.5.16 の状態で `./mvnw verify` を実行する。既存・追加テストが全件成功し JaCoCo が 85% 以上であることを確認し、依存ツリー、起動・テスト時間、検証結果を `quickstart.md` の手順に沿って作業記録に残す。**成功を確認してから Claude が特性化テストを独立したコミットにまとめ、その SHA を記録する。コミット完了後に B を開始する。**

## フェーズ B — Boot 4.1.3 の基盤（US3・US2）

**完了条件**　Java 21 のまま依存を解決し、`./mvnw -q test-compile` が成功する。`./mvnw test` の全件成功の判定は、Jackson 3 への移行を含む C の完了時に置く（Claude 決定 2026-12-09。Boot 4 は `ObjectMapper` Bean を自動構成せず、Jackson 3 の移行なしではテストが起動しないため）。B では、失敗の原因が Jackson 移行前の型や Bean であることを記録する。

- [ ] T006 [US3] `mapoker-backend/pom.xml` の親を 4.1.3 に更新し、Web MVC・Flyway・テスト用 starter を `research.md` R5 に従って切り替える。Flyway の PostgreSQL モジュールと既存の Testcontainers 実行経路を維持し、classic starter と Jackson 2 互換ブリッジを導入しない。
- [ ] T007 [US3] T006 の後、[data-model.md](data-model.md) の依存固定表と research.md R4 に従って `mapoker-backend/pom.xml` の Jackson・Tomcat・PostgreSQL JDBC・Log4j 2 の固定を削除し、Guava 33.7.2-jre の固定と理由を残す。BOM と依存ツリーを A の記録と比較し、5 件それぞれの判断・理由と実解決版を記録する。`spring-webmvc` が 7.0.9 以上で 6.2.x が残らず、Guava が修正版以上であることを確認する。
- [ ] T008 [P] [US2] T007 の後、`mapoker-backend/src/main/java/com/mapoker/infrastructure/config/SecurityConfig.java`、`WebSocketConfig.java`、`WebSocketSecurityConfigLocal.java`、`WebSocketSecurityConfigProd.java` と `mapoker-backend/src/main/resources/application.properties` の Security 7・Tomcat 11 互換性を確認し、必要な API・設定だけを調整する。Cookie・転送ヘッダー・CORS・CSRF・STOMP の現行契約を維持する。
- [ ] T009 [P] [US2] T007 の後、`mapoker-backend/src/test/java/` の既存テストを Boot 4 のテスト API とアノテーションへ適合させる。MockMvc の自動構成と Mockito の置換を必要な箇所に適用し、テストの意図・期待値・実行範囲を保って変更理由を記録する。A で追加したテストは無改変で使う。
- [ ] T010 T008・T009 の後、`mapoker-backend/` で `./mvnw -q test-compile` を実行して成功を確認し、`./mvnw test` も実行して結果を記録する。Jackson 移行前の型や Bean が原因の失敗は箇所を記録して C（T011〜T013）で解消する。それ以外の原因の失敗は B で修正する。

## フェーズ C — Jackson 3 と契約の検証（US2・US4）

**完了条件**　A のテストが無改変で成功し、既存 DB の JSON を読み書きできる。書き戻したデータを A の 3.5.16 コードでも読めることを確認する。

- [ ] T011 [P] [US4] `mapoker-backend/src/main/java/com/mapoker/infrastructure/persistence/PostgresGameRepository.java` で Boot 管理の `JsonMapper`、Jackson 3 の `JacksonException` と `TypeReference` に移行する。[data-model.md](data-model.md) の `games.deck`、`games.community`、`games.acted`、`players.hole`、`games.last_showdown`、`games.showdown_declarations` の読み書きの同一性を保つ。
- [ ] T012 [P] [US4] `mapoker-backend/src/main/java/com/mapoker/infrastructure/persistence/PostgresHandHistoryRepository.java` と `mapoker-backend/src/main/java/com/mapoker/infrastructure/persistence/PostgresUserTableHistoryRepository.java` を同じ Jackson 3 API に移行し、[data-model.md](data-model.md) の履歴系テーブルの JSON を保持する。対象列（`hand_history.players`、`hand_history.winners`、`user_table_sessions.flags`）は DDL と実装を照合する。
- [ ] T013 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/interfaces/http/AuthSecurityTest.java` と `mapoker-backend/src/test/java/com/mapoker/interfaces/http/TableControllerIntegrationTest.java` の既存 Mapper 利用を Jackson 3 用に変え、テストの意図と期待値を維持する。
- [ ] T014 [US2] T011〜T013 の後、`mapoker-backend/src/main/resources/application.properties` と `mapoker-backend/src/main/java/com/mapoker/interfaces/http/` のシリアライズ・デシリアライズ・エラーマッピングを A のテストで比較し、既定値に差が出る箇所は設定や既存の境界コードで現行の表記に合わせる。A のテストの変更が必要に見える場合は差分を記録して利用者に確認する。
- [ ] T015 [US4] T014 の後、`mapoker-backend/src/test/java/com/mapoker/PostgresPersistenceIntegrationTest.java` と `quickstart.md` に従い、3.5.16 で適用済みのマイグレーションを持つ DB を移行版で起動して Flyway 履歴とデータの読み書きを検証する。同じ検証用 DB で移行後に書いたゲーム状態と履歴を A のコミットのコードから読み、ロールバック時の互換性も確認する。checksum の不一致は原因を調査して記録する。

## フェーズ D — 検査と文書（US1・横断）

**完了条件**　対象の例外 2 件を削除したイメージ検査が成功し、検査結果と採用技術が文書に反映されている。

- [ ] T016 [P] [US1] `.trivyignore.yaml` から [data-model.md](data-model.md) の CVE-2026-47884 と CVE-2026-47890 の 2 項目を削除する。
- [ ] T017 [US1] T016 の後、`.github/workflows/security.yml` の `container-scan (backend)` で移行後の `mapoker-backend/Dockerfile` の実行イメージを検査し、対象の Spring Web MVC 指摘がなく、移行前に解消済みの指摘も再発しないことを確認する。新たな指摘は記録・分類し、修正または利用者承認済みの期限付き例外として別途扱う。
- [ ] T018 [US1] T017 の後、`docs/designs/SECURITY.md` に解決版、例外削除、検査結果の件数と内訳、残る指摘の評価を記録し、3.5.13 → 3.5.16 の履歴を保持する。[research.md](research.md) R2 の Medium 対応目標と合意済みマージ目標 2027-01-31 の差は、利用者確認後に公開 Issue へ記録する。
- [ ] T019 [P] **Claude が実施**。`/speckit-constitution` で `.specify/memory/constitution.md` の Spring Boot 技術制約を 4.x に改定し、版を 1.1.0 として理由と改定日を記録する。
- [ ] T020 [P] `要件定義書.md` の採用技術を Spring Boot 4.x にする内容を利用者と確認する。合意後に決定事項と合意日を記録して更新し、`python3 harness/requirements.py` を実行する。
- [ ] T021 [P] `CLAUDE.md` と `README.md` の採用技術を Spring Boot 4.x に更新する。`docs/designs/DECISIONS.md` には従来の経緯を残し、4.x への移行理由と決定日を追記する。Google ID トークン検証の確認範囲と残る制約を research.md R8 に従って記録する。

## フェーズ E — 最終確認（US2・US4・横断）

**完了条件**　[quickstart.md](quickstart.md) の全項目、収束確認、最終差分の別セッションレビューが完了している。マージ目標は 2027-01-31 とし、本番反映は移行完了後の運用手順に委ねる。

- [ ] T022 [P] [US2] `quickstart.md` と `contracts/compatibility.md` に従い、移行前後でゲーム作成から終了、ルーム参加・退席・再バイイン、ログイン・ログアウト、CSRF 付き変更、STOMP 購読と更新をスモーク比較する。HTTP 13 本の契約と主要 WebSocket フローの差分が 0 件であること、Google 認証とレート制限を既存のテスト範囲で確認し、再ログイン後の挙動を比較する。
- [ ] T023 [P] [US4] `docker-compose.yaml` と `mapoker-backend/Dockerfile` でバックエンドイメージをビルドし、postgresql / production プロファイルで起動する。`/actuator/health` が UP、`/v1/auth/csrf` がトークンを返すことを確認し、起動・テスト時間を A の記録と比較する。
- [ ] T024 [US4] Claude がリポジトリ直下の `./harness/verify.sh` と `mapoker-backend/` の `./mvnw spotless:check`・`./mvnw verify` を実行する。全必須チェック、A の無改変テストを含む全テスト、JaCoCo 85% 以上を確認し、失敗時はチェック名と終了コード、未実行時は理由を記録する。`quickstart.md` の依存ツリー・検査・文書の確認も完了する。
- [ ] T025 T022〜T024 の後、`tasks.md` を基に収束確認を行う。`docs/specs/` への反映要否を利用者に確認し、振る舞いが同じため永続仕様の更新が不要である理由を PR に記録する。恒久利用する検証資産が Feature ディレクトリの外にあることを確認してから、Claude が `/spec-archive` でアーカイブする。
- [ ] T026 T025 の後、アーカイブを含む最終差分に対して Claude が `./harness/verify.sh` の成功を確認し、別セッションのレビューを受ける。`AGENTS.md` に従い、永続仕様の矛盾・反映漏れ・旧記述の残り、Flyway SQL の差分とドメインの import を確認する。検証・レビュー結果を利用者に報告し、利用者が PR をマージする。

## 依存関係と実装戦略

A（T005 のコミット） → B（基盤） → C（契約と DB 互換性） → D（例外削除と文書） → E（最終確認）。[P] は記載した前提の完了後に、同じファイルを変更せず並行できる作業を示す。

| ストーリー | 独立した判定 | 並行実行の例 |
|---|---|---|
| US1（P1） | 対象 2 件が例外ファイルに存在せず、バックエンドのイメージ検査が成功する | C の後、T016 と T019〜T021 を並行し、T017 → T018 と進む |
| US2（P1） | HTTP・認証・STOMP の特性化テストが無改変で成功し、主要フローが移行前と一致する | A では T001〜T003、B では T008・T009 を並行する |
| US3（P2） | 固定 5 件の判断理由、解決版、検査での再発有無を確認できる | POM の T006 → T007 は直列とし、確定後に T008・T009 へ進む |
| US4（P2） | 実 DB での双方向の読み出し、本番相当での起動、品質ゲートが成功する | C では T011・T012 を並行でき、E では T023 を T022 と並行できる |

最初の成果は 3.5.16 の特性化テストが通ったコミットとする。移行の最小受け入れ単位は A〜E の全体とし、検査の成功と互換性の両方を確認してからマージする。
