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
./mvnw verify                            # 単体＋統合。テストは全件成功。JaCoCo は移行前の実測値 0.773 を下回らない（85% の判定は既存の未達のため verify 自体は失敗する。target/site/jacoco/jacoco.csv の命令カバレッジで比較する）
```

期待: すべて成功。特性化テスト（contracts/compatibility.md）が、**アサーションを変えずに**成功（テスト基盤のインフラ調整は記録のうえ許容）。

## 3. 既存データと Flyway

統合テスト（Testcontainers）で、既存の `V*.sql` を適用済みの DB に、Jackson 2 が書いた固定の JSON を入れて読み出す。期待: checksum エラーなし、読み出しが成功し、書き出しが同一表記。

### 3b. 版をまたぐ同一 DB の検証（FR-008、SC-006）

1. 移行前（A のコミット）のコードで DB を初期化し、ゲーム状態と履歴を書く。
2. 同じ DB に対して移行後のコードを起動し、Flyway 履歴（checksum エラーなし）と読み書きを確認する。
3. 移行後に書いたデータを、A のコミットのコードで再読み込みする（ロールバックの確認）。
4. 完了条件: 比較元を明示して `V*.sql` に差分がないこと。検証中（T015）は `git diff <T005 で記録した A のコミット SHA> -- mapoker-backend/src/main/resources/db/migration`（作業ツリーとの比較で未コミットを含む）と `git status --short -- mapoker-backend/src/main/resources/db/migration`（未追跡ファイル）が空であること。最終確認（T026）は `git diff <A の SHA>..HEAD -- mapoker-backend/src/main/resources/db/migration` が空であること。PR 全体の差分も確認する場合は、`develop` の現在の先頭ではなく、PR のマージベース（`git merge-base origin/develop HEAD`）を比較元にする（`develop` 側で SQL が変わっていても誤検出しないため）。Postgres 系のテストが**スキップされていない**（Surefire のレポートで skipped=0。Docker が使えない場合は未実施として報告する）。

## 4. 本番相当の起動

`docker-compose.yaml` は `POSTGRES_PASSWORD` が必須（未設定だとビルドも起動も失敗する）。検証用の環境ファイルは**コミットしない一時ファイル**として作り、値は検証用の使い捨てにする（リポジトリの `.gitignore` 対象の場所か、リポジトリ外に置く）。

```bash
ENVF=$(mktemp)            # リポジトリ外の一時ファイル
printf 'POSTGRES_PASSWORD=%s\nDB_DATA_LOCATION=%s\nUPLOADS_LOCATION=%s\n' "$(openssl rand -hex 16)" "$(mktemp -d)" "$(mktemp -d)" > "$ENVF"
docker compose --env-file "$ENVF" build backend db
docker compose --env-file "$ENVF" up -d db backend    # 既定は postgresql,production プロファイル
docker compose --env-file "$ENVF" ps                  # backend が healthy になるまで待つ
# ホスト公開ポートは docker-compose.yaml の backend の ports で確認する（127.0.0.1 限定）
curl -fsS http://127.0.0.1:<port>/actuator/health
curl -fsS -c cookies.txt http://127.0.0.1:<port>/v1/auth/csrf | jq .
docker compose --env-file "$ENVF" down && rm -f "$ENVF"   # 後始末（自分が起動したものだけ）
```

期待: health が UP、CSRF トークンが取得できる。

## 4b. 移行前後のスモーク比較（T022、SC-005）

同じシナリオを、A のコミット（移行前）と移行後のコードで、同じ手順で実行して観測結果を比べる。

| シナリオ | 観測する結果 | 比較の方法 |
|---|---|---|
| ゲーム作成 → ハンド開始 → アクション → ショーダウン → 終了 | 各応答のステータスコードと JSON の項目名・型、`status`、`current_player`、ショーダウン時のホールカードの公開範囲 | `jq -S 'keys'` と値の型で正規化して差分を取る |
| ルーム参加・退席・再バイイン | 同上、席の状態 | 同上 |
| ログイン → CSRF 取得 → 変更リクエスト → ログアウト（local ではなく production 相当のプロファイル） | ステータスコード、Cookie 属性、トークンなしの拒否 | 同上 |
| STOMP 購読・更新（CONNECT、指定購読先、権限外の拒否） | 受信メッセージの項目名・型 | 同上 |

- 記録先: 作業記録（PR の説明に要約）。差分が 0 件であること、差分があれば項目と理由を書く。
- 実施できない項目（Docker 不可、Google 認証の実トークンなど）は、未実施として理由を書き、合格としない。

## 5. セキュリティ検査（例外なし）

1. `.trivyignore.yaml` から CVE-2026-47884 と CVE-2026-47890 を削除する。
2. CI の Security ワークフロー（container-scan (backend)）を実行する（PR で自動実行）。
3. 期待: 成功。CI の失敗判定は High 以上に限られるため、**全 Severity のレポート（`security-backend`）**を取得し、CVE-2026-47884、CVE-2026-47890、および過去に解消済みの指摘（SECURITY.md の記録）が ID で出ていないことを照合する。ビルド済み実行イメージ内の `spring-webmvc` の実際の版も記録する。別の指摘が出たら内容を記録して分類する。

## 6. 文書

- `docs/designs/SECURITY.md` が現状（例外なし、検査結果、版）と一致している。
- 憲章と `要件定義書.md` の技術記述が 4.x になっている。
