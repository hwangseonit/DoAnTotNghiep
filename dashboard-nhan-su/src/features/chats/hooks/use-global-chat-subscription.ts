import { useEffect, useCallback, useRef } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useUnreadStore } from '@/stores/unread-store'
import { useAuthStore } from '@/stores/auth-store'
import { UserRole } from '@/types/auth'
import { fetchConversations } from '../api/chat'
import { wsClient } from '@/lib/websocket-client'
import { useActiveConversationStore } from '@/stores/active-conversation-store'
import type { Message } from '../types'

/**
 * Global hook to track unread messages across all conversations
 * This should be used at the app root level (e.g., in _authenticated layout)
 * so that unread counts are tracked even when user is not on the chat page
 * 
 * IMPORTANT: This also updates messages cache for conversations that are NOT currently open
 * to ensure messages are visible when switching conversations
 */
export function useGlobalChatSubscription() {
  const { user } = useAuthStore()
  const { addUnreadMessage, setUnreadCount, getUnreadCount } = useUnreadStore()
  const queryClient = useQueryClient()

  // Only fetch conversations for LE_TAN role
  const { data: conversations } = useQuery({
    queryKey: ['conversations'],
    queryFn: fetchConversations,
    staleTime: 30000,
    retry: 2,
    enabled: user?.role === UserRole.LE_TAN,
  })

  // Sync initial unread status from conversations API
  useEffect(() => {
    if (conversations && conversations.length > 0) {
      conversations.forEach((conv) => {
        if (conv.newMessage) {
          const currentUnread = getUnreadCount(conv.id)
          if (currentUnread === 0) {
            console.log(`🌍 [Global] Syncing unread for conversation ${conv.id}`)
            setUnreadCount(conv.id, 1)
          }
        }
      })
    }
  }, [conversations, getUnreadCount, setUnreadCount])

  // Subscribe to active conversation id so we can avoid showing unread for the one user is currently viewing
  const activeConversationId = useActiveConversationStore((s) => s.activeConversationId)

  // Callback for handling new messages (đọc qua ref để đổi phòng đang mở KHÔNG làm hủy/đăng ký lại mọi phòng)
  const handleNewMessage = useCallback(
    (conversationId: number, message: Message) => {
      // If the user is currently viewing this conversation, do NOT add unread notification
      const isActive = activeConversationId && activeConversationId === conversationId
      if (!isActive) {
        addUnreadMessage(conversationId, message.sentTime)
      }

      // Update messages cache for this conversation so messages are available when opening
      queryClient.setQueryData(['messages', conversationId], (oldData: any) => {
        if (!oldData) {
          return { messages: [message], hasMoreOld: false, totalUnread: 1, lastReadId: null, totalMessage: 1 }
        }
        const existsById = oldData.messages.some((msg: any) => msg.id === message.id)
        if (existsById) {
          return oldData
        }
        return {
          ...oldData,
          messages: [...oldData.messages, message],
          totalMessage: (oldData.totalMessage || 0) + 1,
        }
      })

      // Invalidate conversations list to update last message preview
      queryClient.invalidateQueries({ queryKey: ['conversations'] })
    },
    [addUnreadMessage, queryClient, activeConversationId]
  )
  const handlerRef = useRef(handleNewMessage)
  useEffect(() => {
    handlerRef.current = handleNewMessage
  }, [handleNewMessage])

  // CHATBOT-HISTORY-FIX5: đăng ký nền (mục đích 'nen') cho mọi phòng — đồng bộ, theo TẬP id phòng (không theo đối tượng danh sách
  // đổi mỗi lần có tin), hàm dọn luôn hủy được (kể cả đăng ký đang chờ khi socket đang kết nối lại). Đổi phiên → luồng kết thúc
  // phiên dùng chung dọn mọi đăng ký ở websocket-client.
  const isLeTan = user?.role === UserRole.LE_TAN
  const idsKey = isLeTan ? (conversations ?? []).map((c) => c.id).join(',') : ''
  useEffect(() => {
    if (!idsKey) {
      return
    }
    const unsubscribers = idsKey.split(',').map((id) => {
      const convId = Number(id)
      return wsClient.subscribeToChatConversation(convId, (message: Message) => handlerRef.current(convId, message), 'nen')
    })
    wsClient.connect().catch((error: Error) => console.error('🌍 [Global] Failed to connect:', error?.message || 'error'))
    console.log(`🌍 [Global] Listening to ${unsubscribers.length} conversations`)
    return () => {
      unsubscribers.forEach((unsubscribe) => unsubscribe())
    }
  }, [idsKey])
}
