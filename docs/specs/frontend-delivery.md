# フロントエンドの配信

## 概要
フロントエンドの静的ファイルと応答ヘッダーの扱い。

## 振る舞い
- フォントはフロントエンドと同じオリジンから配信し、`data:` URL には埋め込まない。
- 応答には `Strict-Transport-Security: max-age=86400` を付ける。HTTPS で受け取ったブラウザは、24時間は同じホストへ HTTPS で接続する。サブドメインと preload は対象にしない。
- 応答には `Content-Security-Policy-Report-Only` を付ける。違反はブロックせず、レポートの送信先は持たない。
- 外部の読み込み元として許可するのは Google ログインだけとする。

## 契約（API・データ形式）
ヘッダーの値は `mapoker-frontend/security-headers.conf` に定義する。

## 運用と検証
ポリシーの違反はブラウザのコンソールで確認する。
