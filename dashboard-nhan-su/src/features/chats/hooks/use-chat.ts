import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef } from 'react'
import { useToast } from '@/hooks/use-toast'
import {
  fetchConversations,
  fetchMessages,
  fetchMoreMessages,
} from '../api/chat'
import { uploadChatImages } from '../api/upload'
import { wsClient } from '@/lib/websocket-client'
import type { Message } from '../types'
import type { Conversation } from '../types'

export function useConversations() {
  return useQuery({
    queryKey: ['conversations'],
    queryFn: fetchConversations,
    staleTime: 30000,
    refetchOnMount: 'always',
    refetchOnWindowFocus: 'always',
    refetchInterval: 30000,
    retry: 2,
  })
}

export function useMessages(conversationId: number | null) {
  return useQuery({
    queryKey: ['messages', conversationId],
    queryFn: () => fetchMessages(conversationId!),
    enabled: !!conversationId,
    staleTime: 10000,
    retry: 2,
  })
}

export function useLoadMoreMessages() {
  const queryClient = useQueryClient()
  const { toast } = useToast()

  return useMutation({
    mutationFn: ({
      conversationId,
      beforeId,
    }: {
      conversationId: number
      beforeId: number
    }) => fetchMoreMessages(conversationId, beforeId),
    onSuccess: (data, variables) => {
      queryClient.setQueryData(
        ['messages', variables.conversationId],
        (oldData: any) => {
          if (!oldData) return data
          return {
            ...data,
            messages: [...data.messages, ...oldData.messages],
          }
        }
      )
    },
    onError: (error) => {
      console.error('Failed to load more messages:', error)
      toast({
        title: 'Lỗi',
        description: 'Không thể tải thêm tin nhắn',
        variant: 'destructive',
      })
    },
  })
}

export function useUploadChatImages() {
  const { toast } = useToast()

  return useMutation({
    mutationFn: uploadChatImages,
    onError: (error) => {
      console.error('Upload error:', error)
      toast({
        title: 'Lỗi',
        description: 'Không thể tải ảnh lên',
        variant: 'destructive',
      })
    },
  })
}

export function useSendMessage() {
  const { toast } = useToast()

  return useMutation({
    mutationFn: async ({
      conversationId,
      senderId,
      message,
      urls,
      token,
    }: {
      conversationId: number
      senderId: number
      message: string
      urls: string[]
      token: string
    }) => {
      if (!wsClient.isConnected()) {
        await wsClient.connect()
      }
      const sentTime = new Date().toISOString()
      wsClient.sendChatMessage({
        conversationId,
        senderId,
        message,
        sentTime,
        urls,
      }, token)
      return { conversationId, senderId, message, sentTime, urls }
    },
    onSuccess: () => {
      // No optimistic update - rely on WebSocket to add the message
      // CHATBOT-HISTORY-FIX5: không log nội dung tin/URL đính kèm
    },
    onError: (error) => {
      console.error('Failed to send message:', (error as Error)?.message || 'error')
      toast({
        title: 'Lỗi',
        description: 'Không thể gửi tin nhắn',
        variant: 'destructive',
      })
    },
  })
}

/**
 * CHATBOT-HISTORY-FIX5: đăng ký phòng đang mở (mục đích 'phong').
 * Đăng ký ĐỒNG BỘ (khi socket chưa kết nối/đang kết nối lại thì là đăng ký đang chờ) để hàm dọn của effect luôn hủy được
 * — rời phòng lúc đang kết nối lại không còn để lại đăng ký của phòng đã rời. Không log nội dung tin.
 */
export function useChatSubscription(
  conversationId: number | null,
  enabled: boolean,
  onMessageReceived?: (message: Message) => void
) {
  const queryClient = useQueryClient()
  const callbackRef = useRef(onMessageReceived)

  // Keep callback ref up to date
  useEffect(() => {
    callbackRef.current = onMessageReceived
  }, [onMessageReceived])

  useEffect(() => {
    if (!enabled || !conversationId) {
      return
    }

    const unsubscribe = wsClient.subscribeToChatConversation(conversationId, (message: Message) => {
      // Call callback if provided (for unread tracking)
      if (callbackRef.current) {
        callbackRef.current(message)
      }

      queryClient.setQueryData(['messages', conversationId], (oldData: any) => {
        if (!oldData) {
          return { messages: [message], hasMoreOld: false }
        }

        // First, check if message already exists by server id
        const existsById = oldData.messages.some((msg: any) => msg.id === message.id)
        if (existsById) {
          return oldData
        }

        // Some messages are optimistically added with a temporary id (e.g. Date.now())
        // Detect optimistic message by matching senderId + sentTime (stable client-generated value)
        const optIndex = oldData.messages.findIndex((msg: any) =>
          msg.sentTime === message.sentTime && msg.senderId === message.senderId
        )

        if (optIndex !== -1) {
          // Replace optimistic message with authoritative server message
          const newMessages = [...oldData.messages]
          newMessages[optIndex] = message
          return {
            ...oldData,
            messages: newMessages,
          }
        }

        // Otherwise append as new message
        return {
          ...oldData,
          messages: [...oldData.messages, message],
        }
      })

      // Update conversations list to show latest message
      queryClient.invalidateQueries({ queryKey: ['conversations'] })
    }, 'phong')

    // bảo đảm có kết nối; lỗi chỉ log mã đã lọc
    wsClient.connect().catch((error: Error) => console.error('Failed to connect chat WebSocket:', error?.message || 'error'))

    return unsubscribe
  }, [conversationId, enabled, queryClient])
}

/**
 * Hook to subscribe to ALL conversations for unread tracking (mục đích 'nen-danh-sach'; hiện chưa có nơi dùng —
 * theo dõi toàn cục do useGlobalChatSubscription đảm nhận).
 */
export function useAllConversationsSubscription(
  conversations: Conversation[] | undefined,
  currentConversationId: number | null,
  onNewMessage: (conversationId: number, message: Message) => void
) {
  const queryClient = useQueryClient()
  const callbackRef = useRef(onNewMessage)
  const currentRef = useRef(currentConversationId)

  useEffect(() => {
    callbackRef.current = onNewMessage
    currentRef.current = currentConversationId
  }, [onNewMessage, currentConversationId])

  const idsKey = (conversations ?? []).map((c) => c.id).join(',')

  useEffect(() => {
    if (!idsKey) {
      return
    }
    const unsubscribers = idsKey.split(',').map((id) => {
      const convId = Number(id)
      return wsClient.subscribeToChatConversation(convId, (message: Message) => {
        if (convId !== currentRef.current) {
          callbackRef.current(convId, message)
        }
        queryClient.invalidateQueries({ queryKey: ['conversations'] })
      }, 'nen-danh-sach')
    })
    wsClient.connect().catch((error: Error) => console.error('❌ Failed to connect WebSocket:', error?.message || 'error'))
    return () => unsubscribers.forEach((unsubscribe) => unsubscribe())
  }, [idsKey, queryClient])
}
