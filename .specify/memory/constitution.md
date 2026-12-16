# mapoker Constitution

## Core Principles

### I. ゲームロジックはバックエンドにのみ置く
ゲームの進行判定・状態遷移・勝敗判定・カード評価・ホールカードの可視性制御はすべて Java 側で完結させる。フロントエンドは表示と操作の中継のみを担う。API のレスポンスだけで次の操作が分かるようにし、フロントなしでも `curl` だけでゲームを完全に実行できる状態を維持する。

### II. ドメイン層はフレームワーク非依存
`com.mapoker.domain` は Java 標準ライブラリのみに依存する。永続化は `GameRepository` ポート越しに行い、実装（in-memory / PostgreSQL）は Spring プロファイルで切り替える。ポーカールール固有の定数は `PokerConstants` に置き、環境依存の設定は `@ConfigurationProperties` で取得する。

### III. テストで守る（NON-NEGOTIABLE）
バグ修正は再現テストを先に追加する。ドメイン層のテストは Spring 非依存で書く。アクション検証・ストリート進行・ショーダウン／サイドポット配分・リポジトリのトランザクション挙動を優先して検証する。`./mvnw verify` の JaCoCo カバレッジ 85% を下回る変更は受け入れない。例外として、Issue #179 が解消するまでは命令カバレッジの最低ラインを暫定で 0.80 とする。目標は 85% のままで、テストを足しながら戻す。

### IV. DB マイグレーションは追記のみ
適用済みの Flyway `V*.sql` は編集しない。スキーマ変更・データ補正は新しい versioned migration で行う。`flyway repair` は理由を記録した例外対応に限る。

### V. 機密情報をコミットしない
個人名・メールアドレス・API キー・認証情報をリポジトリに含めない。環境依存の秘密値は `.env.local` 等で注入し、`.gitignore` で除外する。

## 技術制約

- Java 21 / Spring Boot 4.x / Spring JDBC（ORM 不使用）/ PostgreSQL / Flyway。
- コードの整形は `./mvnw spotless:apply`、検査は `./mvnw spotless:check`。FQCN の直書きは禁止し `import` を使う。
- 認証は Google ID token（infrastructure 層）。`local` プロファイル専用の分岐を本番コードに混在させない。

## 開発ワークフロー

- 機能の追加・変更は Spec Kit（specify → plan → tasks → implement → converge）で仕様化してから実装する。脆弱性の修正は `vulnerability-response` Skill の判定に従う。
- 変更後は `./harness/verify.sh` を実行し、失敗したチェックと終了コードを報告する。必須チェックの未実行は合格とみなさず、理由を添えて報告する。
- 変更は PR を経由し、利用者本人が確認してマージする。他者の承認は必須にしない。マージ前に検証の成功と、実装とは別のセッションでの AI レビューを確認する。AI レビューを実行できない場合は理由を PR に記録し、利用者がマージの可否を判断する。
- 作業ブランチは `type/topic`、コミット件名は `type(scope): summary` とする。

## Governance

本憲章は他の運用慣行に優先する。改定は `/speckit-constitution` で行い、理由と版を記録する。PR とレビューでは本憲章への適合を確認し、複雑さの追加は理由を示す。実行時の詳細な指針は `CLAUDE.md` と `AGENTS.md` を参照する。

**Version**: 1.2.0 | **Ratified**: 2026-12-08 | **Last Amended**: 2026-12-17
