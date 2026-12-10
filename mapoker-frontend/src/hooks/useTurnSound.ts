import { useEffect, useRef } from 'react'
import { isTurnSoundActive, observeTurnSound } from '../turnSound'

import type { TurnSoundObservation } from '../turnSound'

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
  const previous = useRef<TurnSoundObservation>(null)
  const onPlayRef = useRef(onPlay)
  useEffect(() => {
    onPlayRef.current = onPlay
  }, [onPlay])

  useEffect(() => {
    const active = isTurnSoundActive({ isMyTurn, status, isSpectator })
    const { next, shouldPlay } = observeTurnSound(previous.current, { ready, active, enabled, street })
    previous.current = next
    if (shouldPlay) {
      onPlayRef.current()
    }
  }, [isMyTurn, status, street, isSpectator, enabled, ready])
}
