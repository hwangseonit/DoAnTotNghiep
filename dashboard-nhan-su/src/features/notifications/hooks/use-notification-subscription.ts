import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { wsClient } from '@/lib/websocket-client'
import { useAuthStore } from '@/stores/auth-store'
import type { Notification } from '../types'

/**
 * Hook to subscribe to real-time notifications via WebSocket
 * Automatically connects and subscribes when user is authenticated
 */
export function useNotificationSubscription() {
    const queryClient = useQueryClient()
    const { user } = useAuthStore()

    // CHATBOT-HISTORY-FIX5: đăng ký đồng bộ (đang chờ nếu chưa kết nối) để hàm dọn luôn hủy được; không log đối tượng thông báo
    useEffect(() => {
        if (!user?.id) {
            return
        }

        const unsubscribe = wsClient.subscribeToNotifications(user.id, (notification: Notification) => {
            // IMPORTANT: Invalidate and refetch immediately
            queryClient.invalidateQueries({
                queryKey: ['notifications'],
                refetchType: 'active' // Force refetch active queries
            })

            // Also refetch to ensure fresh data
            queryClient.refetchQueries({
                queryKey: ['notifications'],
                type: 'active'
            })

            // Optional: Show browser notification (if permission granted)
            if ('Notification' in window && Notification.permission === 'granted') {
                new Notification('Thông báo mới', {
                    body: notification.title,
                    icon: '/favicon.ico',
                })
            }
        })

        if (!wsClient.isConnected()) {
            wsClient.connect().catch((error: Error) => console.error('❌ [Notifications] Failed to connect:', error?.message || 'error'))
        }

        return unsubscribe
    }, [user?.id, queryClient])
}

/**
 * Request browser notification permission
 * Call this once when app starts or user enables notifications
 */
export async function requestNotificationPermission() {
    if (!('Notification' in window)) {
        console.log('⚠️ [Notifications] Browser does not support notifications')
        return false
    }

    if (Notification.permission === 'granted') {
        return true
    }

    if (Notification.permission !== 'denied') {
        const permission = await Notification.requestPermission()
        return permission === 'granted'
    }

    return false
}
