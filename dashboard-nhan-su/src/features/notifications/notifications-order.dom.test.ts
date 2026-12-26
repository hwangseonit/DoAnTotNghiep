import { createElement, type ReactNode } from 'react'
import { act, renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { expect, it, vi } from 'vitest'
import { fetchNotifications as fetchAdminNotifications } from '../admin-notifications/api/notifications'
import { useNotificationSubscription } from './hooks/use-notification-subscription'
import { useNotifications } from './hooks/use-notifications'

const mocks = vi.hoisted(() => ({ get: vi.fn(), subscribe: vi.fn() }))
vi.mock('@/lib/api-client', () => ({ get: mocks.get }))
vi.mock('@/stores/auth-store', () => ({ useAuthStore: () => ({ user: { id: 7 } }) }))
vi.mock('@/lib/websocket-client', () => ({
    wsClient: { isConnected: () => true, subscribeToNotifications: mocks.subscribe },
}))

it('sorts the inbox initially and after the realtime refetch without changing unread count', async () => {
    let receive: (event: { title: string }) => void = () => { throw new Error('Not subscribed') }
    mocks.subscribe.mockImplementation((_, callback) => {
        receive = callback
        return vi.fn()
    })
    const row = (id: number, time: string) => ({ id, time })
    const early = row(9, '2026-11-08T08:00:00')
    const same = row(2, '2026-11-09T08:00:00')
    const laterId = row(3, same.time)
    const newest = row(1, '2026-11-09T09:00:00')
    let items = [early, same, laterId, same]
    mocks.get.mockImplementation(async () => ({
        data: { data: { notifications: items, unreadCount: 4 } },
    }))
    const client = new QueryClient()
    const { result, unmount } = renderHook(() => {
        useNotificationSubscription()
        return useNotifications()
    }, {
        wrapper: ({ children }: { children: ReactNode }) =>
            createElement(QueryClientProvider, { client }, children),
    })
    await waitFor(() => expect(result.current.data?.data.notifications.map(item => item.id)).toEqual([3, 2, 9]))
    items = [early, newest, same, laterId, newest]
    act(() => receive({ title: 'New' }))
    await waitFor(() => expect(result.current.data?.data.notifications.map(item => item.id)).toEqual([1, 3, 2, 9]))
    expect(result.current.data?.data.unreadCount).toBe(4)
    unmount()
    client.clear()
})

it('requests both sort fields from the server before slicing admin pages', async () => {
    mocks.get.mockResolvedValueOnce({ data: { data: { content: [] } } })
    await fetchAdminNotifications({ page: 1, size: 10 })
    const [url, options] = mocks.get.mock.lastCall!
    expect(url).toBe('/notifications')
    expect([...options.params.entries()]).toEqual([
        ['page', '1'], ['size', '10'], ['sort', 'time,desc'], ['sort', 'id,desc'],
    ])
})
