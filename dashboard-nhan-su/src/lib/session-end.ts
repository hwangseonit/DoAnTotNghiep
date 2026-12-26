import { queryClient } from '@/lib/query-client'
import { clearAuthData } from '@/lib/auth-storage'
import { wsClient } from '@/lib/websocket-client'
import { useUnreadStore } from '@/stores/unread-store'
import { useActiveConversationStore } from '@/stores/active-conversation-store'
import { tangPhien } from '@/lib/session-generation'

/**
 * CHATBOT-HISTORY-FIX5: luồng kết thúc phiên DÙNG CHUNG của dashboard — mọi nút đăng xuất (qua auth-store.logout),
 * phiên hết hạn 401 và đổi tài khoản đều gọi hàm này:
 * đóng socket của phiên cũ + xóa mọi đăng ký WebSocket (đang hoạt động lẫn đang chờ), xóa cache React Query (hội thoại, tin nhắn…),
 * xóa số tin chưa đọc (được lưu bền trong localStorage) và phòng đang mở, xóa token/người dùng đã lưu.
 */
export function endClientSession(): void {
  tangPhien()
  wsClient.endSession()
  queryClient.cancelQueries()
  queryClient.clear()
  useUnreadStore.setState({ unreadMap: new Map() })
  useActiveConversationStore.getState().clearActiveConversation()
  clearAuthData()
}
