# Quickstart: 手番通知サウンド

## 自動検証

```bash
cd mapoker-frontend
npm ci
npm run lint
npm test          # Vitest（turnSound.test.ts）
npm run build
```

期待: すべて終了 0。リポジトリルートで `./harness/verify.sh` も終了 0。

## 手動確認（ブラウザ 2 つ、local プロファイル）

1. `SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`（mapoker-backend）と `npm run dev`（mapoker-frontend）を起動する。
2. 2 つのブラウザで同じテーブルに着席しハンドを開始する。
3. 初回アクセスでサウンドが off であることを確認する（SC-004）。手番が移っても鳴らない。
4. 片方でサウンドを on にする。相手がアクションして手番が移った瞬間に 1 回鳴る（US1, SC-001/002）。
5. 自分の手番のまま画面を再読み込みしても鳴らない（Edge Cases）。
6. 観戦者・ハンド終了後・ショーダウン中は鳴らない（SC-003）。
7. 音量スライダーを変更すると音の大きさが変わり、再読み込み後も設定が残る（US2, US3）。

## 期待されない結果

手番が自分のままの再取得で 2 回目が鳴る、またはリロード直後に鳴る場合は不具合。
