# Quickstart: current_hand の確認

## 前提

- `mapoker-backend/` で `SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`
- 2 人のゲームを作成し、ハンドを開始する（手順は `docs/designs/API.md`）

## 1. 自動テスト

```bash
cd mapoker-backend && ./mvnw spotless:apply && ./mvnw verify
cd ../mapoker-frontend && npm run lint && npm run build
cd .. && ./harness/verify.sh
```

期待: すべて成功し、カバレッジ 85% 以上。

## 2. curl で確認

1. プリフロップで `GET /v1/games/{id}?viewer_index=0` を取得する。`players[0].current_hand` に `kind` と `ranks` があり、`players[1].current_hand` は `null`。
2. フロップ、ターン、リバーで同じ取得を行う。`rank` と `kickers` が返り、`viewer_index` を省略すると `null`。
3. 本人がフォールドした後、ショーダウン後は `null`。

## 3. 画面で確認

1. 2 つのブラウザで同じ卓に入り、ハンドを開始する。
2. 各自の画面に、自分の手だけが出る（プリフロップは「AKスーテッド」など、フロップ以降は役名）。
3. ストリートが進むと、再読み込みなしで表示が更新される。
4. フォールド後は表示が消える。
5. `mapoker-frontend/src/handEval.ts` が存在しない。
