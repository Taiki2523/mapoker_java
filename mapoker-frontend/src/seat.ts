import type { RoomMember } from './types'

/** 名前から自席を推定する。同名が複数いる場合は決めない。 */
export function inferSeatIndex(roster: RoomMember[], name: string): number | null {
  const trimmed = name.trim()
  if (!trimmed) return null
  const matches = roster.filter((m) => m.name === trimmed)
  return matches.length === 1 ? matches[0].seatIndex : null
}

/** 自分が着席中か。席番号が分かる場合は、席と名前の両方で判定する。 */
export function isSeated(roster: RoomMember[], name: string, seatIndex: number | null): boolean {
  const trimmed = name.trim()
  return roster.some((m) => m.name === trimmed && (seatIndex === null || m.seatIndex === seatIndex))
}
