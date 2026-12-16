import { Client } from '@stomp/stompjs'
import { fetchCsrfHeaders } from './api'
import type { IMessage } from '@stomp/stompjs'
import type { CurrentHand } from './types'

export interface GameBroadcastPayload {
  game: unknown
  streetRevealedAt: string | null
}

export interface MembersBroadcastPayload {
  tableId: string
  members: unknown[]
}

export interface HoleCardsPayload {
  tableId: string
  seatIndex: number
  hole: string[]
  current_hand?: CurrentHand | null
}

export function createStompClient(): Client {
  const wsProtocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  const brokerURL = `${wsProtocol}//${window.location.host}/ws/websocket`
  const client = new Client({
    brokerURL,
    reconnectDelay: 3000,
    beforeConnect: async () => { client.connectHeaders = await fetchCsrfHeaders() },
  })
  return client
}

export function subscribeGame(
  client: Client,
  tableId: string,
  onMessage: (payload: GameBroadcastPayload) => void
): void {
  client.subscribe(`/topic/tables/${tableId}/game`, (msg: IMessage) => {
    onMessage(JSON.parse(msg.body) as GameBroadcastPayload)
  })
}

export function subscribeMembers(
  client: Client,
  tableId: string,
  onMessage: (payload: MembersBroadcastPayload) => void
): void {
  client.subscribe(`/topic/tables/${tableId}/members`, (msg: IMessage) => {
    onMessage(JSON.parse(msg.body) as MembersBroadcastPayload)
  })
}

export function subscribeHoleCards(
  client: Client,
  onMessage: (payload: HoleCardsPayload) => void
): void {
  client.subscribe('/user/queue/hole-cards', (msg: IMessage) => {
    onMessage(JSON.parse(msg.body) as HoleCardsPayload)
  })
}
