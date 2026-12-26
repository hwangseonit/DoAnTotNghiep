/**
 * Schedule Calendar Component
 * Calendar grid showing doctor schedules
 */

import { format, parse, isToday, startOfWeek, addDays } from 'date-fns'
import { vi } from 'date-fns/locale'
import { ChevronLeft, ChevronRight, Calendar as CalendarIcon } from 'lucide-react'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Skeleton } from '@/components/ui/skeleton'
import { cn } from '@/lib/utils'
import type { ScheduleDate, DoctorScheduleInfo, Shift } from '../types'
import { useAllDoctors } from '../hooks/use-schedules'
import { ScheduleDoctorAvatar } from '@/features/schedules/components/schedule-doctor-avatar'

interface ScheduleCalendarProps {
    schedules: ScheduleDate[]
    isLoading: boolean
    weekStart: Date
    onPrevWeek: () => void
    onNextWeek: () => void
    onCurrentWeek?: () => void
}

const SHIFT_LABELS: Record<Shift, string> = {
    SANG: 'Sáng',
    CHIEU: 'Chiều',
    TOI: 'Tối',
}

export function ScheduleCalendar({
    schedules,
    isLoading,
    weekStart,
    onPrevWeek,
    onNextWeek,
    onCurrentWeek,
}: ScheduleCalendarProps) {
    const { data: profiles } = useAllDoctors()
    const images = new Map(profiles?.map(profile => [profile.id, profile.profileImage]))
    const weekDays = Array.from({ length: 7 }, (_, index) => {
        const date = format(addDays(startOfWeek(weekStart, { weekStartsOn: 1 }), index), 'yyyy-MM-dd')
        return schedules.find(schedule => schedule.date === date) ?? {
            date,
            dateName: index === 6 ? 'Chủ nhật' : `Thứ ${index + 2}`,
            totalSlot: 0,
            doctors: [],
        }
    })
    const formatTimeSlot = (time: string) => {
        try {
            const parsed = parse(time, 'HH:mm:ss', new Date())
            return format(parsed, 'HH:mm')
        } catch {
            return time.slice(0, 5) // Fallback to first 5 chars
        }
    }

    if (isLoading) {
        return (
            <Card className="flex-1">
                <CardHeader>
                    <div className="flex items-center justify-between">
                        <Skeleton className="h-8 w-48" />
                        <Skeleton className="h-10 w-64" />
                    </div>
                </CardHeader>
                <CardContent>
                    <div className="grid grid-cols-7 gap-2">
                        {[...Array(7)].map((_, i) => (
                            <Skeleton key={i} className="h-96" />
                        ))}
                    </div>
                </CardContent>
            </Card>
        )
    }

    return (
        <Card className="flex-1">
            <CardHeader>
                <div className="flex items-center justify-between">
                    <CardTitle className="flex items-center gap-2">
                        <CalendarIcon className="h-5 w-5" />
                        Lịch làm việc
                    </CardTitle>
                    <div className="flex items-center gap-2">
                        {onCurrentWeek && <Button variant='outline' size='sm' onClick={onCurrentWeek}>Tuần hiện tại</Button>}
                        <Button aria-label='Tuần trước' variant="outline" size="icon" onClick={onPrevWeek}>
                            <ChevronLeft className="h-4 w-4" />
                        </Button>
                        <div className="text-sm font-medium min-w-[200px] text-center">
                            Tuần {format(weekStart, 'w', { locale: vi })} - Tháng {format(weekStart, 'M, yyyy')}
                        </div>
                        <Button aria-label='Tuần sau' variant="outline" size="icon" onClick={onNextWeek}>
                            <ChevronRight className="h-4 w-4" />
                        </Button>
                    </div>
                </div>
            </CardHeader>
            <CardContent>
                {schedules.length === 0 ? (
                    <div className="flex flex-col items-center justify-center py-12 text-center">
                        <CalendarIcon className="h-16 w-16 text-muted-foreground/50" />
                        <h3 className="mt-4 text-lg font-medium">Không có lịch làm việc</h3>
                        <p className="mt-2 text-sm text-muted-foreground">
                            Chọn khoa hoặc bác sĩ để xem lịch làm việc
                        </p>
                    </div>
                ) : (
                    <div className="overflow-x-auto">
                        <table className="w-full border-collapse border table-fixed">
                            <thead>
                                <tr className="bg-muted/50">
                                    <th className="border p-2 text-sm font-semibold text-left w-20">Ca</th>
                                    {weekDays.map((schedule) => {
                                        const scheduleDate = new Date(schedule.date)
                                        const isTodayDate = isToday(scheduleDate)

                                        return (
                                            <th
                                                key={schedule.date}
                                                className={cn(
                                                    "border p-2 text-center",
                                                    isTodayDate && "bg-primary/10"
                                                )}
                                            >
                                                <div className={cn(
                                                    "text-xs",
                                                    isTodayDate ? "text-primary font-semibold" : "text-muted-foreground"
                                                )}>
                                                    {schedule.dateName}
                                                </div>
                                                <div className={cn(
                                                    "text-sm font-medium",
                                                    isTodayDate && "text-primary"
                                                )}>
                                                    {format(scheduleDate, 'dd/MM')}
                                                </div>
                                            </th>
                                        )
                                    })}
                                </tr>
                            </thead>
                            <tbody>
                                {(['SANG', 'CHIEU', 'TOI'] as const).map((shift) => (
                                    <tr key={shift} className="h-32">
                                        <td className="border p-2 bg-muted/30 font-medium text-sm align-middle text-center">
                                            {SHIFT_LABELS[shift]}
                                        </td>
                                        {weekDays.map((schedule) => {
                                            const scheduleDate = new Date(schedule.date)
                                            const isTodayDate = isToday(scheduleDate)
                                            const doctorsInShift = schedule.doctors.filter(d => d.shift === shift)

                                            return (
                                                <td
                                                    key={`${schedule.date}-${shift}`}
                                                    className={cn(
                                                        "border p-2 align-top",
                                                        isTodayDate && "bg-primary/5"
                                                    )}
                                                >
                                                    {doctorsInShift.length === 0 ? (
                                                        <div className="text-xs text-muted-foreground text-center py-2">-</div>
                                                    ) : (
                                                        <div className="space-y-2">
                                                            {doctorsInShift.map((doctor) => (
                                                                <DoctorScheduleCard
                                                                    key={`${doctor.id}-${doctor.shift}`}
                                                                    doctor={doctor}
                                                                    image={images.get(doctor.id)}
                                                                    formatTimeSlot={formatTimeSlot}
                                                                />
                                                            ))}
                                                        </div>
                                                    )}
                                                </td>
                                            )
                                        })}
                                    </tr>
                                ))}
                            </tbody>
                        </table>
                    </div>
                )}
            </CardContent>
        </Card>
    )
}

// ==================== Doctor Schedule Card ====================

interface DoctorScheduleCardProps {
    image?: string
    doctor: DoctorScheduleInfo
    formatTimeSlot: (time: string) => string
}

function DoctorScheduleCard({
    doctor,
    image,
    formatTimeSlot,
}: DoctorScheduleCardProps) {
    return (
        <div
            className={cn(
                'rounded-md border p-2 text-xs h-full',
                doctor.available
                    ? 'bg-green-50 border-green-200 dark:bg-green-950/20 dark:border-green-900'
                    : 'bg-red-50 border-red-200 dark:bg-red-950/20 dark:border-red-900'
            )}
        >
            {/* Doctor Info */}
            <div className="flex items-center gap-2">
                <ScheduleDoctorAvatar doctorId={doctor.id} src={image} />
                <div className="min-w-0">
                    <div className="truncate font-medium" title={doctor.fullName}>BS. {doctor.fullName}</div>
                    {doctor.position && !/^null\b/i.test(doctor.position) && (
                        <div className="truncate text-[11px] text-muted-foreground" title={doctor.position}>{doctor.position}</div>
                    )}
                </div>
            </div>

            {/* Room */}
            {doctor.roomName && (
                <div className="text-[10px] text-muted-foreground mt-1">
                    Phòng: {doctor.roomName}
                </div>
            )}

            {/* Invalid Times */}
            {doctor.invalidTimes.length > 0 && (
                <div className="mt-2 pt-2 border-t border-green-200">
                    <div className="text-[10px] text-muted-foreground mb-1">Đã đặt:</div>
                    <div className="flex flex-wrap gap-1">
                        {doctor.invalidTimes.map((time, index) => (
                            <Badge
                                key={index}
                                variant="secondary"
                                className="text-[10px] px-1 py-0"
                            >
                                {formatTimeSlot(time)}
                            </Badge>
                        ))}
                    </div>
                </div>
            )}

            {/* Unavailable badge */}
            {!doctor.available && (
                <Badge variant="destructive" className="mt-2 text-[10px]">
                    Nghỉ phép
                </Badge>
            )}
        </div>
    )
}
