# HTTP API のエラー応答

## 概要

HTTP API 全体に共通する、エラー応答と整数項目の入力の規則。

## 振る舞い

- Spring MVC が判定するクライアントの誤りは、500 ではなく該当する 4xx を返す。`Allow`、`Accept` などの標準の応答ヘッダーは保つ。
- リクエスト本文の整数項目に小数を指定すると拒否する。

## 契約（API・データ形式）

エラー応答は `error.code` と `error.message` を持つ。

| 状況 | HTTP | `error.code` |
|---|---|---|
| 存在しないルート | 404 | `not_found` |
| 未対応のメソッド | 405 | `method_not_allowed` |
| 満たせない `Accept` | 406 | `not_acceptable` |
| 未対応の Content-Type | 415 | `unsupported_media_type` |
| クエリの型違い、必須パラメーターの欠落、本文の整数項目の小数 | 400 | `invalid_request` |

## 運用と検証

`local` プロファイルの `TableControllerIntegrationTest` で検証する。

## 由来

- `fix/backend-small-issues`
