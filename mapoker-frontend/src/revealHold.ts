import type { GameState } from './types'

/** 1 ストリート分のカード公開アニメーションの長さ */
export const CARD_REVEAL_MS_PER_STREET = 1500
/** 最後のカードを公開してから結果を出すまでの余韻 */
export const CARD_REVEAL_SETTLE_MS = 1600

const visibleCount = (community: string[] | undefined) =>
  (community ?? []).filter((c) => c && c !== '--').length

/**
 * コミュニティカードが増えたときの、公開アニメーションの終了時刻を返す。増えていなければ null。
 * base は公開の起点（サーバーが示したストリート変化の時刻、なければ現在時刻）。
 */
export function revealEndsAt(prevCount: number, currentCount: number, base: number): number | null {
  if (currentCount <= prevCount) return null
  let ms = 0
  if (prevCount < 3 && currentCount >= 3) ms += CARD_REVEAL_MS_PER_STREET
  if (prevCount < 4 && currentCount >= 4) ms += CARD_REVEAL_MS_PER_STREET
  if (prevCount < 5 && currentCount >= 5) ms += CARD_REVEAL_MS_PER_STREET
  return ms > 0 ? base + ms + CARD_REVEAL_SETTLE_MS : null
}

export const communityCount = visibleCount

/**
 * ショーダウンの結果表示を保持すべきか。
 * 進行中の表示から、実ショーダウンで確定した状態（フォールド勝ちを除く）に変わり、
 * カード公開アニメーションがまだ終わっていないときだけ保持する。
 * 再読み込み後の取得や、すでに結果を表示した後は保持しない。
 */
export function shouldHoldResult(
  displayed: GameState | null,
  next: GameState | null,
  revealEnds: number,
  now: number
): boolean {
  if (!displayed || !next) return false
  if (displayed.id !== next.id) return false
  if (displayed.status !== 'in_progress' || next.status !== 'finished') return false
  if (!next.last_showdown?.best_hand) return false
  return revealEnds > now
}

/**
 * 保持中に表示する状態。盤面・手札・手番などは最新のまま、結果に関わる値
 * （スタック、ポット、拠出額、勝者と配当）だけを直前の表示の値にする。値は計算せず、そのまま引き継ぐ。
 * 状態名は、結果が出る前の見た目（ショーダウン待ち）に合わせて showdown にする。
 */
export function applyHold(displayed: GameState, next: GameState): GameState {
  return {
    ...next,
    status: 'showdown',
    result_held: true,
    last_showdown: undefined,
    pot_total: displayed.pot_total,
    players: next.players.map((p, i) => ({
      ...p,
      stack: displayed.players[i]?.stack ?? p.stack,
      contributed: displayed.players[i]?.contributed ?? p.contributed,
    })),
  }
}
