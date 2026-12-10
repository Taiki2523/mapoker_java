---
description: "Spring Boot 4 系への移行の実装・検証タスク"
---

# Tasks — Spring Boot 4 系への移行

[仕様](spec.md)、[計画](plan.md)、[調査](research.md)、[データモデル](data-model.md)、[互換性契約](contracts/compatibility.md)、[検証手順](quickstart.md) に従う。パスはリポジトリ直下からの相対パスとする。Maven Wrapper は `mapoker-backend/` で実行する。

全フェーズで Java 21、DB スキーマ、フロントエンドを維持する。既存の Flyway `V*.sql` は編集せず、`flyway repair` は使わない。`com.mapoker.domain` に Spring や Jackson 3 の import を追加せず、既存の Jackson 注釈は維持する。公開するタスク、コードコメント、コミット、Issue、PR、文書、ログには攻撃手順、悪用条件、認証情報や検出ツールの本文を記載しない。

## フェーズ A — 3.5.16 での特性化（US2・US4）

**完了条件**　基盤更新より前に現行の契約を自動テストで固定する。特性化テストは Jackson のメジャーに依存させず、`jsonPath`、文字列比較、または DB の読み出し結果の比較を使う。Jackson 2 / 3 の `ObjectMapper` をテストから直接使わない。Boot 固有のテスト基盤（`@AutoConfigureMockMvc` など）の設定は共通の基底クラスに隔離し、契約のアサーションと分ける（移行時はインフラ部分の調整のみ許容し、アサーションは変えない）。

- [x] T001 [P] [US2] まず `mapoker-backend/src/main/java/com/mapoker/interfaces/http/` の全コントローラー（`/v1/auth`、`games`、`rooms`、`tables`、`wallet`、`admin`、`version`、オフライン操作ほか）から全ルート（メソッド＋パス）の一覧を確定し、各ルートの既存テストの網羅範囲を確認する（`CLAUDE.md` の 13 本は一部）。一覧は `mapoker-backend/src/test/resources/compatibility/routes.txt` に置き、移行後に同じ一覧が実コードと一致することをテストで確認する。そのうえで `mapoker-backend/src/test/java/com/mapoker/interfaces/http/HttpCompatibilityTest.java` に不足分を追加する。移行前のステータス、リクエスト形式、応答の項目名・型、エラー本文、日付・数値・null・列挙の表記、進行中とショーダウン時のホールカードの可視性を固定する。
- [x] T002 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/interfaces/http/AuthCsrfCompatibilityTest.java` に認証・CSRF・CORS の不足分を追加する。CSRF 取得と `no-store`、正しいトークンでの変更、欠落・不正・ログイン前の旧トークンの拒否、ログイン時のセッション ID とトークンの更新、ログアウト、Cookie 属性、CORS 応答、local プロファイルの挙動を現行結果で固定する。
- [x] T003 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/infrastructure/config/StompCompatibilityTest.java` に、CSRF を伴う CONNECT の成功と拒否、認証済み購読と権限外の購読・送信の拒否、`GameBroadcastPayload`・`HoleCardsPayload`・`MembersBroadcastPayload` の項目名・型と手札の公開範囲の特性化テストを追加する。
- [x] T004 [P] [US4] `mapoker-backend/src/test/java/com/mapoker/PostgresPersistenceIntegrationTest.java` に、3.5.16 が生成した固定 JSON を既存マイグレーション適用済みの Testcontainers PostgreSQL から読み、現行リポジトリでの書き出しも比較するテストを追加する。`docs/designs/db_schema.md`、`mapoker-backend/src/main/resources/db/migration/`、リポジトリ実装で履歴列を特定し、固定データは `mapoker-backend/src/test/resources/compatibility/` に置く。値は**実際に 3.5.16 が書き出したもの**を使う（`Card` は `toCode()` の表記で、例は `"AS"`、`"TH"`）。Docker が使えずスキップされた場合は、T005 の完了条件を満たさない。
- [x] T027 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/application/auth/` に、Google ID トークン検証の境界（`GoogleAuthService` が検証器に渡す設定と、検証結果に対するアプリ側の挙動）を、現行結果として固定するテストを追加する。署名・期限・audience の暗号的な判定は第三者ライブラリの責務で、本タスクでは検証しない。`GoogleAuthService` は検証器を `verifyIdToken` 内で生成するため（`GoogleAuthService.java` 96〜105 行）、本番コードは変えず、Mockito の `mockConstruction(GoogleIdTokenVerifier.Builder.class, ...)` などで生成を差し替え、(a) audience に設定された client-id、(b) `verify` が null／例外のときの拒否、(c) 有効な payload のときの受理と利用者情報の取り出し、を現行結果として固定する。署名の暗号検証そのものは第三者ライブラリの範囲とし、対象外と記録する。差し替えが成立しない場合は、本番コードの変更（テスト容易性のための最小の注入口）を伴う案を Claude に報告して利用者に確認する。**完了条件**: (a)〜(c) が 3.5.16 で成功してコミットされている、または利用者が残余リスクを承認した記録がある。この条件を T005 と T022 の前提とする。
- [x] T028 [P] [US4] `mapoker-backend/src/test/java/com/mapoker/domain/DomainImportGuardTest.java` に、`com.mapoker.domain` の import が Java 標準ライブラリと Jackson の注釈（`com.fasterxml.jackson.annotation.*`）のみであることを検査するテストを追加する。憲章原則 II の既存の逸脱を悪化させないためのもので、注釈を境界層へ移す是正は本 Feature の範囲外（別 Issue）。
- [x] T005 T001〜T004・T027・T028 の後、`mapoker-backend/pom.xml` が 3.5.16 の状態で `./mvnw verify` を実行する。既存・追加テストが全件成功することと、JaCoCo の命令カバレッジの実測値を確認して基準値として記録し（85% の未達は既存の状態で、本 Feature の判定は「移行前の実測値から下がらないこと」。別 Issue）、依存ツリー、起動・テスト時間、検証結果を `quickstart.md` の手順に沿って作業記録に残す。**成功を確認してから Claude が特性化テストを独立したコミットにまとめ、その SHA を記録する。DB の統合テストがスキップされていないこと（Surefire のレポートで skipped=0）も確認する。コミット完了後、T019（憲章改定）を済ませてから B を開始する。**
  - **記録（2026-12-10）**: A の確定 SHA は `f518543`。3.5.16 で `./mvnw verify` のテストは 282 件が全件成功、スキップ 0（Docker デーモンを起動して実行。環境ごとの起動が必要）。JaCoCo の命令カバレッジの基準値は **0.773**（Docker なしは 0.75）。`verify` の 85% 判定は既存の未達で失敗する（本 Feature の範囲外、別 Issue）。依存ツリーと起動・テスト時間の記録は、B の比較時に A の SHA を再実行して取得する。

## フェーズ B — Boot 4.1.3 の基盤（US3・US2）

**完了条件**　T019（憲章の改定）の完了後に開始する。Java 21 のまま依存の解決が成功し、`spring-webmvc` が 7.0.9 以上である。Boot 4 は Jackson 2 を含まず、`ObjectMapper` の import がコンパイルできないため、**B ではコンパイル・テストの成功を要求しない**（Claude 決定 2026-12-09、同日修正）。コンパイルエラーが Jackson の型（`ObjectMapper`、`JsonProcessingException`、`TypeReference`）に起因するものだけであることを記録する。`test-compile` と全テストの成功の判定は C に置く。

- [x] T006 [US3] T019 の後、`mapoker-backend/pom.xml` の親を **4.1 系の実施時点の最新パッチ**（2026-12-09 時点は 4.1.3。Maven Central で確認）に更新し、Web MVC・Flyway・テスト用 starter を `research.md` R5 に従って切り替える。Flyway の PostgreSQL モジュールと既存の Testcontainers 実行経路を維持し、classic starter と Jackson 2 互換ブリッジを導入しない。
- [x] T007 [US3] T006 の後、[data-model.md](data-model.md) の依存固定表と research.md R4 に従って `mapoker-backend/pom.xml` の Jackson・Tomcat・PostgreSQL JDBC・Log4j 2 の固定を（4.1.3 の BOM での調査結果として）削除し、Guava 33.7.2-jre の固定と理由を残す。ここでの削除・維持は、**採用した版の BOM と実際の依存ツリー**に基づいて 5 件それぞれを再判定する（`research.md` R4 は 4.1.3 の場合の結果）。A の記録と比較し、判断・理由・実解決版を記録する。`spring-webmvc` が 7.0.9 以上で 6.2.x が残らず、Guava が修正版以上であることを確認する。
- [x] T008 [P] [US2] T007 の後、`mapoker-backend/src/main/java/com/mapoker/infrastructure/config/SecurityConfig.java`、`WebSocketConfig.java`、`WebSocketSecurityConfigLocal.java`、`WebSocketSecurityConfigProd.java` と `mapoker-backend/src/main/resources/application.properties` の Security 7・Tomcat 11 互換性を確認し、必要な API・設定だけを調整する。Cookie・転送ヘッダー・CORS・CSRF・STOMP の現行契約を維持する。
- [x] T009 [P] [US2] T007 の後、`mapoker-backend/src/test/java/` の既存テストを Boot 4 のテスト API とアノテーションへ適合させる。MockMvc の自動構成と Mockito の置換を必要な箇所に適用し、テストの意図・期待値・実行範囲を保って変更理由を記録する。A で追加したテストの**アサーションは変えず**、テスト基盤のインフラ（import 先、`@AutoConfigureMockMvc` など）だけを調整する。
- [x] T010 T008・T009 の後、`mapoker-backend/` で `./mvnw -q dependency:tree` と `./mvnw -q compile` を実行する。依存の解決が成功し、コンパイルエラーが Jackson の型に起因するものだけであることを記録する（それ以外の原因は B で修正する）。テストの実行は C で行う。
  - **記録（2026-12-10、フェーズ B の結果）**: Boot 4.1.3。実解決版: spring-webmvc 7.0.11（7.0.9 以上、6.2.x なし）、spring-security-web 7.1.3、tomcat-embed-core 11.0.27、tools.jackson jackson-databind 3.1.8（com.fasterxml の databind 2.x は含まれない）、Flyway 12.4.0、PostgreSQL JDBC 42.7.14、Log4j 2.25.5、Guava 33.7.2-jre。固定 5 件の判断: jackson-bom / tomcat / postgresql / log4j2 は削除（BOM と同一または上位）、guava は維持（BOM 管理外）。`./mvnw compile` のエラー 42 件はすべて `PostgresGameRepository`・`PostgresHandHistoryRepository`・`PostgresUserTableHistoryRepository` の Jackson 2 型（`ObjectMapper`、`JsonProcessingException`、`TypeReference`）に起因し、他の原因はない。これらは C（T011〜T012）で解消する。

## フェーズ C — Jackson 3 と契約の検証（US2・US4）

**完了条件**　`./mvnw test-compile` が成功し、A のテストが**アサーション無改変**（テスト基盤のインフラ調整は記録のうえ許容）で全件成功する。既存 DB の JSON を読み書きできる。書き戻したデータを A の 3.5.16 コードでも読めることを確認する。

- [x] T011 [P] [US4] `mapoker-backend/src/main/java/com/mapoker/infrastructure/persistence/PostgresGameRepository.java` で Boot 管理の `JsonMapper`、Jackson 3 の `JacksonException` と `TypeReference` に移行する。[data-model.md](data-model.md) の `games.deck`、`games.community`、`games.acted`、`players.hole`、`games.last_showdown`、`games.showdown_declarations` の読み書きの同一性を保つ。
- [x] T012 [P] [US4] `mapoker-backend/src/main/java/com/mapoker/infrastructure/persistence/PostgresHandHistoryRepository.java` と `mapoker-backend/src/main/java/com/mapoker/infrastructure/persistence/PostgresUserTableHistoryRepository.java` を同じ Jackson 3 API に移行し、[data-model.md](data-model.md) の履歴系テーブルの JSON を保持する。対象列（`hand_history.players`、`hand_history.winners`、`user_table_sessions.flags`）は DDL と実装を照合する。
- [x] T013 [P] [US2] `mapoker-backend/src/test/java/com/mapoker/interfaces/http/AuthSecurityTest.java` と `mapoker-backend/src/test/java/com/mapoker/interfaces/http/TableControllerIntegrationTest.java` の既存 Mapper 利用を Jackson 3 用に変え、テストの意図と期待値を維持する。
- [x] T014 [US2] T011〜T013 の後、`mapoker-backend/src/main/resources/application.properties` と `mapoker-backend/src/main/java/com/mapoker/interfaces/http/` のシリアライズ・デシリアライズ・エラーマッピングを A のテストで比較し、既定値に差が出る箇所は設定や既存の境界コードで現行の表記に合わせる。A のテストの変更が必要に見える場合は差分を記録して利用者に確認する。
- [x] T015 [US4] T014 の後、`mapoker-backend/src/test/java/com/mapoker/PostgresPersistenceIntegrationTest.java` と `quickstart.md` に従い、3.5.16 で適用済みのマイグレーションを持つ DB を移行版で起動して Flyway 履歴とデータの読み書きを検証する。同じ検証用 DB で移行後に書いたゲーム状態と履歴を A のコミットのコードから読み、ロールバック時の互換性も確認する。`V*.sql` の差分は、T005 で記録した A の SHA を比較元に、**作業ツリー（未コミットを含む）**と比較して確認する（`quickstart.md` 3b）。手順は `quickstart.md` の 3b（旧版初期化 → 新版起動・読み書き → 旧版再読込）に従い、Flyway 履歴、`V*.sql` の差分なし、Postgres 系テストのスキップなしを完了条件とする。Docker が使えない場合は未実施として報告し、合格としない。checksum の不一致は原因を調査して記録する（`repair` は使わない）。
  - **記録（2026-12-10、フェーズ C の結果）**: `./mvnw verify` でテスト 282 件が全件成功、スキップ 0（Docker あり）。JaCoCo の命令カバレッジは 0.7731（基準 0.773 を下回らない）。A のテストのアサーションは変更なし（移行で変えたのは基盤の API 名のみ: `AuthorizationManager.check` → `authorize`、Jackson 3 の `findValuesAsText` → `findValuesAsString`、テスト基盤の import 先）。
  - **T014 の発見**: Boot 4 は自動構成クラスのパッケージを変更しており、`application-local.properties` の `spring.autoconfigure.exclude` の旧クラス名は**黙って無視され**、`local`（DB なし）の起動で DataSource の作成に失敗した。新クラス名（`org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration`、`org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration`）へ更新して解消した。Hibernate は依存に含まれず、除外の指定を削除した。Jackson 3 の既定のプロパティ順は、`JsonMapper` の直接測定で宣言順のまま（アルファベット順にならない）。
  - **T015 の結果**: 旧版（A の `f518543`、Flyway 11）が空の PostgreSQL 16 に 17 件のマイグレーションを適用 → 同じ DB で新版（Boot 4.1.3、Flyway 12.4.0）を起動し、ヘルス `UP`、CSRF 取得 200、`flyway_schema_history` は 17 行のまま、チェックサムは全行同一（`repair` 不要）。`V*.sql` の差分は A の SHA に対して 0 件（作業ツリーと未追跡を含む）。**未実施**: 新版で書いたデータを旧版で読む API 単位の確認。JSON の双方向の同値性は、A の固定データのテスト（旧版・新版の両方で成功）で担保した。
  - **T015 ロールバック確認（2026-12-10）**: 同じ検証用 PostgreSQL 16 に対し、移行後（Boot 4.1.3、Flyway 12.4.0）でゲーム状態・ハンド履歴・テーブル履歴を書き込み、A のコミット `f518543`（Boot 3.5.16、Flyway 11）を起動して読み出した。旧版の Flyway 検証（チェックサム）は通り、デッキ・コミュニティカード・ホールカード・acted・ショーダウン結果・宣言・履歴の players/winners・flags をすべて読めた（一時テスト 2 本、コミットなし）。前項の「未実施」は解消。

## フェーズ D — 検査と文書（US1・横断）

**完了条件**　対象の例外 2 件を削除したイメージ検査が成功し、検査結果と採用技術が文書に反映されている。

- [x] T016 [P] [US1] `.trivyignore.yaml` から [data-model.md](data-model.md) の CVE-2026-47884 と CVE-2026-47890 の 2 項目を削除する。
- [x] T017 [US1] T016 の後、`.github/workflows/security.yml` の `container-scan (backend)` で移行後の `mapoker-backend/Dockerfile` の実行イメージを検査し、対象の Spring Web MVC 指摘がなく、移行前に解消済みの指摘も再発しないことを確認する。CI の失敗判定は High 以上に限られるため、**全 Severity のレポート（`security-backend`）**を取得し、CVE-2026-47884、CVE-2026-47890、および過去に解消済みの指摘を ID で照合する。実行イメージ内の `spring-webmvc` の実際の版も記録する。新たな指摘は記録・分類し、修正または利用者承認済みの期限付き例外として別途扱う。
  - **記録（2026-12-10、T017 の進捗。未完了）**: この環境で、CI と同じ固定の Trivy イメージ（`rootfs --scanners vuln`）を、ビルドした `app.jar` に対して実行した。**移行後 0 件**（全 Severity）。対照として移行前（A のコミット）の `app.jar` は 3 件（`spring-webmvc` 6.2.19 の CVE-2026-47884・CVE-2026-47890、`spring-web` 6.2.19 の CVE-2026-59281）で、検査が機能していることを確認した。実行イメージ全体（OS パッケージ、`docker build` の runtime 段）の検査と、CI の `container-scan (backend)` の成功は、**PR の CI で確認する**（PR の作成は利用者の指示後）。この環境の許可ホストに `pkg-containers.githubusercontent.com` を追加した（Trivy イメージの取得のため）。
  - **記録（2026-12-10、PR #117 の CI）**: 例外なしの `.trivyignore.yaml` で `container-scan (backend)` / `(frontend)` / `(database)` がすべて成功（head `0b47b6b`）。T017 完了。
- [x] T018 [US1] T017 の後、`docs/designs/SECURITY.md` に解決版、例外削除、検査結果の件数と内訳、残る指摘の評価を記録し、3.5.13 → 3.5.16 の履歴を保持する。[research.md](research.md) R2 の Medium 対応目標と合意済みマージ目標 2027-01-31 の差は、利用者確認後に公開 Issue へ記録する。
- [x] T019 **Claude が実施。フェーズ B の開始前に完了する**。`/speckit-constitution` で `.specify/memory/constitution.md` の Spring Boot 技術制約を 4.x に改定し、版を 1.1.0 として理由と改定日を記録する。
- [x] T020 [P] `要件定義書.md` の採用技術を Spring Boot 4.x にする内容を利用者と確認する。合意後に決定事項と合意日を記録して更新し、`python3 harness/requirements.py` を実行する。
- [x] T021 [P] `CLAUDE.md` と `README.md` の採用技術を Spring Boot 4.x に更新する。`docs/designs/DECISIONS.md` には従来の経緯を残し、4.x への移行理由と決定日を追記する。Google ID トークン検証の確認範囲と残る制約を research.md R8 に従って記録する。

## フェーズ E — 最終確認（US2・US4・横断）

**完了条件**　[quickstart.md](quickstart.md) の全項目、収束確認、最終差分の別セッションレビューが完了している。マージ目標は 2027-01-31 とし、本番反映は移行完了後の運用手順に委ねる。

- [x] T022 [P] [US2] `quickstart.md` と `contracts/compatibility.md` に従い、移行前後でゲーム作成から終了、ルーム参加・退席・再バイイン、ログイン・ログアウト、CSRF 付き変更、STOMP 購読と更新をスモーク比較する。T001 の全ルート一覧に対する契約と主要 WebSocket フローの差分が 0 件であること、Google 認証（T027）とレート制限を確認し、再ログイン後の挙動を比較する。
  - **記録（2026-12-10、T022 完了）**: `f518543` と `aaa357a` を compose でビルドし、未ログインの production、local、Google ログインした production（2 アカウント、各版 113 件）で比較した。ログイン・ログアウト・再ログイン、セッション ID と CSRF トークンの更新、権限の拒否、ゲーム進行、参加・退席・再入場・再バイイン（再バイインは local）、手札の公開範囲、STOMP の CONNECT/購読/送信の可否と配信、レート制限は一致（乱数の席・配札を除く）。差分は 2 件で、利用者判断で移行後の挙動を受け入れる（コードは変えない）。(1) `/actuator/health` に `groups` が追加され、local では liveness/readiness が 404→200。項目の追加のみで、production の未ログインではサブパスは 401 のまま。(2) JSON の後ろに余分な文字があるアクション要求は、処理される→400。通常の JSON クライアントは送らない入力で、厳しくなる方向の変化。認証フロー実行時のバックエンドログに両版とも ERROR が 1 行あった（内容は未確認、500 応答はなし）。
- [x] T023 [P] [US4] `docker-compose.yaml` と `mapoker-backend/Dockerfile` でバックエンドイメージをビルドし、postgresql / production プロファイルで起動する。`/actuator/health` が UP、`/v1/auth/csrf` がトークンを返すことを確認し、起動・テスト時間を A の記録と比較する。
  - **記録（2026-12-10、T023 完了）**: `f518543` と `aaa357a` を compose でビルドし、postgresql,production で起動した。両版とも healthy、Flyway 17 件成功（履歴・checksum 一致）、health は UP、`/v1/auth/csrf` は 200・`no-store`。Cookie は HttpOnly/Secure/SameSite=Lax、CORS は許可オリジンのみ。起動ログに ERROR はなく、WARN は移行前からある `UserDetailsServiceAutoConfiguration` の 1 件。アプリ起動は 5.3 秒→5.5 秒（各 1 回）、`clean verify` は 30.5/31.9 秒→32.1/32.1 秒（282 件成功、スキップ 0、終了コード 1 は既知のカバレッジ未達）。
- [x] T024 [US4] Claude がリポジトリ直下の `./harness/verify.sh` と `mapoker-backend/` の `./mvnw spotless:check`・`./mvnw verify` を実行する。全必須チェック、A のテスト（アサーション無改変）を含む全テスト、JaCoCo の命令カバレッジが T005 の基準値（0.773）を下回らないことを確認し、失敗時はチェック名と終了コード、未実行時は理由を記録する。`quickstart.md` の依存ツリー・検査・文書の確認も完了する。
  - **記録（2026-12-10、T024 の進捗。未完了）**: `./mvnw verify`（Docker あり）はテスト失敗 0、JaCoCo 命令カバレッジ 0.7731 で A の基準 0.773 を下回らない（85% ルールの違反は移行前から。別 Issue 扱い）。`./harness/verify.sh` は項目 7（ブランチ名）以外成功。項目 7 は `chore/spring-boot-4` ブランチで再確認が必要。`spotless` は未設定のため対象外（利用者判断待ち）。
  - **記録（2026-12-10、T024 完了）**: ブランチ `chore/spring-boot-4` で `./harness/verify.sh` は 16 項目すべて成功（終了コード 0）。`spotless` はプラグイン未設定のため対象外（利用者承認）。`./mvnw -B clean verify` は 282 件成功、失敗 0、スキップ 0。終了コード 1 は移行前からある 85% ルール未達。命令カバレッジは今回 0.77216 で基準の表示値 0.773 を下回るが、移行前 `f518543` を同じ条件で 3 回測ると 0.77216・0.77216・0.77311 で、差の 10 命令は `GameState` の乱数配札で通る分岐の揺れのため、低下なしと判定した。依存は spring-webmvc 7.0.11、spring-security-web 7.1.3、tomcat-embed-core 11.0.27、tools.jackson 3.1.8、guava 33.7.2-jre で、旧 6.2.x はない。`V*.sql` は `f518543` から差分なし。PR #117 の CI（backend-test、container-scan 3 件ほか）は成功。
- [x] T025 T022〜T024 の後、`tasks.md` を基に収束確認を行う。`docs/specs/` への反映要否を利用者に確認し、振る舞いが同じため永続仕様の更新が不要である理由を PR に記録する。恒久利用する検証資産が Feature ディレクトリの外にあることを確認してから、Claude が `/spec-archive` でアーカイブする。
  - **記録（2026-12-10、T025 完了）**: `speckit-converge` で実装の残作業はなく、文書の残作業 4 件（T029〜T032）を反映した。永続仕様（`docs/specs/`）は**反映なし**（利用者承認）。移行前後で振る舞いが同じで、受け入れた差分 2 件はテーブル・ルーム参加の仕様に影響しないため。恒久テストと固定データは Feature の外にある。PR の説明には反映なしの理由と受け入れた差分 2 件を記載する。
- [x] T026 T025 の後、アーカイブを含む最終差分に対して Claude が `./harness/verify.sh` の成功を確認し、別セッションのレビューを受ける。`AGENTS.md` に従い、永続仕様の矛盾・反映漏れ・旧記述の残り、Flyway SQL の差分とドメインの import を確認する。`V*.sql` の差分は最終コミットと A の SHA で再確認する（`git diff <A の SHA>..HEAD -- mapoker-backend/src/main/resources/db/migration` が空）。検証・レビュー結果を利用者に報告し、利用者が PR をマージする。
  - **記録（2026-12-10、T026 完了）**: アーカイブを含む差分で `./harness/verify.sh` は成功。`./mvnw -B clean verify` は 283 件成功、失敗 0、スキップ 0（85% ルール未達は移行前から）。`V*.sql` は `f518543` から差分なし。ドメインの import は Java 標準ライブラリ、ドメイン内、Jackson の注釈のみ。別セッションの Codex レビューの指摘 1 件（`local` の匿名 STOMP CONNECT の回帰テスト不足）を `LocalStompCompatibilityTest` の追加で解消し、再レビューの指摘はなし。利用者への報告後、利用者が PR #117 をマージする。

## 依存関係と実装戦略

A（T005 のコミット） → T019（憲章改定） → B（基盤） → C（契約と DB 互換性） → D（例外削除と文書） → E（最終確認）。T019 以外の D のタスクは C の後に行う。[P] は記載した前提の完了後に、同じファイルを変更せず並行できる作業を示す。

| ストーリー | 独立した判定 | 並行実行の例 |
|---|---|---|
| US1（P1） | 対象 2 件が例外ファイルに存在せず、バックエンドのイメージ検査が成功する | C の後、T016・T020・T021 を並行し、T017 → T018 と進む（T019 は B の前に完了済み） |
| US2（P1） | HTTP・認証・STOMP の特性化テストがアサーション無改変で成功し、主要フローが移行前と一致する | A では T001〜T003、B では T008・T009 を並行する |
| US3（P2） | 固定 5 件の判断理由、解決版、検査での再発有無を確認できる | POM の T006 → T007 は直列とし、確定後に T008・T009 へ進む |
| US4（P2） | 実 DB での双方向の読み出し、本番相当での起動、品質ゲートが成功する | C では T011・T012 を並行でき、E では T023 を T022 と並行できる |

最初の成果は 3.5.16 の特性化テストが通ったコミットとする。移行の最小受け入れ単位は A〜E の全体とし、検査の成功と互換性の両方を確認してからマージする。

## Phase 6: Convergence

- [X] T029 `docs/designs/SECURITY.md` の移行記録に、T017 で成功したバックエンド実行イメージの検査結果（全 Severity の件数・内訳と残る指摘の評価）を CI の記録に基づいて追記する。T018 / FR-004（partial）
- [X] T030 `docs/designs/SECURITY.md` の Google 認証の記録を T022 の実トークン確認結果に更新し、モックで固定した検証境界と第三者ライブラリが担う範囲を明記する。T021 / T027（partial）
- [X] T031 `docs/designs/SECURITY.md` に残る対象 2 件の悪用条件の記述を除き、公開 CVE ID・評価・例外の経緯・解消結果を記録する。FR-013（contradicts）
- [X] T032 `要件定義書.md` の決定記録を、作業中の Feature パスに依存しない記述に直し、合意日と採用技術を保持する。T020 / AGENTS.md の仕様ライフサイクル（partial）
