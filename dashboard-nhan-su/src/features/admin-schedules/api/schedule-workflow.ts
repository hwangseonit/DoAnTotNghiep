import { isAxiosError } from 'axios'
import { get, post, put, del } from '@/lib/api-client'
import type { CreateSchedulePayload } from '../types'
import type { ScheduleImpact } from '../components/schedule-impact-list'
import type { ShiftType } from '@/features/schedules/types'
import type { WeeklyScheduleView } from '../components/schedule-change-dialog'

interface ImpactItemResponse {
    type: 'APPOINTMENT' | 'PACKAGE_ALLOCATION'
    id: number
    date: string
    startTime: string
    endTime: string | null
    serviceName: string | null
    patientName: string | null
    patientPhone: string | null
    patientCode: string | null
    resourceName: string | null
    handler: 'ADMIN' | 'LE_TAN'
}

interface ImpactReport {
    blocking: boolean
    appointmentCount: number
    allocationCount: number
    items: ImpactItemResponse[]
}

function toImpact(report: ImpactReport): ScheduleImpact {
    return {
        blocked: report.blocking,
        items: report.items.map(item => ({
            key: `${item.type}-${item.id}`,
            kind: item.type === 'APPOINTMENT' ? 'appointment' : 'allocation',
            reference: String(item.id),
            date: item.date,
            startTime: item.startTime,
            endTime: item.endTime ?? undefined,
            description: [
                item.serviceName || item.resourceName,
                item.patientCode, item.patientName, item.patientPhone,
                item.handler === 'ADMIN' ? 'Admin xử lý phân bổ' : 'Lễ tân liên hệ',
            ].filter(Boolean).join(' · '),
        })),
    }
}

export function impactFromError(error: unknown): ScheduleImpact | null {
    if (!isAxiosError(error)) return null
    const body = error.response?.data as { impact?: ImpactReport } | undefined
    return body?.impact ? toImpact(body.impact) : null
}

export async function inspectLeave(id: number): Promise<ScheduleImpact> {
    const { data } = await get<{ data: ImpactReport }>(`/schedules/leave/${id}/impact`)
    return toImpact(data.data)
}

export async function suspendLeave(id: number) {
    await post(`/schedules/leave/${id}/suspend`)
}

export async function approveLeave(id: number) {
    await post(`/schedules/leave/${id}/approve`)
}

export async function rejectLeave(id: number, reason: string) {
    await post(`/schedules/leave/${id}/reject`, { reason })
}

export interface LeaveEditValues {
    day: string
    shifts: ShiftType[]
    reason: string
}

export async function editLeave(id: number, values: LeaveEditValues) {
    await put(`/schedules/leave/${id}`, values)
}

export async function withdrawLeave(id: number) {
    await del(`/schedules/leave/${id}`)
}

export async function inspectSchedule(id: number, change?: CreateSchedulePayload): Promise<ScheduleImpact> {
    const params = change ? { day: change.day, startTime: change.startTime, endTime: change.endTime } : undefined
    const { data } = await get<{ data: ImpactReport }>(`/schedules/${id}/impact`, { params })
    return toImpact(data.data)
}

export async function changeSchedule(id: number, change?: CreateSchedulePayload) {
    if (change) {
        await put(`/schedules/${id}`, { day: change.day, startTime: change.startTime, endTime: change.endTime })
    } else {
        await del(`/schedules/${id}`)
    }
}

export async function fetchWeeklySchedules(doctorId: number): Promise<WeeklyScheduleView[]> {
    const { data } = await get<{ data: {
        id: number
        doctor: { id: number; fullName: string }
        day: CreateSchedulePayload['day']
        startTime: string
        endTime: string
    }[] }>('/schedules', { params: { doctorId } })
    return data.data.map(schedule => ({
        id: schedule.id, doctorId: schedule.doctor.id, doctorName: schedule.doctor.fullName,
        day: schedule.day, startTime: schedule.startTime, endTime: schedule.endTime,
    }))
}
