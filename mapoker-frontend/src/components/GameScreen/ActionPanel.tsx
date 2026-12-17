import { betSelection, clampBetAmount, makeBetPresets } from '../../betting'
import type { GameState, Player } from '../../types'
import { CardFace } from '../Card'
import { t } from '../../i18n'

type Props = {
  game: GameState
  mySeatIndex: number | null
  canAct: boolean
  loading: boolean
  actionAmount: number
  setActionAmount: (amount: number) => void
  myHandName: string | null
  currentPlayer: Player | null
  stackMode: 'chips' | 'bb'
  displayName: (idx: number) => string
  onSendAction: (type: string, amount: number) => void
  doStraddle: boolean
  onToggleStraddle: (v: boolean) => void
}

export function ActionPanel({
  game, mySeatIndex, canAct, loading, actionAmount, setActionAmount,
  myHandName, currentPlayer, stackMode, displayName, onSendAction,
  doStraddle, onToggleStraddle,
}: Props) {
  const legalActions = game.legal_actions
  const selection = betSelection(legalActions)
  const displayedAmount = selection ? clampBetAmount(actionAmount, selection) : 0
  const betPresets = makeBetPresets(game, selection)
  const bb = game.big_blind
  const fmt = (chips: number) => {
    if (stackMode === 'bb' && bb > 0) {
      return `${Math.round((chips / bb) * 10) / 10}BB`
    }
    return `¥${chips}`
  }

  const canCheck = Boolean(legalActions?.check)
  const call = legalActions?.call
  const step = bb > 0 ? bb : 1
  const adjustAmount = (delta: number) => {
    if (selection) setActionAmount(clampBetAmount(displayedAmount + delta * step, selection))
  }

  return (
    <div className={`action-panel ${canAct ? 'active' : 'inactive'}`}>
      <div className="action-panel-controls">
      <div className="action-info-row">
        <div className="action-my-cards">
          {(mySeatIndex !== null && game?.players?.[mySeatIndex]?.hole?.length
            ? game.players[mySeatIndex].hole!
            : ['--', '--']
          ).map((card, idx) => (
            <span key={`my-${idx}`} className="card-pill">
              <CardFace card={card} />
            </span>
          ))}
        </div>
        {myHandName && (
          <span className="hand-rank-badge">{myHandName}</span>
        )}
        <div className="action-status">
          {canAct && <span className="your-turn-text">{t('yourTurn')}</span>}
          {!canAct && game?.status === 'in_progress' && (
            <span className="muted-light">
              {currentPlayer ? displayName(game.current_player) : '?'}...
            </span>
          )}
        </div>
      </div>

      {canAct && selection && (
        <div className="bet-control-row">
          <div className="bet-presets">
            {betPresets.map((p) => (
              <button key={p.label} className="preset-btn" onClick={() => setActionAmount(p.amount)}>
                {p.label}
              </button>
            ))}
          </div>
          <div className="bet-slider-wrap">
            <button
              className="bet-step-btn"
              onClick={() => adjustAmount(-1)}
              disabled={displayedAmount <= selection.min}
              aria-label="-1BB"
            >−</button>
            <input
              type="range"
              className="bet-slider"
              min={selection.min}
              max={selection.max}
              disabled={selection.min === selection.max}
              value={displayedAmount}
              onChange={(e) => setActionAmount(Number(e.target.value))}
            />
            <button
              className="bet-step-btn"
              onClick={() => adjustAmount(1)}
              disabled={displayedAmount >= selection.max}
              aria-label="+1BB"
            >＋</button>
            <span className="bet-slider-value">{fmt(displayedAmount)}</span>
          </div>
        </div>
      )}

      {canAct && (
        <div className="action-buttons">
          <button
            className="fold-btn"
            onClick={() => onSendAction('fold', 0)}
            disabled={loading || !legalActions?.fold || canCheck}
            title={canCheck ? 'チェックできます' : undefined}
          >
            {t('fold')}
          </button>
          <button
            className="call-btn"
            onClick={() => onSendAction(canCheck ? 'check' : 'call', 0)}
            disabled={loading || (!canCheck && !call)}
          >
            {canCheck ? t('check') : call ? `${t('call')} ${fmt(call.amount)}` : t('call')}
          </button>
          <button
            className="raise-btn"
            onClick={() => selection && onSendAction(selection.type, displayedAmount)}
            disabled={loading || !selection}
          >
            {selection
              ? `${t(selection.type === 'bet' ? 'betLabel' : 'raiseLabel')} ${fmt(displayedAmount)}`
              : t('raiseLabel')}
          </button>
          <button
            className="allin-btn"
            onClick={() => onSendAction('all_in', 0)}
            disabled={loading || !legalActions?.all_in}
          >
            {t('allInBtn')}
          </button>
        </div>
      )}
      {game?.straddle_enabled && game.next_utg_idx === mySeatIndex && (
        <div className="straddle-toggle-row">
          <label className="toggle-switch">
            <input
              type="checkbox"
              checked={doStraddle}
              onChange={(e) => onToggleStraddle(e.target.checked)}
            />
            <span className="toggle-track"><span className="toggle-thumb" /></span>
            {t('straddleNext')}
          </label>
        </div>
      )}
      </div>{/* end action-panel-controls */}
    </div>
  )
}
