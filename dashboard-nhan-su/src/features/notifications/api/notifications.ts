import { get, post } from '@/lib/api-client'
import type { NotificationsResponse } from '../types'

/**
 * Fetch all notifications for the current admin user
 * GET /api/users/notifications
 */
export async function fetchNotifications(): Promise<NotificationsResponse> {
    const { data } = await get<NotificationsResponse>('/users/notifications')
    if (!data.data) return data
    const unique = new Map((data.data.notifications ?? []).map(item => [String(item.id), item]))
    // The API sends ISO LocalDateTime. Keep the full fractional-second precision.
    const notifications = [...unique.values()].sort((a, b) =>
        (b.time ?? '').localeCompare(a.time ?? '') || b.id - a.id
    )
    return { ...data, data: { ...data.data, notifications } }
}

/**
 * Mark all notifications as read for admin
 * POST /api/users/notifications/mark-as-read
 */
export async function markNotificationsAsRead(): Promise<void> {
    await post('/users/notifications/mark-as-read', {})
}
