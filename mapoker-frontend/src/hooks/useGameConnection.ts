import { useEffect, useRef, useState } from 'react'
import { fetchGame, fetchMembers } from '../api'
import { createLatestFetch } from '../latestFetch'
import { createStompClient, subscribeGame, subscribeHoleCards, subscribeMembers } from '../ws'
import { mapMembers } from '../utils'
import type { GameState, RoomMember, RoomMemberApi, Showdown } from '../types'

type Callbacks = {
  mySeat: number | null
  mySeatIndex: number | null
  setMySeatIndex: (v: number | null) => void
  isSpectator: boolean
  setGame: React.Dispatch<React.SetStateAction<GameState | null>>
  acceptGame: (g: GameState, merge?: (previous: GameState | null) => GameState) => boolean
  resetActionObservation: (id: string) => void
  setShowdown: (s: Showdown | null) => void
  setRoster: (r: RoomMember[]) => void
  cardRevealEndsAtRef: React.RefObject<number>
  streetRevealedAtRef: React.MutableRefObject<number>
}

export function useGameConnection(gameId: string, cb: Callbacks) {
  const [autoRefresh, setAutoRefresh] = useState(true)
  const connectedGameIdRef = useRef<string | null>(null)
  const stompClientRef = useRef<ReturnType<typeof createStompClient> | null>(null)
  const [latestGames] = useState(() => new Map<string, ReturnType<typeof createLatestFetch>>())

  const latestGameFor = (id: string) => {
    let latestGame = latestGames.get(id)
    if (!latestGame) {
      latestGame = createLatestFetch()
      latestGames.set(id, latestGame)
    }
    return latestGame
  }

  const refreshGame = async (id = gameId) => {
    if (!id) return
    try {
      let seat = cb.mySeat
      if (seat === null) {
        try {
          const raw = window.localStorage.getItem(`mapoker.session.${id}`)
          if (raw) {
            const data = JSON.parse(raw) as { seatIndex?: number }
            if (typeof data.seatIndex === 'number') {
              seat = data.seatIndex
              cb.setMySeatIndex(data.seatIndex)
            }
          }
        } catch { /* ignore */ }
      }
      const data = await latestGameFor(id).run(() => fetchGame(id, seat, cb.isSpectator))
      if (data && cb.acceptGame(data)) cb.setShowdown(data.last_showdown ?? null)
    } catch { /* ignore */ }
  }

  const refreshMembers = async (id = gameId) => {
    if (!id) return
    if (Date.now() < (cb.cardRevealEndsAtRef.current ?? 0)) return
    try {
      const data = await fetchMembers(id)
      cb.setRoster(mapMembers(data.members as RoomMemberApi[]))
    } catch { /* ignore */ }
  }

  useEffect(() => {
    if (connectedGameIdRef.current !== gameId) connectedGameIdRef.current = null
    if (!autoRefresh || !gameId) return
    const latestGame = latestGameFor(gameId)
    const client = createStompClient()
    stompClientRef.current = client

    let active = true
    client.onConnect = () => {
      if (!active) return
      if (connectedGameIdRef.current === gameId) cb.resetActionObservation(gameId)
      connectedGameIdRef.current = gameId
      subscribeGame(client, gameId, (payload) => {
        if (!active) return
        latestGame.pushed()
        if (payload.streetRevealedAt) {
          cb.streetRevealedAtRef.current = new Date(payload.streetRevealedAt).getTime()
        }
        const nextGame = payload.game as GameState
        const accepted = cb.acceptGame(nextGame, (prev) => {
          if (prev?.id !== nextGame.id) return nextGame
          const players = nextGame.players.map((p, i) => {
            const prevHole = prev.players[i]?.hole
            const hasKnownCards = Array.isArray(prevHole) &&
              prevHole.some((c) => c && c !== '??' && c !== '--')
            // 全員向け更新は本人の current_hand を持たない。本人宛通知で上書きされるまで直前の値を保つ
            const prevHand = prev.players[i]?.current_hand
            const merged = prevHand && p.current_hand == null ? { ...p, current_hand: prevHand } : p
            return hasKnownCards ? { ...merged, hole: prevHole } : merged
          })
          return { ...nextGame, players }
        })
        if (accepted) cb.setShowdown(nextGame.last_showdown ?? null)
      })
      subscribeMembers(client, gameId, (payload) => {
        cb.setRoster(mapMembers(payload.members as RoomMemberApi[]))
      })
      subscribeHoleCards(client, (payload) => {
        if (!active || payload.tableId !== gameId) return
        latestGame.pushed()
        cb.setGame((prev) => {
          if (prev?.id !== gameId) return prev
          const players = prev.players.map((p, i) =>
            i === payload.seatIndex
              ? { ...p, hole: payload.hole, current_hand: payload.current_hand ?? null }
              : p
          )
          return { ...prev, players }
        })
      })
      void refreshGame(gameId)
      void refreshMembers(gameId)
    }

    client.activate()
    return () => {
      active = false
      void client.deactivate()
      stompClientRef.current = null
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [autoRefresh, gameId])

  return { autoRefresh, setAutoRefresh, refreshGame, refreshMembers }
}
