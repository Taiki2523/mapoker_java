import { describe, expect, it } from 'vitest'
import { inferSeatIndex, isSeated } from './seat'

const roster = [
  { name: 'alice', seatIndex: 0 },
  { name: 'alice', seatIndex: 2 },
  { name: 'bob', seatIndex: 1 },
]

describe('inferSeatIndex', () => {
  it('同名が 1 人だけなら、その席を返す', () => {
    expect(inferSeatIndex(roster, ' bob ')).toBe(1)
  })

  it('同名が複数いる場合や該当がない場合は null', () => {
    expect(inferSeatIndex(roster, 'alice')).toBeNull()
    expect(inferSeatIndex(roster, 'carol')).toBeNull()
    expect(inferSeatIndex(roster, ' ')).toBeNull()
  })
})

describe('isSeated', () => {
  it('自席が空けば、同名の別席があっても着席していない', () => {
    expect(isSeated(roster.slice(1), 'alice', 0)).toBe(false)
  })

  it('席番号が不明な場合は名前で判定する', () => {
    expect(isSeated(roster, 'alice', null)).toBe(true)
    expect(isSeated(roster, 'carol', null)).toBe(false)
  })
})
