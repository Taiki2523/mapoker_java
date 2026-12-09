# Quickstart: 移行の検証手順

前提: JDK 21、`mapoker-backend/` で `./mvnw` が使える。統合テストと `postgresql` プロファイルは Docker が必要（ユニットテストは不要）。

## 1. 依存の確認

```bash
cd mapoker-backend
./mvnw -B dependency:tree | grep -E "spring-(webmvc|security-web|core):|tomcat-embed-core|jackson-(databind|core):|tools.jackson|guava|postgresql|flyway-core"
```

期待: `spring-webmvc` が 7.0.9 以上（4.1.3 なら 7.0.11）、`tools.jackson` 系が 3.1.x、`guava` が 33.7.2-jre 以上、`tomcat-embed-core` が 11.0.x。旧版 `spring-webmvc:6.2.x` が残っていないこと。

## 2. 品質ゲート

```bash
./harness/verify.sh                      # リポジトリ直下。必須チェックが全て成功
cd mapoker-backend
./mvnw spotless:check
./mvnw verify                            # 単体＋統合。JaCoCo 85% 以上
```

期待: すべて成功。特性化テスト（contracts/compatibility.md）が、**アサーションを変えずに**成功（テスト基盤のインフラ調整は記録のうえ許容）。

## 3. 既存データと Flyway

統合テスト（Testcontainers）で、既存の `V*.sql` を適用済みの DB に、Jackson 2 が書いた固定の JSON を入れて読み出す。期待: checksum エラーなし、読み出しが成功し、書き出しが同一表記。

### 3b. 版をまたぐ同一 DB の検証（FR-008、SC-006）

1. 移行前（A のコミット）のコードで DB を初期化し、ゲーム状態と履歴を書く。
2. 同じ DB に対して移行後のコードを起動し、Flyway 履歴（checksum エラーなし）と読み書きを確認する。
3. 移行後に書いたデータを、A のコミットのコードで再読み込みする（ロールバックの確認）。
4. 完了条件: 比較元を明示して `V*.sql` に差分がないこと。検証中（T015）は `git diff <T005 で記録した A のコミット SHA> -- mapoker-backend/src/main/resources/db/migration`（作業ツリーとの比較で未コミットを含む）と `git status --short -- mapoker-backend/src/main/resources/db/migration`（未追跡ファイル）が空であること。最終確認（T026）は `git diff <A の SHA>..HEAD -- ...`（および `origin/develop..HEAD`）が空であること。Postgres 系のテストが**スキップされていない**（Surefire のレポートで skipped=0。Docker が使えない場合は未実施として報告する）。

## 4. 本番相当の起動

```bash
docker compose build backend    # 実際のサービス名は docker-compose.yaml で確認
# postgresql / production プロファイルで起動し、次を確認
curl -fsS http://127.0.0.1:<port>/actuator/health
curl -fsS -c cookies.txt http://127.0.0.1:<port>/v1/auth/csrf | jq .
```

期待: health が UP、CSRF トークンが取得できる。

## 5. セキュリティ検査（例外なし）

1. `.trivyignore.yaml` から CVE-2026-47884 と CVE-2026-47890 を削除する。
2. CI の Security ワークフロー（container-scan (backend)）を実行する（PR で自動実行）。
3. 期待: 成功。CI の失敗判定は High 以上に限られるため、**全 Severity のレポート（`security-backend`）**を取得し、CVE-2026-47884、CVE-2026-47890、および過去に解消済みの指摘（SECURITY.md の記録）が ID で出ていないことを照合する。ビルド済み実行イメージ内の `spring-webmvc` の実際の版も記録する。別の指摘が出たら内容を記録して分類する。

## 6. 文書

- `docs/designs/SECURITY.md` が現状（例外なし、検査結果、版）と一致している。
- 憲章と `要件定義書.md` の技術記述が 4.x になっている。
