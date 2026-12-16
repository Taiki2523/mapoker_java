# フロントエンドの配信

## 概要
フロントエンドの静的ファイルと応答ヘッダーの扱い。

## 振る舞い
- フォントはフロントエンドと同じオリジンから配信し、`data:` URL には埋め込まない。
- 応答には `Strict-Transport-Security: max-age=86400` を付ける。HTTPS で受け取ったブラウザは、24時間は同じホストへ HTTPS で接続する。サブドメインと preload は対象にしない。
- 応答には `Content-Security-Policy` を付ける。ポリシーで許可されていない読み込みや接続はブラウザがブロックする。レポートの送信先は持たない。
- 外部の読み込み元は、Google ログインに使う `https://accounts.google.com/gsi/` 配下のリソースと、プロフィール画像の配信元 `https://lh3.googleusercontent.com` に限る。

## 契約（API・データ形式）
ヘッダーの値は `mapoker-frontend/security-headers.conf` に定義する。

## 運用と検証
ポリシーによりブロックされた読み込みや接続はブラウザのコンソールで確認する。
