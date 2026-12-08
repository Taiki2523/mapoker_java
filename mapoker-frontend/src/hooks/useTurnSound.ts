import { useEffect, useRef } from 'react'
import { isTurnSoundActive, shouldPlayTurnSound } from '../turnSound'

type Args = {
  isMyTurn: boolean
  status: string | undefined
  isSpectator: boolean
  enabled: boolean
  /** game が取得できているか。最初の観測は記録のみで鳴らさない */
  ready: boolean
  onPlay: () => void
}

export function useTurnSound({ isMyTurn, status, isSpectator, enabled, ready, onPlay }: Args) {
  const initialized = useRef(false)
  const prevActive = useRef(false)
  const onPlayRef = useRef(onPlay)
  useEffect(() => {
    onPlayRef.current = onPlay
  }, [onPlay])

  useEffect(() => {
    if (!ready) return
    const active = isTurnSoundActive({ isMyTurn, status, isSpectator })
    if (shouldPlayTurnSound({ initialized: initialized.current, prevActive: prevActive.current, active, enabled })) {
      onPlayRef.current()
    }
    initialized.current = true
    prevActive.current = active
  }, [isMyTurn, status, isSpectator, enabled, ready])
}
