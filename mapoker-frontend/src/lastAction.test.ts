import { afterEach, describe, expect, it, vi } from 'vitest'
import { createLastActionObserver, formatLastAction, observeLastAction, scheduleActionBubble } from './lastAction'
import type { LastAction } from './types'

const call = (seq: number): LastAction => ({ seq, player_index: 1, type: 'call', amount: 20 })

describe('last action observation', () => {
  it('records the first snapshot and starts a new baseline on reconnect', () => {
    const observer = createLastActionObserver('a')
    // HTTP arrives before WebSocket on the first connection.
    expect(observer.accept('a', call(12), 'in_progress')).toEqual({ seq: 12, display: false, cancelPending: false })
    expect(observer.accept('a', call(13), 'in_progress')).toEqual({ seq: 13, display: true, cancelPending: false })

    observer.resetOnConnect('a')
    // WebSocket arrives before HTTP after reconnect.
    expect(observer.accept('a', call(14), 'in_progress')).toEqual({ seq: 14, display: false, cancelPending: false })
    expect(observer.accept('a', call(15), 'in_progress')).toEqual({ seq: 15, display: true, cancelPending: false })
    expect(observer.accept('a', call(15), 'in_progress')?.display).toBe(false)
    expect(observer.accept('a', call(11), 'in_progress')?.display).toBe(false)
  })

  it('records null on game switch, ignoring updates and resets from the previous game', () => {
    const observer = createLastActionObserver('a')
    observer.accept('a', call(12), 'in_progress')
    observer.switchGame('b')
    expect(observer.accept('a', call(13), 'in_progress')).toBeNull()
    expect(observer.accept('b', null, 'in_progress')).toEqual({ seq: null, display: false, cancelPending: false })
    expect(observer.resetOnConnect('a')).toBe(false)
    expect(observer.accept('b', call(1), 'in_progress')?.display).toBe(true)
  })

  it('keeps the first action pending when the hand-start GET arrives after the WebSocket action', () => {
    const observer = createLastActionObserver('a')
    observer.accept('a', call(12), 'finished')
    expect(observer.accept('a', call(13), 'in_progress'))
      .toEqual({ seq: 13, display: true, cancelPending: false })
    expect(observer.accept('a', null, 'in_progress'))
      .toEqual({ seq: 13, display: false, cancelPending: false })
    expect(observer.accept('a', call(13), 'in_progress')?.display).toBe(false)
  })

  it('cancels a pending final action when the next hand starts with no last action', () => {
    const observer = createLastActionObserver('a')
    observer.accept('a', call(12), 'in_progress')
    expect(observer.accept('a', call(13), 'finished')?.display).toBe(true)
    expect(observer.accept('a', null, 'in_progress'))
      .toEqual({ seq: 13, display: false, cancelPending: true })
    expect(observer.accept('a', call(14), 'in_progress')?.display).toBe(true)
  })

  it('cancels the final action even when an older GET arrives before the next hand', () => {
    const observer = createLastActionObserver('a')
    observer.accept('a', call(11), 'in_progress')
    expect(observer.accept('a', call(13), 'finished')?.display).toBe(true)
    expect(observer.accept('a', call(12), 'in_progress')?.display).toBe(false)
    expect(observer.accept('a', null, 'in_progress')?.cancelPending).toBe(true)
  })

  it('observes null after a reset and retains the high-water mark across hands', () => {
    const initial = observeLastAction(undefined, null)
    expect(initial).toEqual({ seq: null, display: false })
    const first = observeLastAction(initial.seq, call(12))
    expect(first.display).toBe(true)
    const newHand = observeLastAction(first.seq, null)
    expect(newHand).toEqual({ seq: 12, display: false })
    expect(observeLastAction(newHand.seq, call(12)).display).toBe(false)
    expect(observeLastAction(newHand.seq, call(13)).display).toBe(true)
  })

  it.each([
    ['fold', 'fold'],
    ['check', 'check'],
    ['call', 'call ¥20'],
    ['bet', 'betLabel ¥20'],
    ['raise', 'raiseLabel ¥20'],
    ['all_in', 'allIn ¥20'],
  ] as const)('formats %s from the API amount', (type, label) => {
    expect(formatLastAction({ ...call(1), type }, (key) => key, (amount) => `¥${amount}`)).toBe(label)
  })
})

describe('bubble timers', () => {
  afterEach(() => vi.useRealTimers())

  it('cancels a waiting bubble while allowing a visible bubble to expire', () => {
    vi.useFakeTimers()
    const show = vi.fn()
    const hide = vi.fn()
    const visible = scheduleActionBubble(show, hide)
    vi.advanceTimersByTime(1000)
    expect(show).toHaveBeenCalledTimes(1)

    const waiting = scheduleActionBubble(show, hide)
    visible.cancelPending()
    waiting.cancelPending()
    vi.advanceTimersByTime(2999)
    expect(show).toHaveBeenCalledTimes(1)
    expect(hide).not.toHaveBeenCalled()
    vi.advanceTimersByTime(1)
    expect(hide).toHaveBeenCalledTimes(1)
  })
})
