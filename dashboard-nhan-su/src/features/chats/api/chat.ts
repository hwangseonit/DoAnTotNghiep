import { get } from '@/lib/api-client'
import {
  type ApiResponse,
  type Conversation,
  type MessageHistoryResponse,
  type LoadMoreMessagesResponse,
} from '../types'

/**
 * Type guard for checking if value is a record
 */
function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

/**
 * Type guard for Conversation
 */
function isConversation(value: unknown): value is Conversation {
  if (!isRecord(value)) return false
  return (
    typeof value.id === 'number' &&
    typeof value.patientName === 'string' &&
    typeof value.responder === 'string' &&
    typeof value.newMessage === 'boolean'
  )
}

/**
 * Type guard for MessageHistoryResponse
 */
function isMessageHistoryResponse(
  value: unknown
): value is MessageHistoryResponse {
  if (!isRecord(value)) return false
  return (
    Array.isArray(value.messages) &&
    typeof value.lastReadId === 'number' &&
    typeof value.totalUnread === 'number' &&
    typeof value.totalMessage === 'number' &&
    typeof value.hasMoreOld === 'boolean'
  )
}

/**
 * Fetch all conversations for the current user
 * GET /api/conversations
 */
export async function fetchConversations(): Promise<Conversation[]> {
  try {
    const response = await get<ApiResponse<Conversation[]>>('/conversations')

    const { data } = response

    // Handle direct array response
    if (Array.isArray(data)) {
      console.log('🔵 [fetchConversations] Direct array response, length:', data.length)
      const filtered = data.filter(isConversation)
      console.log('🔵 [fetchConversations] After filter:', filtered.length)
      return filtered
    }

    // Handle wrapped response {data: [...]}
    if (isRecord(data)) {
      console.log('🔵 [fetchConversations] Wrapped response, checking data.data...')
      const rawData = data.data
      console.log('🔵 [fetchConversations] rawData is array?', Array.isArray(rawData))
      if (Array.isArray(rawData)) {
        console.log('🔵 [fetchConversations] rawData length:', rawData.length)
        const filtered = rawData.filter(isConversation)
        console.log('🔵 [fetchConversations] After filter:', filtered.length)
        return filtered
      }
    }

    console.warn('⚠️ [fetchConversations] Unexpected response structure') // FIX5: không log dữ liệu hội thoại/người bệnh
    return []
  } catch (error) {
    console.error('❌ [fetchConversations] Error:', (error as Error)?.message || 'error')
    throw error
  }
}

/**
 * Fetch message history for a conversation
 * GET /api/conversations/{id}/messages
 */
export async function fetchMessages(
  conversationId: number
): Promise<MessageHistoryResponse> {
  try {
    const response = await get<ApiResponse<MessageHistoryResponse>>(
      `/conversations/${conversationId}/messages`
    )

    const { data } = response

    // Handle direct response
    if (isMessageHistoryResponse(data)) {
      return data
    }

    // Handle wrapped response {data: {...}}
    if (isRecord(data) && isMessageHistoryResponse(data.data)) {
      return data.data
    }

    console.warn('⚠️ [fetchMessages] Unexpected response structure') // FIX5: không log nội dung tin
    return {
      messages: [],
      lastReadId: 0,
      totalUnread: 0,
      totalMessage: 0,
      hasMoreOld: false,
    }
  } catch (error) {
    console.error('❌ [fetchMessages] Error:', (error as Error)?.message || 'error')
    throw error
  }
}

/**
 * Load more old messages
 * GET /api/conversations/{id}/messages/more?beforeId={messageId}
 */
export async function fetchMoreMessages(
  conversationId: number,
  beforeId: number
): Promise<LoadMoreMessagesResponse> {
  try {
    const response = await get<ApiResponse<LoadMoreMessagesResponse>>(
      `/conversations/${conversationId}/messages/more?beforeId=${beforeId}`
    )

    const { data } = response

    // Handle direct response
    if (isMessageHistoryResponse(data)) {
      return data
    }

    // Handle wrapped response {data: {...}}
    if (isRecord(data) && isMessageHistoryResponse(data.data)) {
      return data.data
    }

    console.warn('⚠️ [fetchMoreMessages] Unexpected response structure') // FIX5: không log nội dung tin
    return {
      messages: [],
      lastReadId: 0,
      totalUnread: 0,
      totalMessage: 0,
      hasMoreOld: false,
    }
  } catch (error) {
    console.error('❌ [fetchMoreMessages] Error:', (error as Error)?.message || 'error')
    throw error
  }
}
