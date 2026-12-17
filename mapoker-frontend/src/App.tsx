import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { useMatch, useNavigate } from 'react-router-dom'
import './App.css'
import {
  apiLogout, apiDeclareShowdown, createTable, fetchMe, fetchVersion, joinTable, leaveTable, seatOffline,
} from './api'
import { hasTranslation, t } from './i18n'
import { createLastActionObserver } from './lastAction'
import { mapMembers } from './utils'
import type {
  AuthUser, BetPreset, CreateGameConfig, GameState, LastAction, RoomMember, RoomMemberApi,
  Showdown, Table,
} from './types'
import { AuthScreen } from './components/AuthScreen'
import { BuyInPopup } from './components/BuyInPopup'
import { OfflineSeatPopup } from './components/OfflineSeatPopup'
import { GameTypeScreen } from './components/GameTypeScreen'
import { LobbyScreen } from './components/LobbyScreen'
import { MyPagePanel } from './components/MyPagePanel'
import { RoomScreen } from './components/RoomScreen'
import { GameScreen } from './components/GameScreen'

import { useBuyInFlow } from './hooks/useBuyInFlow'
import { useGameActions } from './hooks/useGameActions'
import { useRevealHold } from './hooks/useRevealHold'
import { useGameConnection } from './hooks/useGameConnection'
import { useLeaveRoom } from './hooks/useLeaveRoom'
import { useProfileData } from './hooks/useProfileData'
import { useTableSession } from './hooks/useTableSession'
import { useTurnSound } from './hooks/useTurnSound'
import {
  clampVolume,
  isTurnSoundReady,
  loadTurnSoundSettings,
  playTurnSound,
  saveTurnSoundSettings,
  unlockTurnSound,
} from './turnSound'
import type { TurnSoundSettings } from './turnSound'

const NEXT_HAND_DELAY_MS = 7000

function App() {
  // ---- ルーティング ----
  const navigate = useNavigate()
  const match = useMatch('/table/:tableId')
  const gameId = match?.params.tableId ?? ''

  // gameId への遷移をラップ（URL が正規表現）
  const goToTable = (id: string) => {
    switchObservedGame(id)
    navigate(`/table/${id}`, { replace: true })
  }
  const goToLobby = () => {
    switchObservedGame('')
    navigate('/', { replace: true })
  }

  // ---- グローバル state ----
  const [currentUser, setCurrentUser] = useState<AuthUser | null>(null)
  const [appVersion, setAppVersion] = useState('')
  const [roomScreenMode, setRoomScreenMode] = useState<'gameType' | 'room' | 'lobby'>('gameType')
  const [showMyPage, setShowMyPage] = useState(false)

  // ---- ゲーム state ----
  const [rawGame, setGame] = useState<GameState | null>(null)
  const [bubbleActions, setBubbleActions] = useState<LastAction[]>([])
  const [actionObserver] = useState(() => createLastActionObserver(gameId))

  const resetActionObservation = useCallback((id: string) => {
    if (actionObserver.resetOnConnect(id)) setBubbleActions([])
  }, [actionObserver])

  const switchObservedGame = useCallback((id: string) => {
    if (actionObserver.switchGame(id)) setBubbleActions([])
  }, [actionObserver])

  useLayoutEffect(() => switchObservedGame(gameId), [gameId, switchObservedGame])

  const acceptGame = (next: GameState, merge?: (previous: GameState | null) => GameState) => {
    // Record every accepted snapshot before React batches the game renders.
    const action = next.last_action ?? null
    const observation = actionObserver.accept(next.id, action, next.status)
    if (!observation) return false
    if (observation.cancelPending) {
      setBubbleActions((previous) => previous.length === 0 ? previous : [])
    } else if (action !== null && observation.display) {
      setBubbleActions((previous) => [...previous, action])
    }
    setGame(merge ?? next)
    return true
  }

  const [rawShowdown, setShowdown] = useState<Showdown | null>(null)
  const [roster, setRoster] = useState<RoomMember[]>([])
  const [table, setTable] = useState<Table | null>(null)
  const [offlineSeatTable, setOfflineSeatTable] = useState<Table | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [inviteCopied, setInviteCopied] = useState(false)
  const [actionAmount, setActionAmount] = useState(0)
  const [doStraddle, setDoStraddle] = useState(false)

  // ---- refs ----
  const cardRevealEndsAtRef = useRef(0)
  const streetRevealedAtRef = useRef(0)

  // サーバーが最後のアクションで確定したショーダウン結果を、カード公開アニメーションの後に表示する
  const { game, showdown } = useRevealHold({ rawGame, rawShowdown, cardRevealEndsAtRef, streetRevealedAtRef })
  const prevIsMyTurnRef = useRef(false)

  // ---- hooks ----
  const session = useTableSession(gameId, roster)
  const { myName, setMyName, mySeatIndex, setMySeatIndex, mySeat, persistSession, clearGameSession } = session

  const profile = useProfileData(formatErrorMessage)
  const { wallet, walletLedger, profileTables, profileHistory, profileLoading, profileError, refreshProfileTables, handleClaimDailyBonus } = profile

  // ---- 派生値 ----
  const currentPlayer = useMemo(() => game ? game.players[game.current_player] : null, [game])
  const isSpectator = useMemo(() => {
    if (!game || mySeat === null) return false
    return game.players[mySeat]?.stack === 0
  }, [game, mySeat])

  const displayName = useMemo(() => (seatIndex: number) => {
    const member = roster.find((m) => m.seatIndex === seatIndex)
    return member?.displayName || member?.name || game?.players?.[seatIndex]?.id || t('seatN', { n: seatIndex + 1 })
  }, [game?.players, roster])

  const isShowdown = game?.status === 'showdown' || (game?.status === 'finished' && showdown !== null)
  const inviteUrl = gameId
    ? `${window.location.origin}/table/${gameId}${table?.invite_code ? `?code=${table.invite_code}` : ''}`
    : ''
  const urlInviteCode = new URLSearchParams(window.location.search).get('code') ?? null

  const toCall = useMemo(() => {
    if (!game || !currentPlayer) return 0
    return Math.max(0, game.current_bet - currentPlayer.contributed)
  }, [game, currentPlayer])

  const minRaise = useMemo(() => {
    if (!game) return 0
    return game.current_bet === 0 ? game.big_blind : game.current_bet * 2
  }, [game])

  const maxBet = useMemo(() => {
    if (!game || mySeat === null) return 0
    return game.players[mySeat]?.stack ?? 0
  }, [game, mySeat])

  const betPresets = useMemo((): BetPreset[] => {
    if (!game) return []
    const cap = Math.max(maxBet, minRaise)
    const clamp = (v: number) => Math.min(cap, Math.max(minRaise, v))
    if (game.street === 'preflop') {
      return [
        { label: 'x2', amount: clamp(game.current_bet * 2) },
        { label: 'x3', amount: clamp(game.current_bet * 3) },
        { label: 'x4', amount: clamp(game.current_bet * 4) },
        { label: 'ALL', amount: maxBet },
      ].filter((p) => p.amount > 0 && p.amount <= maxBet)
    }
    const pot = game.pot_total
    return [
      { label: t('presetMin'), amount: minRaise },
      { label: '30%', amount: clamp(Math.round(pot * 0.3)) },
      { label: '50%', amount: clamp(Math.round(pot * 0.5)) },
      { label: '100%', amount: clamp(pot) },
      { label: '200%', amount: clamp(pot * 2) },
      { label: t('presetAll'), amount: maxBet },
    ].filter((p) => p.amount > 0 && p.amount <= maxBet)
  }, [game, minRaise, maxBet])

  const myHandName = useMemo(() => {
    if (mySeat === null || !game) return null
    const hand = game.players[mySeat]?.current_hand
    if (!hand) return null
    if (hand.rank) return hasTranslation(hand.rank) ? t(hand.rank) : null
    if (hand.kind && hand.ranks && hand.ranks.length === 2) {
      const key = hand.kind === 'pocket_pair' ? 'handPocketPair'
        : hand.kind === 'suited' ? 'handSuited' : 'handOffsuit'
      return t(key, { high: hand.ranks[0], low: hand.ranks[1] })
    }
    return null
  }, [game, mySeat])

  const isMyTurn = useMemo(() => {
    if (!game || mySeat === null) return false
    return game.current_player === mySeat
  }, [game, mySeat])

  const canAct = useMemo(
    () => isMyTurn && game?.status === 'in_progress' && !isSpectator,
    [game?.status, isMyTurn, isSpectator]
  )

  // ---- 手番通知音 ----
  const [turnSound, setTurnSound] = useState<TurnSoundSettings>(loadTurnSoundSettings)
  const updateTurnSound = useCallback((next: TurnSoundSettings) => {
    setTurnSound(next)
    saveTurnSoundSettings(next)
  }, [])
  const toggleTurnSound = useCallback(() => {
    // クリックの中で AudioContext を解除する（自動再生制限の回避）
    unlockTurnSound()
    updateTurnSound({ ...turnSound, enabled: !turnSound.enabled })
  }, [turnSound, updateTurnSound])
  const changeTurnSoundVolume = useCallback(
    (volume: number) => updateTurnSound({ ...turnSound, volume: clampVolume(volume) }),
    [turnSound, updateTurnSound]
  )
  // 保存済みで有効の場合、最初の操作で AudioContext を解除する
  useEffect(() => {
    if (!turnSound.enabled) return
    window.addEventListener('pointerdown', unlockTurnSound, { once: true })
    return () => window.removeEventListener('pointerdown', unlockTurnSound)
  }, [turnSound.enabled])
  useTurnSound({
    isMyTurn,
    status: game?.status,
    street: game?.street,
    isSpectator,
    enabled: turnSound.enabled,
    ready: isTurnSoundReady({ hasGame: game !== null, mySeat }),
    onPlay: () => playTurnSound(turnSound.volume),
  })

  const winnerNames = useMemo(() => {
    if (!showdown) return ''
    return (showdown.winners ?? []).map((idx) => displayName(idx)).join(', ')
  }, [displayName, showdown])

  const payoutLines = useMemo(() => {
    if (!showdown || !game) return []
    return (showdown.payouts ?? [])
      .map((amount, idx) => ({ name: displayName(idx), amount }))
      .filter((l) => l.amount > 0)
  }, [displayName, game, showdown])

  const viewMode = useMemo(() => {
    if (!currentUser) return 'auth'
    if (!gameId || !game) return 'room'
    return 'game'
  }, [currentUser, game, gameId])

  // ---- game connection ----
  const connection = useGameConnection(gameId, {
    mySeat, mySeatIndex, setMySeatIndex, isSpectator,
    setGame, acceptGame, resetActionObservation, setShowdown, setRoster,
    cardRevealEndsAtRef, streetRevealedAtRef,
  })
  const { autoRefresh, setAutoRefresh, refreshGame, refreshMembers } = connection

  // ---- navigate to lobby ----
  const navigateToLobby = () => {
    clearGameSession()
    setGame(null)
    setTable(null)
    setMySeatIndex(null)
    setRoster([])
    setLeavePending_(false)
    setShowdown(null)
    setRoomScreenMode('lobby')
    goToLobby()
  }

  // ---- leave room ----
  const leaveHook = useLeaveRoom({
    gameId, isAuthenticated: currentUser !== null,
    myName, mySeatIndex, roster, setRoster, navigateToLobby,
    gameStatus: game?.status,
  })
  const { leavePending, setLeavePending: setLeavePending_, leaveRoom } = leaveHook

  // ---- game actions ----
  const actions = useGameActions({
    gameId, mySeat, game,
    doStraddle, setDoStraddle,
    acceptGame,
    setShowdown,
    setLoading, setError, setActionAmount,
    prevIsMyTurnRef,
    refreshGame,
  })

  // ---- buy-in flow ----
  const buyIn = useBuyInFlow({
    game, mySeat, myName, gameId, table, wallet,
    cardRevealEndsAtRef,
    onRebuyConfirm: (amount) => {
      if (table?.game_type === 'offline' && mySeat !== null) {
        // オフラインリバイ: joinTable（満席チェックあり）ではなく seatOffline を使う
        void seatOffline(gameId, {
          seat_index: mySeat,
          name: myName.trim() || 'Player',
          buy_in: amount,
          invite_code: '',  // リバイ時はバックエンドで招待コードチェックをスキップ
        })
          .then(() => refreshGame(gameId))
          .catch((err) => setError(formatErrorMessage(err)))
      } else {
        void doTableJoin(gameId, myName, amount)
          .then(() => refreshGame(gameId))
          .catch((err) => setError(formatErrorMessage(err)))
      }
    },
    onRebuyCancel: () => void leaveRoom(),
  })
  const { buyInContext, setBuyInContext } = buyIn

  // ---- 初期化 ----
  useEffect(() => {
    void fetchMe()
      .then((user) => { setCurrentUser(user); setMyName(user.username) })
      .catch(() => {})
    void fetchVersion()
      .then((res) => setAppVersion(res.version))
      .catch(() => {})
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []) // mount 時のみ実行

  // URL に tableId があれば初回ロード
  useEffect(() => {
    if (!gameId) return
    void refreshGame(gameId)
    void refreshMembers(gameId)
    void refreshTable(gameId)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])  // mount 時のみ

  // isMyTurn 変化で actionAmount をリセット
  useEffect(() => {
    if (isMyTurn && !prevIsMyTurnRef.current) setActionAmount(minRaise)
    prevIsMyTurnRef.current = isMyTurn
  }, [isMyTurn, minRaise])

  // 自動ハンド開始
  useEffect(() => {
    // 開始できるかどうか（在席数を含む）は API の can_start_hand に従う。ここでは待ち時間だけを持つ
    const isAutoStartable = game?.status === 'finished' || !game?.status
    if (!game || !isAutoStartable || !game.can_start_hand) return
    const timer = window.setTimeout(
      () => void actions.startHand(undefined, undefined, { suppressError: true }),
      NEXT_HAND_DELAY_MS
    )
    return () => window.clearTimeout(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [game?.status, game?.can_start_hand, gameId])

  // ---- helpers ----
  function formatErrorMessage(err: unknown) {
    const code = err instanceof Error ? err.message : String(err)
    const codeMap: Record<string, string> = {
      insufficient_funds: t('insufficientFunds'),
      not_found:          t('errNotFound'),
      forbidden:          t('errForbidden'),
      invalid_action:     t('errInvalidAction'),
      internal_error:     t('errServerError'),
      http_400:           t('errBadRequest'),
      http_401:           t('errUnauthorized'),
      http_403:           t('errForbidden'),
      http_404:           t('errNotFound'),
      http_500:           t('errServerError'),
    }
    return codeMap[code] ?? t('errUnknown')
  }

  const refreshTable = async (id = gameId) => {
    if (!id) return null
    try {
      const { fetchTable } = await import('./api')
      const data = await fetchTable(id)
      setTable(data)
      return data
    } catch {
      setTable(null)
      return null
    }
  }

  const doTableJoin = async (tableId: string, name: string, buyInAmount: number) => {
    const result = await joinTable(tableId, name, buyInAmount)
    const assignedSeatIndex = result.assigned_seat_index
    setMySeatIndex(assignedSeatIndex)
    setRoster(mapMembers(result.members as RoomMemberApi[]))
    persistSession(tableId, { name, seatIndex: assignedSeatIndex })
    return assignedSeatIndex
  }

  const handleAuthSuccess = (user: AuthUser) => {
    setCurrentUser(user)
    setMyName(user.username)
    if (gameId) {
      void lobbyJoinWithBuyIn(gameId, table?.game_type ?? 'ring', user.username)
    }
  }

  const handleLogout = async () => {
    if (gameId && myName.trim()) {
      try {
        await leaveTable(gameId, myName.trim(), mySeatIndex)
      } catch { /* ignore */ }
    }
    try { await apiLogout() } catch { /* ignore */ }
    setCurrentUser(null)
    setMyName('')
    clearGameSession()
    setGame(null)
    setTable(null)
    setMySeatIndex(null)
    setShowdown(null)
    setBuyInContext(null)
    setShowMyPage(false)
    setRoomScreenMode('gameType')
    profile.clear()
  }

  const openMyPage = async () => {
    setShowMyPage(true)
    await refreshProfileTables()
  }

  const copyInvite = async () => {
    if (!inviteUrl) return
    try {
      await navigator.clipboard.writeText(inviteUrl)
      setInviteCopied(true)
      window.setTimeout(() => setInviteCopied(false), 1500)
    } catch { setInviteCopied(false) }
  }

  const showBuyInPopup = (
    t_: Table, id: string,
    onConfirm: (amount: number) => void,
    onCancel: () => void
  ) => {
    const effectiveMax = wallet ? Math.min(t_.max_buy_in, wallet.chip_balance) : t_.max_buy_in
    setBuyInContext({
      tableId: id,
      tableName: t_.name,
      minBuyIn: t_.min_buy_in,
      maxBuyIn: effectiveMax,
      bigBlind: t_.stake.big_blind,
      onConfirm: (amount) => { setBuyInContext(null); onConfirm(amount) },
      onCancel: () => { setBuyInContext(null); onCancel() },
    })
  }

  const createGame = async (config: CreateGameConfig): Promise<void> => {
    setLoading(true)
    setError('')
    setShowdown(null)
    setRoomScreenMode('room')
    try {
      const payload = {
        table_name: config.tableName.trim(),
        creator_name: currentUser ? undefined : myName.trim() || undefined,
        player_count: config.playerCount,
        small_blind: config.smallBlind,
        big_blind: config.bigBlind,
        ante: config.ante,
        straddle_enabled: config.straddleEnabled,
        visibility: config.visibility,
        flags: config.flags,
        game_type: config.gameType,
      }
      const data = await createTable(payload)
      if (!data.game) throw new Error('table game payload is missing')

      if (config.gameType === 'offline') {
        const tableSnapshot = data
        const hostName = myName.trim() || 'Host'
        showBuyInPopup(
          tableSnapshot, data.id,
          async (buyInAmount) => {
            setLoading(true)
            setError('')
            try {
              const result = await seatOffline(data.id, {
                seat_index: 0,
                name: hostName,
                buy_in: buyInAmount,
                invite_code: data.invite_code ?? '',
              })
              setMySeatIndex(result.seat_index)
              persistSession(data.id, { name: hostName, seatIndex: result.seat_index })
              setRoomScreenMode('room')
              goToTable(data.id)
              await refreshGame(data.id)
              await refreshMembers(data.id)
              await refreshTable(data.id)
            } catch (err) {
              setError(formatErrorMessage(err))
            } finally {
              setLoading(false)
            }
          },
          () => { setRoomScreenMode('lobby'); goToLobby() }
        )
        return
      }

      const name = myName.trim() || 'Host'

      const doJoinAndNavigate = async (buyInAmount: number) => {
        setLoading(true)
        try {
          await doTableJoin(data.id, name, buyInAmount)
          goToTable(data.id)
          if (data.game) acceptGame(data.game)
          setTable(data)
          await refreshGame(data.id)
        } catch (err) {
          setError(formatErrorMessage(err))
        } finally {
          setLoading(false)
        }
      }

      if (data.min_buy_in > 0) {
        if (wallet && wallet.chip_balance < data.min_buy_in) {
          setError(`チップが不足しています（最低バイイン: ${data.min_buy_in.toLocaleString()}）`)
          setRoomScreenMode('lobby')
          return
        }
        showBuyInPopup(data, data.id,
          (amount) => void doJoinAndNavigate(amount),
          () => setRoomScreenMode('lobby')
        )
      } else {
        await doJoinAndNavigate(0)
      }
    } catch (err) {
      setError(formatErrorMessage(err))
    } finally {
      setLoading(false)
    }
  }

  const lobbyJoinWithBuyIn = async (tableId: string, gameType = 'ring', nameOverride?: string) => {
    if (gameType === 'offline') {
      setLoading(true)
      try {
        const fetchedTable = await refreshTable(tableId)
        if (fetchedTable) setOfflineSeatTable(fetchedTable)
      } catch (err) {
        setError(formatErrorMessage(err))
      } finally {
        setLoading(false)
      }
      return
    }

    setRoomScreenMode('room')
    setTable(null)
    setShowdown(null)
    goToTable(tableId)
    await refreshGame(tableId)
    await refreshMembers(tableId)
    const fetchedTable = await refreshTable(tableId)
    const effectiveName = nameOverride?.trim() || myName.trim() || currentUser?.username?.trim() || ''
    if (!effectiveName) return

    const backToLobby = () => {
      setTable(null)
      setRoomScreenMode('lobby')
      goToLobby()
    }

    const doJoin = async (buyInAmount: number) => {
      try {
        await doTableJoin(tableId, effectiveName, buyInAmount)
      } catch (err) {
        setError(formatErrorMessage(err))
        backToLobby()
      }
    }

    if (fetchedTable && fetchedTable.min_buy_in > 0) {
      if (wallet && wallet.chip_balance < fetchedTable.min_buy_in) {
        setError(`チップが不足しています（最低バイイン: ${fetchedTable.min_buy_in.toLocaleString()}）`)
        backToLobby()
        return
      }
      showBuyInPopup(fetchedTable, tableId,
        (amount) => void doJoin(amount),
        backToLobby
      )
    } else {
      await doJoin(0)
    }
  }

  const handleOfflineSeat = (seatIndex: number, inviteCode: string) => {
    if (!offlineSeatTable) return
    const tableId = offlineSeatTable.id
    const name = myName.trim() || 'Player'
    const tableSnapshot = offlineSeatTable

    setOfflineSeatTable(null)

    showBuyInPopup(
      tableSnapshot, tableId,
      async (buyInAmount) => {
        setLoading(true)
        setError('')
        try {
          const result = await seatOffline(tableId, {
            seat_index: seatIndex,
            name,
            buy_in: buyInAmount,
            invite_code: inviteCode,
          })
          setMySeatIndex(result.seat_index)
          persistSession(tableId, { name, seatIndex: result.seat_index })
          setRoomScreenMode('room')
          goToTable(tableId)
          await refreshGame(tableId)
          await refreshMembers(tableId)
          await refreshTable(tableId)
        } catch (err) {
          setError(formatErrorMessage(err))
        } finally {
          setLoading(false)
        }
      },
      () => {
        setRoomScreenMode('lobby')
        goToLobby()
      }
    )
  }

  const handleOfflineDeclare = async (win: boolean) => {
    if (!gameId || mySeat === null) return
    setLoading(true)
    setError('')
    try {
      await apiDeclareShowdown(gameId, mySeat, win)
      await refreshGame(gameId)
    } catch (err) {
      setError(formatErrorMessage(err))
    } finally {
      setLoading(false)
    }
  }

  // ---- render ----
  return (
    <div className="app">
      {viewMode !== 'game' && (
        <div className="lobby-screen">
          <div className="lobby-panel">
            {viewMode === 'auth' && (
              <AuthScreen onAuthSuccess={handleAuthSuccess} />
            )}
            {viewMode === 'room' && roomScreenMode === 'gameType' && (
              <GameTypeScreen
                currentUser={currentUser}
                onOpenMyPage={() => void openMyPage()}
                onSelectRing={() => setRoomScreenMode('lobby')}
                appVersion={appVersion}
              />
            )}
            {viewMode === 'room' && roomScreenMode === 'room' && (
              <RoomScreen
                loading={loading}
                error={error}
                onCreateGame={createGame}
                currentUser={currentUser}
                onOpenMyPage={() => void openMyPage()}
                onBack={() => setRoomScreenMode('lobby')}
                appVersion={appVersion}
              />
            )}
            {viewMode === 'room' && roomScreenMode === 'lobby' && (
              <LobbyScreen
                currentUser={currentUser}
                onOpenMyPage={() => void openMyPage()}
                onJoinRoom={(id, gt) => lobbyJoinWithBuyIn(id, gt)}
                onCreateTable={() => setRoomScreenMode('room')}
                onBack={() => setRoomScreenMode('gameType')}
                appVersion={appVersion}
              />
            )}
          </div>
        </div>
      )}
      {viewMode === 'game' && game?.id === gameId && (
        <GameScreen
          game={game}
          bubbleActions={bubbleActions}
          showdown={showdown}
          isShowdown={isShowdown ?? false}
          mySeat={mySeat}
          mySeatIndex={mySeatIndex}
          isSpectator={isSpectator}
          roster={roster}
          autoRefresh={autoRefresh}
          setAutoRefresh={setAutoRefresh}
          actionAmount={actionAmount}
          setActionAmount={setActionAmount}
          loading={loading}
          error={error}
          inviteCopied={inviteCopied}
          leavePending={leavePending}
          toCall={toCall}
          minRaise={minRaise}
          maxBet={maxBet}
          betPresets={betPresets}
          myHandName={myHandName}
          currentPlayer={currentPlayer}
          canAct={canAct}
          winnerNames={winnerNames}
          payoutLines={payoutLines}
          displayName={displayName}
          onCopyInvite={() => void copyInvite()}
          onOpenMyPage={() => void openMyPage()}
          onLeaveRoom={leaveRoom}
          onSendAction={(type, amount) => void actions.sendAction(type, amount)}
          doStraddle={doStraddle}
          onToggleStraddle={actions.toggleStraddle}
          turnSoundEnabled={turnSound.enabled}
          turnSoundVolume={turnSound.volume}
          onToggleTurnSound={toggleTurnSound}
          onChangeTurnSoundVolume={changeTurnSoundVolume}
          table={table}
          onOfflineWin={(win) => void handleOfflineDeclare(win)}
        />
      )}
      {offlineSeatTable && (
        <OfflineSeatPopup
          table={offlineSeatTable}

          prefilledCode={urlInviteCode}
          onConfirm={(seatIndex, inviteCode) => handleOfflineSeat(seatIndex, inviteCode)}
          onCancel={() => setOfflineSeatTable(null)}
        />
      )}
      {buyInContext && (
        <BuyInPopup
          tableName={buyInContext.tableName}
          minBuyIn={buyInContext.minBuyIn}
          maxBuyIn={buyInContext.maxBuyIn}
          bigBlind={buyInContext.bigBlind}
          onConfirm={buyInContext.onConfirm}
          onCancel={buyInContext.onCancel}
        />
      )}
      {showMyPage && currentUser && (
        <MyPagePanel
          currentUser={currentUser}
          tables={profileTables}
          history={profileHistory}
          wallet={wallet}
          walletLedger={walletLedger}
          currentTableId={gameId}
          loading={profileLoading}
          error={profileError}
          onClose={() => setShowMyPage(false)}
          onLogout={() => void handleLogout()}
          onUpdateUser={(user) => { setCurrentUser(user); setMyName(user.username) }}
          onClaimDailyBonus={() => void handleClaimDailyBonus()}
        />
      )}
    </div>
  )
}

export default App
