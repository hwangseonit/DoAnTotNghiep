/**
 * Admin Doctor Schedules Hooks
 */

import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'
import { toast } from 'sonner'
import {
    createSchedule,
    fetchAvailableSchedules,
    fetchDepartments,
    fetchDoctorsByDepartment,
    fetchAllDoctors,
    fetchAllLeaves,
    fetchLeavesByDoctor,
    updateLeaveStatus,
} from '../api/schedules'
import type { CreateSchedulePayload, ScheduleFilters } from '../types'

// ==================== Query Keys ====================

export const scheduleKeys = {
    all: ['admin-schedules'] as const,
    schedules: (filters: ScheduleFilters) => [...scheduleKeys.all, 'list', filters] as const,
    departments: () => [...scheduleKeys.all, 'departments'] as const,
    doctors: (departmentId?: number) => [...scheduleKeys.all, 'doctors', departmentId] as const,
    leaves: (status?: string) => [...scheduleKeys.all, 'leaves', status] as const,
}

// ==================== Schedules Hooks ====================

/**
 * Hook to fetch available schedules
 * Only fetch when there is at least one filter (departmentId or doctorId) to avoid timeout
 */
export function useAvailableSchedules(filters: ScheduleFilters) {
    const hasFilter = !!filters.departmentId || !!filters.doctorId

    return useQuery({
        queryKey: scheduleKeys.schedules(filters),
        queryFn: () => fetchAvailableSchedules(filters),
        enabled: !!filters.startDate && !!filters.endDate && hasFilter, // Only fetch when there's a filter
        staleTime: 30_000, // 30 seconds
    })
}

export function extractScheduleErrorMessage(error: unknown, fallback = 'Không thể thêm ca làm việc. Vui lòng thử lại.'): string {
    if (isAxiosError(error)) {
        const serverMessage = (error.response?.data as { message?: unknown } | undefined)?.message
        if (typeof serverMessage === 'string' && serverMessage.trim()) {
            return serverMessage
        }
    }
    if (error instanceof Error && error.message.trim()) {
        return error.message
    }
    return fallback
}

/**
 * Tạo ca làm việc 60 phút cho bác sĩ (POST /api/schedules); thành công thì tải lại lịch của bác sĩ.
 */
export function useCreateSchedule() {
    const queryClient = useQueryClient()

    return useMutation({
        mutationFn: (payload: CreateSchedulePayload) => createSchedule(payload),
        onSuccess: (_data, variables) => {
            queryClient.invalidateQueries({
                queryKey: [...scheduleKeys.all, 'list'],
                predicate: (query) => {
                    const filters = query.queryKey[2] as ScheduleFilters | undefined
                    return !filters?.doctorId || filters.doctorId === variables.doctorId
                },
            })
            toast.success('Đã thêm ca làm việc thành công')
        },
        onError: (error: unknown) => {
            // Lỗi HTTP có response đã được interceptor của api-client hiện toast
            if (isAxiosError(error) && error.response) return
            toast.error(extractScheduleErrorMessage(error))
        },
    })
}

// ==================== Departments Hooks ====================

/**
 * Hook to fetch all departments
 */
export function useDepartments() {
    return useQuery({
        queryKey: scheduleKeys.departments(),
        queryFn: fetchDepartments,
        staleTime: 5 * 60 * 1000, // 5 minutes
    })
}

// ==================== Doctors Hooks ====================

/**
 * Hook to fetch doctors by department
 */
export function useDoctorsByDepartment(departmentId?: number) {
    return useQuery({
        queryKey: scheduleKeys.doctors(departmentId),
        queryFn: () =>
            departmentId
                ? fetchDoctorsByDepartment(departmentId)
                : Promise.resolve([]),
        enabled: !!departmentId, // Only fetch when departmentId is truthy (not null, undefined, or 0)
        staleTime: 5 * 60 * 1000, // 5 minutes
    })
}

/**
 * Hook to fetch all doctors
 */
export function useAllDoctors() {
    return useQuery({
        queryKey: scheduleKeys.doctors(undefined),
        queryFn: fetchAllDoctors,
        staleTime: 5 * 60 * 1000, // 5 minutes
    })
}

// ==================== Leave Requests Hooks ====================

/**
 * Hook to fetch all leave requests
 */
export function useAllLeaves(status?: 'CHO_DUYET' | 'DA_DUYET' | 'TU_CHOI') {
    return useQuery({
        queryKey: scheduleKeys.leaves(status),
        queryFn: () => fetchAllLeaves({ leaveStatus: status }),
        staleTime: 30_000, // 30 seconds
    })
}

/**
 * Hook to fetch leave requests by doctor ID
 */
export function useLeavesByDoctor(
    doctorId: number | null,
    status?: 'CHO_DUYET' | 'DA_DUYET' | 'TU_CHOI'
) {
    return useQuery({
        queryKey: [...scheduleKeys.leaves(status), 'doctor', doctorId],
        queryFn: () => doctorId ? fetchLeavesByDoctor(doctorId, { leaveStatus: status }) : Promise.resolve([]),
        enabled: !!doctorId,
        staleTime: 30_000, // 30 seconds
    })
}

/**
 * Hook to update leave status (approve/reject)
 */
export function useUpdateLeaveStatus() {
    const queryClient = useQueryClient()

    return useMutation({
        mutationFn: updateLeaveStatus,
        onSuccess: (_, variables) => {
            // Invalidate all leave queries to refetch (including doctor-specific)
            queryClient.invalidateQueries({ queryKey: scheduleKeys.all })

            const action = variables.leaveStatus === 'DA_DUYET' ? 'duyệt' : 'từ chối'
            toast.success(`Đã ${action} đơn xin nghỉ thành công`)
        },
        onError: (error: Error) => {
            toast.error(error.message || 'Không thể cập nhật trạng thái đơn xin nghỉ')
        },
    })
}
