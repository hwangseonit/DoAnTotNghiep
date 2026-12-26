import { useEffect } from 'react'
import { wsClient } from '@/lib/websocket-client'
import type { ReceptionResult } from './lib'
import { backendTarget, refreshD8 } from './store'

export function useLivePackageProgress(records: ReceptionResult[], staffUserId: number | null) {
  const recordKeys = records.filter((record) => record.steps.some((step) => step.room !== undefined))
    .map((record) => record.recordId).sort((a, b) => a - b).join(',')

  useEffect(() => {
    if (!staffUserId || !recordKeys || !backendTarget || !wsClient.matchesOrigin(backendTarget.origin)) return
    let timeout: number | undefined
    const scheduleRefresh = () => {
      if (timeout !== undefined) return
      timeout = window.setTimeout(() => {
        timeout = undefined
        refreshD8()
      }, 80)
    }
    const subscriptions = recordKeys.split(',').map(Number).map((recordId) => (
      wsClient.listen(`/topic/package-records/${recordId}`, 'tien-trinh-goi', (message) => {
        try {
          const event = JSON.parse(message.body)
          if (event?.recordId === recordId && ['STEPS_CREATED', 'STEP_CHANGED', 'RECORD_CONCLUDED'].includes(event.event)) {
            scheduleRefresh()
          }
        } catch {
          // Bỏ qua thông điệp không hợp lệ. Trạng thái chỉ lấy qua REST.
        }
      })
    ))
    const stopReconnect = wsClient.onConnected(scheduleRefresh)
    void wsClient.connect().catch(() => undefined)
    return () => {
      stopReconnect()
      subscriptions.forEach((unsubscribe) => unsubscribe())
      window.clearTimeout(timeout)
    }
  }, [recordKeys, staffUserId])
}
