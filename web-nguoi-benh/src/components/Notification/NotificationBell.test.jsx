import { act, fireEvent, render, screen } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import NotificationBell from './NotificationBell';

const mocks = vi.hoisted(() => ({
    getNotifications: vi.fn(),
    markAsRead: vi.fn(),
    subscribe: vi.fn(),
}));
vi.mock('../../contexts/AuthContext', () => ({ useAuth: () => ({ user: { id: 7 } }) }));
vi.mock('../../services/notificationService', () => ({ default: mocks }));
vi.mock('../../services/websocketService', () => ({
    default: { isConnected: () => true, connect: vi.fn(), listen: (destination, _purpose, callback) => mocks.subscribe(destination, callback) },
}));

it('keeps realtime arrivals during the initial load and sorts unique items by time then ID', async () => {
    let receive;
    let finishLoad;
    mocks.subscribe.mockImplementation((_, callback) => {
        receive = callback;
        return vi.fn();
    });
    mocks.getNotifications.mockReturnValue(new Promise(resolve => { finishLoad = resolve; }));
    const item = (id, hour, isUserRead = true) => ({
        id, time: `2026-11-09T${hour}:00:00`, isUserRead, title: `Item ${id}`,
    });
    const push = notification => receive({ body: JSON.stringify(notification) });
    const view = render(<NotificationBell />);
    fireEvent.click(screen.getByTitle('Unread count: 0'));
    await act(async () => {
        push(item(4, '12', false));
        push(item(4, '12', false));
        finishLoad({ data: { notifications: [item(9, '07'), item(2, '10'), item(3, '10'), item(2, '10')], unreadCount: 0 } });
    });
    const titles = () => [...view.container.querySelectorAll('.notification-title')].map(node => node.textContent);
    expect(titles()).toEqual(['Item 4', 'Item 3', 'Item 2', 'Item 9']);
    act(() => {
        push(item(10, '08'));
        push(item(4, '12', false));
        push(item(5, '13', false));
    });
    expect(titles()).toEqual(['Item 5', 'Item 4', 'Item 3', 'Item 2', 'Item 10', 'Item 9']);
    expect(screen.getByTitle('Unread count: 2')).toBeTruthy();
    expect(mocks.markAsRead).not.toHaveBeenCalled();
});
