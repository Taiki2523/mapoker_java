# Research: 手番通知サウンド

## R1: 音源の方式
- **Decision**: Web Audio API（`AudioContext` + `OscillatorNode` + `GainNode`）で約 0.3 秒の 2 音を合成する。
- **Rationale**: 音源ファイル・ライセンス確認・ネットワーク取得が不要。音量は `GainNode` で制御でき、`HTMLAudioElement.play()` の Promise 拒否も扱わずに済む。
- **Alternatives**: (a) `public/sounds/*.mp3` + `Audio.play()`（`docs/features/turn-sound.md` の案）: 音源の調達とライセンスが必要、nginx のキャッシュ設定も絡む。(b) `<audio>` 要素を DOM に置く: 状態管理が増える。

## R2: 自動再生制限
- **Decision**: トグルを ON にするクリックで `AudioContext` を生成し `resume()`。再訪時は最初の `pointerdown` で `resume()`。`state !== 'running'` の間は再生を試みず無視する。
- **Rationale**: Chrome / Safari はユーザー操作前の `AudioContext` を suspended にする。操作起点で resume すれば以後は手番イベントから再生できる。
- **Alternatives**: 初回に無音を再生して解除する手法は iOS で不安定。

## R3: 「手番が変わった」の検出
- **Decision**: `isMyTurn`（既存）と `game.status === 'in_progress'`、`!isSpectator` から `active = isMyTurn && inProgress && !spectator` を作り、`prev=false → now=true` の立ち上がりで鳴らす。初回観測は記録のみ。
- **Rationale**: ポーリング・WebSocket のどちらの更新でも同じ `game` state を通るため、一箇所の `useEffect` で済む。同じ手番中の再取得では `prev` が true のまま変わらず重複しない（SC-002）。
- **注意**: 自分 → 自分の連続（別ハンドへの移行）は、間に `isMyTurn=false` または `status !== in_progress` を挟むので検出できる。挟まないケース（相手全員フォールドで即次ストリート等）はそもそも手番が変わっておらず、鳴らさなくてよい（spec Edge Cases）。

## R4: テスト方針
- **Decision**: 判定を `shouldPlayTurnSound({initialized, prevActive, active, enabled})` と `isTurnSoundActive({isMyTurn, status, isSpectator})` の純関数にし、Vitest で表形式のケースを網羅する。`playTurnSound` は `AudioContext` をスタブして「suspended では呼ばれない」「例外を投げない」を確認する。
- **Rationale**: ブラウザの音声出力そのものは自動検証できないため、副作用のない部分に検証を集める。実音は quickstart の手動確認。

## R5: 設定の保存
- **Decision**: `localStorage['mapoker_turn_sound'] = {"enabled":false,"volume":0.5}`。読み込み失敗・不正値は既定値に戻す。
- **Rationale**: 既存の `mapoker_stack_mode` と同じ流儀。サーバー保存は不要で API 変更も避けられる。
