import { t } from './i18n'
import type { BetPreset, BetRange, GameState, LegalActions } from './types'

export function betSelection(actions: LegalActions | null): (BetRange & { type: 'bet' | 'raise' }) | null {
  if (actions?.raise) return { type: 'raise', ...actions.raise }
  if (actions?.bet) return { type: 'bet', ...actions.bet }
  return null
}

export function clampBetAmount(amount: number, { min, max }: BetRange): number {
  return Math.min(max, Math.max(min, amount))
}

export function makeBetPresets(
  game: Pick<GameState, 'street' | 'current_bet' | 'pot_total'>,
  range: BetRange | null,
): BetPreset[] {
  if (!range) return []
  const pot = game.pot_total
  const candidates = game.street === 'preflop'
    ? [
        { label: 'x2', amount: game.current_bet * 2 },
        { label: 'x3', amount: game.current_bet * 3 },
        { label: 'x4', amount: game.current_bet * 4 },
        { label: 'ALL', amount: range.max },
      ]
    : [
        { label: t('presetMin'), amount: range.min },
        { label: '30%', amount: Math.round(pot * 0.3) },
        { label: '50%', amount: Math.round(pot * 0.5) },
        { label: '100%', amount: pot },
        { label: '200%', amount: pot * 2 },
        { label: t('presetAll'), amount: range.max },
      ]

  return candidates
    .filter(({ amount }) => amount <= range.max)
    .map(({ label, amount }) => ({ label, amount: Math.max(range.min, amount) }))
}
