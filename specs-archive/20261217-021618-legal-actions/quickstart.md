# Quickstart: 合法手の確認

## 自動テスト

```bash
cd mapoker-backend && ./mvnw verify
cd ../mapoker-frontend && npm test && npm run build && npm run lint
cd .. && ./harness/verify.sh
```

## curl

`SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run` で起動し、`docs/designs/API.md` の手順でゲームを作ってハンドを開始する。以降は `GET /v1/games/{id}` の `current_player` と `legal_actions` だけを使って送る（形は [contracts](contracts/legal-actions.md)）。

- 1 ハンドが `finished` になり、`legal_actions` が `null` になる。
- `raise.min - 1` と `raise.max + 1` は HTTP 400 で、状態が変わらない。

## ブラウザ

- BB がレイズを受けた手番で、全額のプリセットが「既投入額＋残り」になり、送ると残りが 0 になる。
- チェックできる手番で、フォールドが押せない。
- レイズできない手番で、額の選択とレイズが使えない。
- オフライン卓でも同じになる。
