import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fetchGame } from '../api'
import type { GameState } from '../types'
import { subscribeGame, subscribeHoleCards } from '../ws'
import type { HoleCardsPayload } from '../ws'
import { useGameConnection } from './useGameConnection'

vi.mock('react', () => ({
  useState: (initial: unknown) => [typeof initial === 'function' ? initial() : initial, vi.fn()],
  useRef: (current: unknown) => ({ current }),
  useEffect: (effect: () => void) => effect(),
}))

vi.mock('../api', () => ({
  fetchGame: vi.fn(),
  fetchMembers: vi.fn().mockResolvedValue({ members: [] }),
}))

vi.mock('../ws', () => ({
  createStompClient: () => ({
    onConnect: () => {},
    activate() { this.onConnect() },
    deactivate: vi.fn(),
  }),
  subscribeGame: vi.fn(),
  subscribeHoleCards: vi.fn(),
  subscribeMembers: vi.fn(),
}))

function deferredGame() {
  let resolve!: (game: GameState) => void
  const promise = new Promise<GameState>((complete) => { resolve = complete })
  return { promise, resolve }
}

function connect(gameId: string, initialGame: GameState | null = null) {
  let game = initialGame
  const acceptGame = vi.fn((next: GameState, merge?: (previous: GameState | null) => GameState) => {
    if (next.id !== gameId) return false
    game = merge ? merge(game) : next
    return true
  })
  // React のフックをモックし、接続と通知を DOM なしで検証する。
  // eslint-disable-next-line react-hooks/rules-of-hooks
  const connection = useGameConnection(gameId, {
    mySeat: 0,
    mySeatIndex: 0,
    setMySeatIndex: vi.fn(),
    isSpectator: false,
    setGame: (update) => { game = typeof update === 'function' ? update(game) : update },
    acceptGame,
    resetActionObservation: vi.fn(),
    setShowdown: vi.fn(),
    setRoster: vi.fn(),
    cardRevealEndsAtRef: { current: 0 },
    streetRevealedAtRef: { current: 0 },
  })
  return { ...connection, acceptGame, getGame: () => game }
}

describe('useGameConnection', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(fetchGame).mockReset().mockResolvedValue({ id: 'B' } as GameState)
  })

  it('別卓の取得を後から始めても表示中の卓の取得結果を受理する', async () => {
    const connection = connect('B')
    const pending = deferredGame()
    const tableB = { id: 'B', street: 'flop' } as GameState
    vi.mocked(fetchGame).mockReturnValueOnce(pending.promise)
    const refreshB = connection.refreshGame()
    vi.mocked(fetchGame).mockResolvedValueOnce({ id: 'A' } as GameState)
    await connection.refreshGame('A')

    pending.resolve(tableB)
    await refreshB

    expect(connection.getGame()).toBe(tableB)
  })

  it('取得と全員向け配信の合法手を受理し、本人宛手札通知後も保持する', async () => {
    const connection = connect('B')
    const snapshot = {
      id: 'B',
      players: [{ hole: ['??', '??'], current_hand: null }],
      legal_actions: { fold: true, call: { amount: 5 } },
    } as GameState
    vi.mocked(fetchGame).mockResolvedValueOnce(snapshot)
    await connection.refreshGame()
    expect(connection.getGame()?.legal_actions).toEqual(snapshot.legal_actions)

    const nextGame = { ...snapshot, legal_actions: { check: true, raise: { min: 20, max: 100 } } } as GameState
    vi.mocked(subscribeGame).mock.calls[0][2]({ game: nextGame, streetRevealedAt: null })
    expect(connection.getGame()?.legal_actions).toEqual(nextGame.legal_actions)

    vi.mocked(subscribeHoleCards).mock.calls[0][1]({
      tableId: 'B', seatIndex: 0, hole: ['As', 'Ah'],
    })
    expect(connection.getGame()?.players[0].hole).toEqual(['As', 'Ah'])
    expect(connection.getGame()?.legal_actions).toEqual(nextGame.legal_actions)
  })

  it('本人宛通知後に古い取得結果を捨て、取り直した結果を受理する', async () => {
    const connection = connect('B', {
      id: 'B',
      players: [{ hole: ['??', '??'], current_hand: null }],
    } as GameState)
    const stale = deferredGame()
    const retry = deferredGame()
    vi.mocked(fetchGame).mockReturnValueOnce(stale.promise).mockReturnValueOnce(retry.promise)
    const refresh = connection.refreshGame()
    const onHoleCards = vi.mocked(subscribeHoleCards).mock.calls[0][1]
    const payload: HoleCardsPayload = {
      tableId: 'B',
      seatIndex: 0,
      hole: ['As', 'Ah'],
      current_hand: { kind: 'pocket_pair', ranks: ['A', 'A'] },
    }
    onHoleCards(payload)
    const staleGame = {
      id: 'B',
      players: [{ hole: ['??', '??'], current_hand: null }],
    } as GameState
    stale.resolve(staleGame)

    await vi.waitFor(() => expect(fetchGame).toHaveBeenCalledTimes(3))
    expect(connection.getGame()?.players[0]).toMatchObject({
      hole: payload.hole,
      current_hand: payload.current_hand,
    })
    expect(connection.acceptGame).not.toHaveBeenCalledWith(staleGame)

    const freshGame = { ...staleGame, players: connection.getGame()!.players }
    retry.resolve(freshGame)
    await refresh
    expect(connection.getGame()).toBe(freshGame)
  })
})
