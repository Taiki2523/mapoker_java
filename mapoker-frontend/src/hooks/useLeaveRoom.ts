import { useEffect, useState } from 'react'
import { leaveTable } from '../api'
import { isSeated } from '../seat'
import { mapMembers } from '../utils'
import type { RoomMember, RoomMemberApi } from '../types'

type Callbacks = {
  gameId: string
  isAuthenticated: boolean
  myName: string
  mySeatIndex: number | null
  roster: RoomMember[]
  setRoster: (r: RoomMember[]) => void
  navigateToLobby: () => void
  gameStatus?: string
}

export function useLeaveRoom(cb: Callbacks) {
  const [leavePending, setLeavePending] = useState(false)

  // ハンド終了時に退席予約を実行
  useEffect(() => {
    if (!leavePending) return
    if (cb.gameStatus === 'finished') {
      cb.navigateToLobby()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [cb.gameStatus, leavePending])

  // ロスターから除外された場合もロビーへ（サーバー側で即時離席した場合）
  useEffect(() => {
    if (!leavePending || !cb.myName.trim()) return
    const stillInRoster = isSeated(cb.roster, cb.myName, cb.mySeatIndex)
    if (!stillInRoster) {
      cb.navigateToLobby()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [cb.roster, leavePending, cb.myName])

  const leaveRoom = async () => {
    if (!cb.gameId) return
    if (!cb.isAuthenticated && cb.mySeatIndex === null) {
      const name = cb.myName.trim()
      if (name && cb.roster.filter((member) => member.name === name).length > 1) {
        cb.navigateToLobby()
        return
      }
    }
    try {
      const result = await leaveTable(cb.gameId, cb.myName, cb.mySeatIndex)
      const updated = mapMembers(result.members as RoomMemberApi[])
      cb.setRoster(updated)
      const stillIn = isSeated(updated, cb.myName, cb.mySeatIndex)
      if (stillIn) {
        setLeavePending(true)
      } else {
        cb.navigateToLobby()
      }
    } catch {
      cb.navigateToLobby()
    }
  }

  return { leavePending, setLeavePending, leaveRoom }
}
