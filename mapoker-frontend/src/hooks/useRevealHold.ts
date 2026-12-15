import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import type { MutableRefObject } from 'react'
import { applyHold, communityCount, revealEndsAt, shouldHoldResult } from '../revealHold'
import type { GameState, Showdown } from '../types'

type Args = {
  rawGame: GameState | null
  rawShowdown: Showdown | null
  /** コミュニティカード公開アニメーションの終了時刻（ms）。他のフックも参照する */
  cardRevealEndsAtRef: MutableRefObject<number>
  /** サーバーが示したストリート変化の時刻（ms）。使用後に 0 に戻す */
  streetRevealedAtRef: MutableRefObject<number>
}

/**
 * サーバーが最後のアクションでショーダウンまで確定しても、画面ではカード公開アニメーションが
 * 終わるまで、スタック・ポット・勝者と配当の表示を直前のままにする（演出のタイミングだけを遅らせる）。
 * 値の計算や判定はせず、API の値を表示するのを遅らせるだけ。
 */
export function useRevealHold({ rawGame, rawShowdown, cardRevealEndsAtRef, streetRevealedAtRef }: Args) {
  const prevCountRef = useRef(0)
  const displayedRef = useRef<GameState | null>(null)
  const [heldState, setHold] = useState<{ base: GameState; until: number } | null>(null)
  // 保持は、同じハンドが確定している間だけ有効（別ハンドや再取得で自然に解除される）
  const hold =
    heldState && rawGame && rawGame.status === 'finished' && rawGame.id === heldState.base.id
      ? heldState
      : null

  // 公開アニメーションの終了時刻の追跡。保持の判定より先に走らせる（宣言順）
  useLayoutEffect(() => {
    const current = communityCount(rawGame?.community)
    const prev = prevCountRef.current
    prevCountRef.current = current
    if (current <= prev) {
      if (current === 0) cardRevealEndsAtRef.current = 0
      return
    }
    const base = streetRevealedAtRef.current > 0 ? streetRevealedAtRef.current : Date.now()
    const ends = revealEndsAt(prev, current, base)
    if (ends !== null) {
      streetRevealedAtRef.current = 0
      cardRevealEndsAtRef.current = ends
    }
  }, [rawGame?.community, cardRevealEndsAtRef, streetRevealedAtRef])

  useLayoutEffect(() => {
    if (hold) return
    if (shouldHoldResult(displayedRef.current, rawGame, cardRevealEndsAtRef.current, Date.now())) {
      // 描画前に保持を始めないと、結果が一瞬だけ見えてしまう。直前の表示との比較が必要なため、ここで状態にする
      setHold({ base: displayedRef.current as GameState, until: cardRevealEndsAtRef.current })
    }
  }, [rawGame, hold, cardRevealEndsAtRef])

  useEffect(() => {
    if (!hold) return
    const timer = window.setTimeout(() => setHold(null), Math.max(0, hold.until - Date.now()))
    return () => window.clearTimeout(timer)
  }, [hold])

  const game = useMemo(
    () => (rawGame && hold ? applyHold(hold.base, rawGame) : rawGame),
    [rawGame, hold]
  )
  const showdown = hold ? null : rawShowdown

  useLayoutEffect(() => {
    displayedRef.current = game
  })

  return { game, showdown }
}
