// 手番通知サウンド。判定は純関数、再生は Web Audio API で合成する（音源ファイルなし）。

export const TURN_SOUND_KEY = 'mapoker_turn_sound'

export type TurnSoundSettings = { enabled: boolean; volume: number }

export const DEFAULT_TURN_SOUND_SETTINGS: TurnSoundSettings = { enabled: false, volume: 0.5 }

/** 手番通知の対象状態か（自分の手番 && 進行中 && 観戦でない） */
export function isTurnSoundActive(args: { isMyTurn: boolean; status: string | undefined; isSpectator: boolean }): boolean {
  return args.isMyTurn && args.status === 'in_progress' && !args.isSpectator
}

// null は未初期化。seenStreets が null なら通知対象外。
export type TurnSoundObservation = { seenStreets: readonly string[] | null } | null

export function observeTurnSound(
  previous: TurnSoundObservation,
  { ready, active, enabled, street }: {
    ready: boolean
    active: boolean
    enabled: boolean
    street: string | undefined
  },
): { next: TurnSoundObservation; shouldPlay: boolean } {
  if (!ready) return { next: null, shouldPlay: false }
  if (!active) return { next: { seenStreets: null }, shouldPlay: false }

  const seenStreets = previous?.seenStreets ?? []
  const isNewStreet = street !== undefined && !seenStreets.includes(street)
  return {
    next: { seenStreets: isNewStreet ? [...seenStreets, street] : seenStreets },
    shouldPlay: enabled && previous !== null
      && (previous.seenStreets === null || (seenStreets.length > 0 && isNewStreet)),
  }
}

/** 最初の観測を「記録のみ」にできる状態か。game と自席の両方が確定するまで待つ */
export function isTurnSoundReady(args: { hasGame: boolean; mySeat: number | null }): boolean {
  return args.hasGame && args.mySeat !== null
}

export function clampVolume(v: number): number {
  return Math.min(1, Math.max(0, v))
}

export function loadTurnSoundSettings(): TurnSoundSettings {
  try {
    const raw = localStorage.getItem(TURN_SOUND_KEY)
    if (!raw) return { ...DEFAULT_TURN_SOUND_SETTINGS }
    const parsed: unknown = JSON.parse(raw)
    if (typeof parsed !== 'object' || parsed === null) return { ...DEFAULT_TURN_SOUND_SETTINGS }
    const { enabled, volume } = parsed as Record<string, unknown>
    return {
      enabled: typeof enabled === 'boolean' ? enabled : DEFAULT_TURN_SOUND_SETTINGS.enabled,
      volume: typeof volume === 'number' && Number.isFinite(volume) ? clampVolume(volume) : DEFAULT_TURN_SOUND_SETTINGS.volume,
    }
  } catch {
    return { ...DEFAULT_TURN_SOUND_SETTINGS }
  }
}

export function saveTurnSoundSettings(settings: TurnSoundSettings): void {
  try {
    localStorage.setItem(TURN_SOUND_KEY, JSON.stringify({ enabled: settings.enabled, volume: clampVolume(settings.volume) }))
  } catch {
    // 保存できなくてもゲーム操作は妨げない
  }
}

let audioContext: AudioContext | null = null

function getContext(): AudioContext | null {
  if (audioContext) return audioContext
  const Ctor = typeof window !== 'undefined' ? window.AudioContext : undefined
  if (!Ctor) return null
  try {
    audioContext = new Ctor()
  } catch {
    return null
  }
  return audioContext
}

/** ユーザー操作の中で呼び、自動再生制限を解除する */
export function unlockTurnSound(): void {
  const ctx = getContext()
  if (ctx && ctx.state === 'suspended') void ctx.resume().catch(() => {})
}

/** 短い 2 音を鳴らす。コンテキストが running でなければ何もしない。例外は握りつぶす */
export function playTurnSound(volume: number, ctx: AudioContext | null = getContext()): void {
  try {
    if (!ctx || ctx.state !== 'running') return
    const gain = ctx.createGain()
    const level = clampVolume(volume)
    const now = ctx.currentTime
    gain.gain.setValueAtTime(level, now)
    gain.gain.exponentialRampToValueAtTime(0.001, now + 0.3)
    gain.connect(ctx.destination)
    for (const [offset, freq] of [[0, 880], [0.15, 1175]] as const) {
      const osc = ctx.createOscillator()
      osc.type = 'sine'
      osc.frequency.value = freq
      osc.connect(gain)
      osc.start(now + offset)
      osc.stop(now + offset + 0.15)
    }
  } catch {
    // 再生失敗はゲーム操作に影響させない
  }
}
