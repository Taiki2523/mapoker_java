import { expect, it, vi } from 'vitest'
import { fetchGame } from '../api'
import { createLastActionObserver } from '../lastAction'
import type { GameState, LastAction } from '../types'
import { createStompClient, subscribeGame } from '../ws'
import { useGameConnection } from './useGameConnection'

vi.mock('react', () => ({
  useEffect: (effect: () => void) => effect(),
  useRef: (value: unknown) => ({ current: value }),
  useState: (value: unknown) => [typeof value === 'function' ? value() : value, vi.fn()],
}))
vi.mock('../api', () => ({
  fetchGame: vi.fn(() => new Promise(() => {})),
  fetchMembers: vi.fn(() => new Promise(() => {})),
}))
vi.mock('../ws', () => ({
  createStompClient: vi.fn(),
  subscribeGame: vi.fn(),
  subscribeHoleCards: vi.fn(),
  subscribeMembers: vi.fn(),
}))

it('keeps the HTTP action baseline on the first WebSocket connection and resets it on reconnect', async () => {
  const gameId = 'table'
  const observer = createLastActionObserver(gameId)
  const action = (seq: number): LastAction => ({ seq, player_index: 1, type: 'call', amount: 20 })
  const client = { onConnect: () => {}, activate: vi.fn() }
  vi.mocked(createStompClient).mockReturnValue(client as unknown as ReturnType<typeof createStompClient>)
  const acceptGame = vi.fn((game: GameState) => {
    return observer.accept(game.id, game.last_action ?? null, game.status)?.display ?? false
  })

  const { refreshGame } = useGameConnection(gameId, {
    mySeat: 0,
    mySeatIndex: 0,
    setMySeatIndex: vi.fn(),
    isSpectator: false,
    setGame: vi.fn(),
    acceptGame,
    resetActionObservation: observer.resetOnConnect,
    setShowdown: vi.fn(),
    setRoster: vi.fn(),
    cardRevealEndsAtRef: { current: 0 },
    streetRevealedAtRef: { current: 0 },
  })

  vi.mocked(fetchGame).mockResolvedValueOnce({
    id: gameId, last_action: action(12), status: 'in_progress',
  } as GameState)
  await refreshGame()
  const publish = (seq: number) => {
    vi.mocked(subscribeGame).mock.lastCall?.[2]({
      game: { id: gameId, last_action: action(seq), status: 'in_progress' },
      streetRevealedAt: null,
    })
  }

  client.onConnect()
  publish(13)
  expect(acceptGame).toHaveLastReturnedWith(true)

  client.onConnect()
  publish(14)
  expect(acceptGame).toHaveLastReturnedWith(false)
  publish(15)
  expect(acceptGame).toHaveLastReturnedWith(true)
})
