import { describe, expect, it } from 'vitest'
import { applyHold, communityCount, revealEndsAt, shouldHoldResult } from './revealHold'
import type { GameState } from './types'

function game(over: Partial<GameState> = {}): GameState {
  return {
    id: 'g1',
    status: 'in_progress',
    street: 'river',
    pot_total: 40,
    players: [
      { id: 'a', stack: 480, contributed: 20, folded: false, all_in: false },
      { id: 'b', stack: 480, contributed: 20, folded: false, all_in: false },
    ],
    community: ['2S', '3S', '4S', '5S', '9H'],
    ...over,
  } as GameState
}

const finished = (over: Partial<GameState> = {}) =>
  game({
    status: 'finished',
    pot_total: 0,
    players: [
      { id: 'a', stack: 1000, contributed: 0, folded: false, all_in: false },
      { id: 'b', stack: 0, contributed: 0, folded: false, all_in: false },
    ],
    last_showdown: { winners: [0], best_hand: { rank: 'Flush', kickers: ['A'] }, payouts: [1000, 0] },
    ...over,
  })

describe('revealEndsAt', () => {
  it('増えていなければ null', () => {
    expect(revealEndsAt(3, 3, 1000)).toBeNull()
    expect(revealEndsAt(5, 4, 1000)).toBeNull()
  })
  it('フロップ（0→3）は 1 ストリート分', () => {
    expect(revealEndsAt(0, 3, 1000)).toBe(1000 + 1500 + 1600)
  })
  it('オールインのランアウト（0→5）は 3 ストリート分', () => {
    expect(revealEndsAt(0, 5, 1000)).toBe(1000 + 4500 + 1600)
  })
  it('ターン（3→4）は 1 ストリート分', () => {
    expect(revealEndsAt(3, 4, 0)).toBe(1500 + 1600)
  })
})

describe('communityCount', () => {
  it('プレースホルダーを数えない', () => {
    expect(communityCount(['2S', '--', '--'])).toBe(1)
    expect(communityCount(undefined)).toBe(0)
  })
})

describe('shouldHoldResult', () => {
  const now = 10_000
  it('進行中 → 実ショーダウンで、公開が終わっていなければ保持する', () => {
    expect(shouldHoldResult(game(), finished(), now + 1, now)).toBe(true)
  })
  it('公開がすでに終わっていれば保持しない', () => {
    expect(shouldHoldResult(game(), finished(), now, now)).toBe(false)
    expect(shouldHoldResult(game(), finished(), 0, now)).toBe(false)
  })
  it('フォールド勝ち（best_hand なし）は保持しない', () => {
    const foldWin = finished({ last_showdown: { winners: [0], best_hand: null, payouts: [40, 0] } })
    expect(shouldHoldResult(game(), foldWin, now + 1, now)).toBe(false)
  })
  it('再読み込み（表示中の状態がない）や、すでに結果を表示している場合は保持しない', () => {
    expect(shouldHoldResult(null, finished(), now + 1, now)).toBe(false)
    expect(shouldHoldResult(finished(), finished(), now + 1, now)).toBe(false)
  })
  it('別のハンド（別ゲーム）は保持しない', () => {
    expect(shouldHoldResult(game({ id: 'other' }), finished(), now + 1, now)).toBe(false)
  })
})

describe('applyHold', () => {
  it('スタック・ポット・拠出額は直前の表示のまま、盤面は最新、結果は隠す', () => {
    const held = applyHold(game(), finished())
    expect(held.status).toBe('showdown')
    expect(held.result_held).toBe(true)
    expect(held.last_showdown).toBeUndefined()
    expect(held.pot_total).toBe(40)
    expect(held.players.map((p) => p.stack)).toEqual([480, 480])
    expect(held.players.map((p) => p.contributed)).toEqual([20, 20])
    expect(held.community).toEqual(finished().community)
  })
})
