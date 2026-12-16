# Quickstart: last_action の確認

## 1. 自動テスト

```bash
cd mapoker-backend && ./mvnw verify   # JaCoCo の閾値は既知の既存失敗。テスト失敗がないことを確認する
cd ../mapoker-frontend && npm run lint && npm test && npm run build
cd .. && ./harness/verify.sh
```

## 2. curl で確認（`SPRING_PROFILES_ACTIVE=local`、テーブル経由）

1. 2 人のテーブルを作って着席し、ハンドを開始する。直後の取得で `last_action` は `null`。
2. コール、チェック、ベット、レイズ、フォールド、オールインを送る。各応答と取得で、`last_action` が行動した座席、種別、実際の金額を示す。
3. ストリートが進むコールの直後に、`amount` が実際に出した額である。
4. 次のハンドを開始した直後の取得で `last_action` は `null` に戻る。

## 3. 画面で確認

1. 2 つのブラウザで同じ卓に入り、行動する。相手の行動の座席に吹き出しが出る。
2. 再読み込みの直後は、吹き出しが出ない。
3. 同じ状態が再取得されても、吹き出しは重複しない。

## 4. マイグレーション

- 起動時に Flyway が `last_action` 列を追加する（既存のデータは影響を受けない）。
