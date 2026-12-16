# Quickstart: ショーダウンの自動解決の確認

## 1. 自動テスト

```bash
cd mapoker-backend && ./mvnw verify   # JaCoCo の閾値は既知の既存失敗（78.65%）。テストの失敗がないことを確認する
cd ../mapoker-frontend && npm run lint && npm test && npm run build
cd .. && ./harness/verify.sh
```

## 2. curl で確認（`SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`）

1. 2 人のゲームを作成し、ハンドを開始する。
2. チェックまたはコールでリバーまで進め、最後のアクションを送る。応答の `status` が `finished` で、`last_showdown` が入り、スタックの合計が変わらない。
3. 同じゲームに `POST /showdown` を 2 回送る。どちらも同じ `last_showdown` を返し、スタックは変わらない。
4. アクション履歴に SHOWDOWN と PAYOUT が 1 回分だけある。

## 3. 画面で確認

1. 2 つのブラウザで同じ卓に入り、リバーまで進める。
2. 最後のアクション後、カード公開が終わるまでスタックとポットと勝者の表示が直前のまま。終わった後に結果が現れる。
3. オールインで盤面が出揃う場合も同じ。
4. 再読み込みすると、結果がすぐに表示される。
5. オフライン卓は従来どおり手動宣言になる。

## 4. デプロイ時の確認（PR に書く）

- デプロイ前: `status = 'showdown'` で止まっているオンラインのゲームの有無を確認する。
- デプロイ後: 残っていれば、`POST /v1/games/{id}/showdown` で解決する。
