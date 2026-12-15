# 現在の仕様

このディレクトリは、現在の振る舞いの正本です。作業中の変更は `specs/`、終了した変更の記録は `specs-archive/` にあります。

## 領域の一覧

文書欄には、このディレクトリ内の Markdown のファイル名か相対リンクを記載します。

| 文書 | 扱う範囲 |
|---|---|
| [table-play.md](table-play.md) | テーブルでのプレイ中の操作と通知 |
| [table-membership.md](table-membership.md) | テーブルとルームの参加、再バイイン、退席 |
| [http-errors.md](http-errors.md) | HTTP API 共通のエラー応答と整数項目の入力 |
| [frontend-delivery.md](frontend-delivery.md) | フロントエンドの静的ファイルと応答ヘッダー |

## 書き方

- 領域は利用者から見た能力や、契約の境界で分ける。Feature ごとには作らない。
- 現在形で書き、変更の経緯は書かない。
- 節は次のとおりとし、該当がない節は省く。「由来」には反映した Feature のディレクトリ名を、リンクではなく文字列で列挙する。

```markdown
# <領域名>

## 概要
## 振る舞い
## 契約（API・データ形式）
## 運用と検証
## 由来
```
