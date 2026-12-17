---
name: parallel-issues
description: 複数の Issue や修正をサブエージェントで並行して進める。ルートのエージェントは管理だけを行い、実装はタスクごとのサブエージェントに任せる場合に使う。
---

このリポジトリでの実行手順を定める。実行モード（DIRECT / BATCH / FEATURE / STRICT）の選び方と委任の一般原則は `project-orchestrator` に、分担・Git・Issue・検証の規則は `CLAUDE.md` と `AGENTS.md` に従う。脆弱性の対応はこの流れを使わず、`vulnerability-response` に従う（temporary private fork など）。

## 1. 役割

- ルートは管理だけを行い、実装しない。タスク（Issue または修正）ごとにサブエージェントを1つ割り当てる。
- 実装、テスト、レビュー指摘の修正は、そのタスクを担当するサブエージェントが行う。追加の修正は新しいエージェントを立てず、同じ担当に `SendMessage` で送る。
- Spec Kit の対象になる Feature は `CLAUDE.md` の分担に従う。tasks・analyze・implement は Codex に任せてよい。
- 長い処理はバックグラウンドで実行し、ポーリングせず完了の通知を待つ。

## 2. 準備（ルート）

- 各タスクに Issue があることを確認する。マイルストーンは `AGENTS.md` に従う（利用者が版を決めないとした Issue は付けなくてよい）。作業中に見つかった不具合を利用者が直すと決めたら、Issue を作る。
- `origin/develop` から worktree とブランチを作る（`../<repo>-wt-<name>`、ブランチ名は `AGENTS.md` の type/topic）。
- フロントエンドの検証が必要なら、worktree の `mapoker-frontend` で `npm ci` を実行する（npm のキャッシュは共有される）。`node_modules` を他の worktree とハードリンクで共有しない。
- Issues ボードで Issue のステータスを In progress にする。

## 3. サブエージェントへの依頼

依頼に書くこと:

- worktree のパス、ブランチ、Issue
- 決まった振る舞い（利用者の決定は原文を引用する）
- 失敗するテストを先に書くこと
- 更新する `docs/specs/` などの文書
- 実行するテストコマンド（静かなモード）
- 触らない範囲（他のタスクの領域、ファイル全体を整形するツール）
- 状態を変える Git コマンドの禁止（stash は worktree 間で共有される）
- 報告の形式: 質問を先頭に置き、変更ファイル、検証結果、残課題を短く

## 4. 質問と副次的な発見

- 決定済みの方針や仕様で答えられる質問は、ルートが答える。
- 製品・仕様の判断が必要な質問や、サブエージェントが利用者の決定を広げようとする場合は、利用者に確認する。
- ツールの不足、別の不具合、古い文書などはタスクの範囲で直さず、Issue の候補として利用者に報告する。

## 5. 統合（ルート、タスクごと）

1. `git status --short` と `git diff --stat` で差分の概要を確認する（差分全体は読まない）。
2. `AGENTS.md` の件名規則でコミットする。
3. `git fetch origin` の後に `origin/develop` をマージし、マージコミットの件名を `chore: origin/develop を取り込む` に直す（`harness/git-policy.py` の要求）。
4. `./harness/verify.sh` を実行する。
5. 別セッションでレビューする: `codex exec review --base origin/develop -c 'sandbox_mode="read-only"'`。指摘は担当のサブエージェントに返し、修正を受けたら 1 に戻る（コミットと `./harness/verify.sh` は毎回行う）。再レビューの条件は `CLAUDE.md` に従う（P0・P1 があった場合だけ）。ただし Spec Kit の Feature では、永続仕様の反映とアーカイブを含む最終差分のレビューを必ず行う（`AGENTS.md` の「仕様のライフサイクル」）。
6. remote とブランチを明示して push し、`--base develop` で PR を作る（既定ブランチは main）。本文には Closes / Refs、永続仕様、検証、Codex レビューの要約を書き、Issue にマイルストーンがあれば同じものを付ける。既存の PR がある場合は、新しく作らずコメントする。リリース PR（develop → main）はこのスキルの対象外とする。

## 6. マージの順序と後片付け

- 複数の PR のマージを利用者に依頼する前に、`git merge-tree --write-tree --name-only` で組ごとの競合を確かめ、順序を提案する。マージ後、`git fetch origin` で `origin/develop` を更新してから、残りのブランチの競合を解消する。
- マージ後、develop の CI の成功を確認し、そのタスクの worktree とブランチを削除する。メモリや進捗の記録を更新する。
