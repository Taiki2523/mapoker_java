# Contract: ショーダウンの自動解決

## POST /v1/games/{id}/actions（オンライン卓）

最後のアクションの応答は `status: "finished"` で、`last_showdown`（勝者、最強ハンド、配当）と配当後のスタックを含む。応答と同じ内容が WebSocket `/topic/tables/{id}/game` で 1 回配信される。`status: "showdown"` は返らない。

## POST /v1/games/{id}/showdown

| 状態 | 結果 |
|---|---|
| オンライン、`showdown` | 解決して `finished` にし、結果を返す（従来どおり） |
| オンライン、`finished`（`last_showdown` あり） | 何も変更せず、確定済みの結果を返す（冪等） |
| オンライン、`in_progress` | 従来どおりのエラー |
| オフライン | 従来どおり（手動宣言の結果を渡す） |

## 互換性

追加・変更は `status` の遷移のみ。レスポンスの形は変わらない。
