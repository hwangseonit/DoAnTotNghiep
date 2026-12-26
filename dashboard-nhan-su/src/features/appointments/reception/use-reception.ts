import { useEffect, useMemo, useSyncExternalStore } from 'react'
import { useAuthStore } from '@/stores/auth-store'
import { receptionApi } from '../api/reception'
import {
  createReceptionController,
  type ReceptionController,
  type ReceptionSnapshot,
} from './reception-flow'
import { receptionRegistryFor } from './registry'

/**
 * Bọc controller tiếp nhận cho React. Trạng thái POST (pending/uncertain) nằm trong registry của trang theo tài khoản
 * đăng nhập, không theo vòng đời component: unmount chỉ đóng phiên hiển thị (bỏ cập nhật UI muộn), không xóa trạng
 * thái request. Tải lại toàn trang thì registry mất (giới hạn: chỉ là bộ nhớ trang).
 */
export function useReception(): { snapshot: ReceptionSnapshot; controller: ReceptionController } {
  const userId = useAuthStore((state) => state.user?.id ?? null)
  const controller = useMemo(
    () => createReceptionController(receptionApi, receptionRegistryFor(userId)),
    [userId],
  )
  const snapshot = useSyncExternalStore(controller.subscribe, controller.getSnapshot)

  useEffect(() => {
    const disconnect = controller.connect()
    return () => {
      disconnect()
      controller.close()
    }
  }, [controller])

  return { snapshot, controller }
}
