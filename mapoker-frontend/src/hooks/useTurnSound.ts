import { useEffect, useRef } from 'react'
import { isTurnSoundActive, shouldPlayTurnSound } from '../turnSound'

type Args = {
  isMyTurn: boolean
  status: string | undefined
  street: string | undefined
  isSpectator: boolean
  enabled: boolean
  /** game が取得できているか。最初の観測は記録のみで鳴らさない */
  ready: boolean
  onPlay: () => void
}

export function useTurnSound({ isMyTurn, status, street, isSpectator, enabled, ready, onPlay }: Args) {
  const previous = useRef<{ active: boolean; street: string | undefined } | null>(null)
  const onPlayRef = useRef(onPlay)
  useEffect(() => {
    onPlayRef.current = onPlay
  }, [onPlay])

  useEffect(() => {
    if (!ready) {
      previous.current = null
      return
    }
    const active = isTurnSoundActive({ isMyTurn, status, isSpectator })
    const last = previous.current
    previous.current = { active, street }
    if (shouldPlayTurnSound({
      initialized: last !== null,
      prevActive: last?.active ?? false,
      prevStreet: last?.street,
      active,
      enabled,
      street,
    })) {
      onPlayRef.current()
    }
  }, [isMyTurn, status, street, isSpectator, enabled, ready])
}
