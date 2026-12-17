import { describe, expect, it } from 'vitest'
import { betSelection, clampBetAmount, makeBetPresets } from './betting'

describe('bet selection', () => {
  it('selects the action and range advertised by the server', () => {
    expect(betSelection({ bet: { min: 100, max: 900 } }))
      .toEqual({ type: 'bet', min: 100, max: 900 })
    expect(betSelection({ raise: { min: 130, max: 1000 } }))
      .toEqual({ type: 'raise', min: 130, max: 1000 })
  })

  it('has no amount selection when only an all-in is available', () => {
    expect(betSelection(null)).toBeNull()
    const selection = betSelection({ call: { amount: 10 }, all_in: { amount: 30 } })
    expect(selection).toBeNull()
    expect(makeBetPresets({ street: 'flop', current_bet: 20, pot_total: 50 }, selection)).toEqual([])
  })

  it('supports a single selectable amount', () => {
    const selection = { min: 130, max: 130 }
    expect(clampBetAmount(100, selection)).toBe(130)
    expect(clampBetAmount(200, selection)).toBe(130)
  })

  it('uses the latest bounds while keeping a still-valid selection', () => {
    expect(clampBetAmount(200, { min: 250, max: 1000 })).toBe(250)
    expect(clampBetAmount(200, { min: 100, max: 150 })).toBe(150)
    expect(clampBetAmount(200, { min: 100, max: 500 })).toBe(200)
  })
})

describe('bet presets', () => {
  it('rounds up preflop candidates and uses the full raise-to amount', () => {
    expect(makeBetPresets({ street: 'preflop', current_bet: 30, pot_total: 150 }, { min: 130, max: 1000 }))
      .toEqual([
        { label: 'x2', amount: 130 }, { label: 'x3', amount: 130 },
        { label: 'x4', amount: 130 }, { label: 'ALL', amount: 1000 },
      ])
    expect(makeBetPresets({ street: 'preflop', current_bet: 300, pot_total: 600 }, { min: 600, max: 1000 }))
      .toEqual([{ label: 'x2', amount: 600 }, { label: 'x3', amount: 900 }, { label: 'ALL', amount: 1000 }])
  })

  it('rounds up small pot fractions and drops oversized ones', () => {
    const presets = makeBetPresets({ street: 'flop', current_bet: 30, pot_total: 200 }, { min: 130, max: 250 })
    expect(presets.map(({ amount }) => amount)).toEqual([130, 130, 130, 200, 250])
    expect(presets.some(({ label }) => label === '200%')).toBe(false)
  })
})
