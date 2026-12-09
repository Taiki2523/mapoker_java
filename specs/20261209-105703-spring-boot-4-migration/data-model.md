# Data Model: Spring Boot 4 系への移行

アプリのデータモデル（DB スキーマ、API の項目）は**変更しない**。以下は、この Feature が扱う管理対象。

## 依存の固定（`pom.xml`）

※ 「移行後」の列は **Boot 4.1.3 の BOM での調査結果**（research.md R4）。実施時に採用した版の BOM と実際の依存ツリーで再判定する（FR-009）。

| 対象 | 移行前 | 移行後 | 判断 |
|---|---|---|---|
| spring-boot-starter-parent | 3.5.16 | 4.1 系の実施時点の最新パッチ（2026-12-09 時点は 4.1.3）。Framework 7.0.9 以降を実測で確認 | 更新 |
| `jackson-bom.version` | 2.21.8 | 固定なし | 削除（採用版の BOM で再確認） |
| `tomcat.version` | 10.1.61 | 固定なし | 削除 |
| `postgresql.version` | 42.7.14 | 固定なし | 削除（BOM 同一） |
| `log4j2.version` | 2.25.5 | 固定なし | 削除（BOM 同一） |
| `guava.version` | 33.7.2-jre | 33.7.2-jre | 維持 |

状態遷移: 「固定あり」→「削除（BOM が同等以上）」または「維持（BOM が管理しない／古い）」。判断と理由は research.md R4 に記録し、`pom.xml` の残す固定にはコメントで理由を書く。

## セキュリティ例外（`.trivyignore.yaml`）

| ID | 対象パス（移行前） | 移行後 |
|---|---|---|
| CVE-2026-47884 | `spring-webmvc-6.2.19.jar` | 削除 |
| CVE-2026-47890 | `spring-webmvc-6.2.19.jar` | 削除 |

新たな指摘が出た場合は、ID・根拠・承認者・再評価期限を持つ項目として別途扱う（利用者の承認が必要）。

## JSON 列（既存データ）

DB の列定義は変えない。読み書きするライブラリが Jackson 2 → Jackson 3 になる。

| 列 | 内容（Java 型） | 同一性の条件 |
|---|---|---|
| `games.deck`、`games.community` | `List<Card>`（`Card.toCode()` の表記。例 `"AS"`、`"TH"`） | 既存の文字列を読める。書き出しも同一表記。**固定データは 3.5.16 が実際に書き出した値**を使う |
| `games.acted` | `boolean[]` | 同上 |
| `players.hole` | `Card[]` | 同上 |
| `games.last_showdown` | `ShowdownResult` | 項目名と値の表記が同一 |
| `games.showdown_declarations` | `Map<String, Boolean>` | 同上 |
| `hand_history.players`、`hand_history.winners`（V5、JSONB） | ハンド履歴の参加者・勝者 | 同上 |
| `user_table_sessions.flags`（V4、JSONB） | 利用者のテーブルセッションのフラグ | 同上 |

※列名・型の正本は `docs/designs/db_schema.md` と `src/main/resources/db/migration`。上表は読み出し側のコードから拾った一覧で、実施時にコードとマイグレーションで確定する。
