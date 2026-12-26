import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { approveLeave, rejectLeave, suspendLeave, withdrawLeave, editLeave, fetchWeeklySchedules, type LeaveEditValues } from '../api/schedule-workflow'
import { scheduleKeys } from './use-schedules'

export function useWeeklySchedules(doctorId: number | null) {
    return useQuery({
        queryKey: [...scheduleKeys.all, 'list', { doctorId, kind: 'weekly' }],
        queryFn: () => fetchWeeklySchedules(doctorId!),
        enabled: !!doctorId,
    })
}

export function useScheduleWorkflow() {
    const client = useQueryClient()
    return useMutation({
        mutationFn: async (command:
            | { action: 'approve' | 'suspend' | 'withdraw'; id: number }
            | { action: 'reject'; id: number; reason: string }
            | { action: 'edit'; id: number; values: LeaveEditValues }
        ) => {
            switch (command.action) {
                case 'approve': return approveLeave(command.id)
                case 'suspend': return suspendLeave(command.id)
                case 'withdraw': return withdrawLeave(command.id)
                case 'reject': return rejectLeave(command.id, command.reason)
                case 'edit': return editLeave(command.id, command.values)
            }
        },
        // Lệnh bị từ chối cũng có thể do người khác vừa xử lý đơn.
        onSettled: async () => {
            await Promise.all([
                client.invalidateQueries({ queryKey: scheduleKeys.all }),
                client.invalidateQueries({ queryKey: ['my-leaves'] }),
                client.invalidateQueries({ queryKey: ['available-schedules'] }),
                client.invalidateQueries({ queryKey: ['doctor-schedules'] }),
            ])
        },
    })
}
