import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  TURN_SOUND_KEY,
  isTurnSoundActive,
  isTurnSoundReady,
  loadTurnSoundSettings,
  playTurnSound,
  saveTurnSoundSettings,
  shouldPlayTurnSound,
} from './turnSound'

describe('shouldPlayTurnSound', () => {
  const base = { initialized: true, prevActive: false, active: true, enabled: true, prevStreet: 'preflop', street: 'preflop' }
  const nextStreet = { ...base, street: 'flop' }
  it('同じストリートでも通知対象になったら鳴らす', () => {
    expect(shouldPlayTurnSound(base)).toBe(true)
  })
  it('最初の観測では鳴らさない', () => {
    expect(shouldPlayTurnSound({ ...base, initialized: false })).toBe(false)
  })
  it('自分の手番が同じストリートで継続中は鳴らさない', () => {
    expect(shouldPlayTurnSound({ ...base, prevActive: true })).toBe(false)
  })
  it('自分の手番のまま次のストリートに進むと鳴らし、同じ状態の再取得では鳴らさない', () => {
    expect(shouldPlayTurnSound({ ...nextStreet, prevActive: true })).toBe(true)
    expect(shouldPlayTurnSound({ ...nextStreet, prevActive: true, prevStreet: 'flop' })).toBe(false)
  })
  it('手番とストリートが同時に変わっても通知対象になる', () => {
    expect(shouldPlayTurnSound(nextStreet)).toBe(true)
  })
  it('前後いずれかのストリートが未取得ならストリートの変化では鳴らさない', () => {
    expect(shouldPlayTurnSound({ ...base, prevActive: true, prevStreet: undefined })).toBe(false)
    expect(shouldPlayTurnSound({ ...base, prevActive: true, street: undefined })).toBe(false)
  })
  it('対象でなければ鳴らさない', () => {
    expect(shouldPlayTurnSound({ ...nextStreet, active: false })).toBe(false)
  })
  it('無効時は鳴らさない', () => {
    expect(shouldPlayTurnSound({ ...nextStreet, prevActive: true, enabled: false })).toBe(false)
  })
})

describe('isTurnSoundActive', () => {
  const base = { isMyTurn: true, status: 'in_progress', isSpectator: false }
  it('自分の手番かつ進行中なら true', () => {
    expect(isTurnSoundActive(base)).toBe(true)
  })
  it('他者の手番・観戦・showdown・finished・状態なしは false', () => {
    expect(isTurnSoundActive({ ...base, isMyTurn: false })).toBe(false)
    expect(isTurnSoundActive({ ...base, isSpectator: true })).toBe(false)
    expect(isTurnSoundActive({ ...base, status: 'showdown' })).toBe(false)
    expect(isTurnSoundActive({ ...base, status: 'finished' })).toBe(false)
    expect(isTurnSoundActive({ ...base, status: undefined })).toBe(false)
  })
})

describe('isTurnSoundReady', () => {
  it('game と自席が両方確定したときだけ true', () => {
    expect(isTurnSoundReady({ hasGame: true, mySeat: 0 })).toBe(true)
  })
  it('自席が未確定、または game がなければ false', () => {
    expect(isTurnSoundReady({ hasGame: true, mySeat: null })).toBe(false)
    expect(isTurnSoundReady({ hasGame: false, mySeat: 2 })).toBe(false)
  })
})

describe('設定の読み書き（サウンド設定.enabled / サウンド設定.volume）', () => {
  let store: Record<string, string>
  beforeEach(() => {
    store = {}
    vi.stubGlobal('localStorage', {
      getItem: (k: string) => (k in store ? store[k] : null),
      setItem: (k: string, v: string) => {
        store[k] = v
      },
    })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('未保存なら enabled=false, volume=0.5', () => {
    expect(loadTurnSoundSettings()).toEqual({ enabled: false, volume: 0.5 })
  })
  it('保存した値が復元される', () => {
    saveTurnSoundSettings({ enabled: true, volume: 0.8 })
    expect(loadTurnSoundSettings()).toEqual({ enabled: true, volume: 0.8 })
  })
  it('不正な JSON は既定値', () => {
    store[TURN_SOUND_KEY] = '{oops'
    expect(loadTurnSoundSettings()).toEqual({ enabled: false, volume: 0.5 })
  })
  it('型違いは項目ごとに既定値、範囲外 volume は 0〜1 に丸める', () => {
    store[TURN_SOUND_KEY] = JSON.stringify({ enabled: 'yes', volume: 5 })
    expect(loadTurnSoundSettings()).toEqual({ enabled: false, volume: 1 })
    store[TURN_SOUND_KEY] = JSON.stringify({ enabled: true, volume: 'loud' })
    expect(loadTurnSoundSettings()).toEqual({ enabled: true, volume: 0.5 })
    store[TURN_SOUND_KEY] = 'null'
    expect(loadTurnSoundSettings()).toEqual({ enabled: false, volume: 0.5 })
  })
  it('保存時に volume を 0〜1 に丸める', () => {
    saveTurnSoundSettings({ enabled: true, volume: -3 })
    expect(JSON.parse(store[TURN_SOUND_KEY])).toEqual({ enabled: true, volume: 0 })
  })
})

describe('playTurnSound', () => {
  function fakeContext(state: string) {
    const node = () => ({ connect: vi.fn(), start: vi.fn(), stop: vi.fn(), frequency: { value: 0 }, type: '' })
    const gain = { gain: { setValueAtTime: vi.fn(), exponentialRampToValueAtTime: vi.fn() }, connect: vi.fn() }
    return {
      state,
      currentTime: 0,
      destination: {},
      createGain: vi.fn(() => gain),
      createOscillator: vi.fn(node),
    } as unknown as AudioContext
  }
  it('suspended では発音しない', () => {
    const ctx = fakeContext('suspended')
    playTurnSound(0.5, ctx)
    expect(ctx.createOscillator).not.toHaveBeenCalled()
  })
  it('running では 2 音を鳴らす', () => {
    const ctx = fakeContext('running')
    playTurnSound(0.5, ctx)
    expect(ctx.createOscillator).toHaveBeenCalledTimes(2)
  })
  it('コンテキストなしや例外でも投げない', () => {
    expect(() => playTurnSound(0.5, null)).not.toThrow()
    const ctx = fakeContext('running')
    ;(ctx.createGain as unknown as ReturnType<typeof vi.fn>).mockImplementation(() => {
      throw new Error('boom')
    })
    expect(() => playTurnSound(0.5, ctx)).not.toThrow()
  })
})
