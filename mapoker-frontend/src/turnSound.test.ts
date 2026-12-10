import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  TURN_SOUND_KEY,
  type TurnSoundObservation,
  isTurnSoundActive,
  isTurnSoundReady,
  loadTurnSoundSettings,
  playTurnSound,
  saveTurnSoundSettings,
  observeTurnSound,
} from './turnSound'

describe('observeTurnSound', () => {
  const base = { ready: true, active: true, enabled: true, street: 'preflop' }
  const initial = observeTurnSound(null, base)

  it('最初の観測では鳴らさない', () => {
    expect(initial.shouldPlay).toBe(false)
  })

  it('古い GET でストリートが往復しても、通知対象の間は最初の flop でだけ鳴らす', () => {
    let previous: TurnSoundObservation = null
    const sounds = ['preflop', 'flop', 'preflop', 'flop', 'turn'].map((street) => {
      const { next, shouldPlay } = observeTurnSound(previous, { ...base, street })
      previous = next
      return shouldPlay
    })
    expect(sounds).toEqual([false, true, false, false, true])
  })

  it('通知対象から外れた後は同じストリートでも手番移行で鳴らす', () => {
    const flop = observeTurnSound(initial.next, { ...base, street: 'flop' })
    const inactive = observeTurnSound(flop.next, { ...base, active: false })
    expect(inactive.shouldPlay).toBe(false)
    const resumed = observeTurnSound(inactive.next, base)
    expect(resumed.shouldPlay).toBe(true)
    expect(observeTurnSound(resumed.next, { ...base, street: 'flop' }).shouldPlay).toBe(true)
  })

  it('ready でなくなった後は初回観測からやり直す', () => {
    const reset = observeTurnSound(initial.next, { ...base, ready: false })
    expect(reset.shouldPlay).toBe(false)
    const resumed = observeTurnSound(reset.next, { ...base, street: 'flop' })
    expect(resumed.shouldPlay).toBe(false)
    expect(observeTurnSound(resumed.next, base).shouldPlay).toBe(true)
  })

  it('ストリート未取得では鳴らさず、観測済みの値を保持する', () => {
    const missing = { ...base, street: undefined }
    const first = observeTurnSound(null, missing)
    expect(observeTurnSound(first.next, base).shouldPlay).toBe(false)
    const later = observeTurnSound(initial.next, missing)
    expect(later.shouldPlay).toBe(false)
    expect(observeTurnSound(later.next, base).shouldPlay).toBe(false)
  })

  it('サウンド無効時もストリートを記録する', () => {
    const flop = { ...base, street: 'flop' }
    const muted = observeTurnSound(initial.next, { ...flop, enabled: false })
    expect(muted.shouldPlay).toBe(false)
    expect(observeTurnSound(muted.next, flop).shouldPlay).toBe(false)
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
