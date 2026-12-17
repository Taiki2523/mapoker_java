import { beforeEach, describe, expect, it, vi } from 'vitest'
import { leaveTable } from '../api'
import { useLeaveRoom } from './useLeaveRoom'

vi.mock('react', () => ({
  useEffect: vi.fn(),
  useState: <T,>(initial: T) => [initial, vi.fn()],
}))
vi.mock('../api', () => ({ leaveTable: vi.fn() }))

const roster = [
  { name: 'alice', seatIndex: 0 },
  { name: 'alice', seatIndex: 2 },
  { name: 'bob', seatIndex: 1 },
]

function setup(overrides: Partial<Parameters<typeof useLeaveRoom>[0]> = {}) {
  const navigateToLobby = vi.fn()
  const setRoster = vi.fn()
  // React のフックをモックして退席ハンドラーを直接検証する。
  // eslint-disable-next-line react-hooks/rules-of-hooks
  const { leaveRoom } = useLeaveRoom({
    gameId: 'table-1',
    isAuthenticated: false,
    myName: ' alice ',
    mySeatIndex: null,
    roster,
    navigateToLobby,
    setRoster,
    ...overrides,
  })
  return { leaveRoom, navigateToLobby, setRoster }
}

describe('useLeaveRoom', () => {
  beforeEach(() => {
    vi.mocked(leaveTable).mockReset()
    vi.mocked(leaveTable).mockResolvedValue({ members: [] })
  })

  it('同名が複数いて自席が不明なゲストは API を送らずロビーへ戻る', async () => {
    const { leaveRoom, navigateToLobby, setRoster } = setup()

    await leaveRoom()

    expect(leaveTable).not.toHaveBeenCalled()
    expect(setRoster).not.toHaveBeenCalled()
    expect(navigateToLobby).toHaveBeenCalledTimes(1)
  })

  it.each([
    { isAuthenticated: false, myName: 'bob', mySeatIndex: null },
    { isAuthenticated: false, myName: 'alice', mySeatIndex: 0 },
    { isAuthenticated: true, myName: 'alice', mySeatIndex: null },
  ])('退席可能な場合は API を送る (%j)', async (options) => {
    const { leaveRoom, navigateToLobby, setRoster } = setup(options)

    await leaveRoom()

    expect(leaveTable).toHaveBeenCalledExactlyOnceWith('table-1', options.myName, options.mySeatIndex)
    expect(setRoster).toHaveBeenCalledWith([])
    expect(navigateToLobby).toHaveBeenCalledTimes(1)
  })
})
