import type { LastAction } from './types'

const actionLabels = {
  fold: 'fold',
  check: 'check',
  call: 'call',
  bet: 'betLabel',
  raise: 'raiseLabel',
  all_in: 'allIn',
} as const

export function observeLastAction(previousSeq: number | null | undefined, next: LastAction | null) {
  if (previousSeq === undefined) return { seq: next?.seq ?? null, display: false }
  if (next === null || (previousSeq !== null && next.seq <= previousSeq)) {
    return { seq: previousSeq, display: false }
  }
  return { seq: next.seq, display: true }
}

export function createLastActionObserver(initialGameId: string) {
  let gameId = initialGameId
  let seq: number | null | undefined
  let previousStatus: string | undefined
  return {
    switchGame(id: string) {
      if (id === gameId) return false
      gameId = id
      seq = undefined
      previousStatus = undefined
      return true
    },
    resetOnConnect(id: string) {
      if (id !== gameId) return false
      seq = undefined
      previousStatus = undefined
      return true
    },
    accept(id: string, action: LastAction | null, status: string) {
      if (id !== gameId) return null
      const observation = observeLastAction(seq, action)
      if (action !== null && seq != null && action.seq < seq) {
        return { ...observation, cancelPending: false }
      }
      const cancelPending = previousStatus === 'finished' && status !== 'finished' && action === null
      seq = observation.seq
      previousStatus = status
      return { ...observation, cancelPending }
    },
  }
}

export function formatLastAction(
  action: LastAction,
  translate: (key: typeof actionLabels[keyof typeof actionLabels]) => string,
  formatAmount: (amount: number) => string,
) {
  const label = translate(actionLabels[action.type])
  return action.type === 'fold' || action.type === 'check' ? label : `${label} ${formatAmount(action.amount)}`
}

const SHOW_DELAY_MS = 1000
const HIDE_DELAY_MS = 4000

export function scheduleActionBubble(show: () => void, hide: () => void) {
  let hideTimer: ReturnType<typeof setTimeout> | undefined
  const showTimer = setTimeout(() => {
    show()
    hideTimer = setTimeout(hide, HIDE_DELAY_MS - SHOW_DELAY_MS)
  }, SHOW_DELAY_MS)
  return {
    cancelPending: () => clearTimeout(showTimer),
    dispose: () => {
      clearTimeout(showTimer)
      clearTimeout(hideTimer)
    },
  }
}
