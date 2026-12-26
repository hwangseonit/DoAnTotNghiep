/**
 * Admin Doctor Schedules Management Route
 */

import { createFileRoute, notFound } from '@tanstack/react-router'
import { useState, useMemo } from 'react'
import { format, startOfWeek, endOfWeek, addWeeks, subWeeks } from 'date-fns'
import { Plus } from 'lucide-react'
import { Header } from '@/components/layout/header'
import { Main } from '@/components/layout/main'
import { ChatButton } from '@/components/chat-button'
import { ConfigDrawer } from '@/components/config-drawer'
import { ProfileDropdown } from '@/components/profile-dropdown'
import { Search as GlobalSearch } from '@/components/search'
import { ThemeSwitch } from '@/components/theme-switch'
import { Button } from '@/components/ui/button'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { Badge } from '@/components/ui/badge'
import {
    DoctorScheduleSidebar,
    ScheduleCalendar,
    AdminLeavesManagement,
    CreateScheduleDialog,
} from '@/features/admin-schedules/components'
import {
    useAllDoctors,
    useAvailableSchedules,
    useDoctorsByDepartment,
    useLeavesByDoctor,
} from '@/features/admin-schedules/hooks/use-schedules'
import type { ScheduleFilters } from '@/features/admin-schedules/types'
import { useScheduleWorkflow, useWeeklySchedules } from '@/features/admin-schedules/hooks/use-schedule-workflow'
import { inspectLeave } from '@/features/admin-schedules/api/schedule-workflow'
import { useAuthStore } from '@/stores/auth-store'
import { UserRole } from '@/types/auth'
import { WeeklyScheduleManagement } from '@/features/admin-schedules/components/weekly-schedule-management'

export function AdminDoctorSchedulesPage() {
    const [selectedDepartmentId, setSelectedDepartmentId] = useState<number | null>(null)
    const [selectedDoctorId, setSelectedDoctorId] = useState<number | null>(null)
    const [createScheduleOpen, setCreateScheduleOpen] = useState(false)
    const [currentWeekStart, setCurrentWeekStart] = useState<Date>(() =>
        startOfWeek(new Date(), { weekStartsOn: 1 }) // Start on Monday
    )

    // Lấy thông tin bác sĩ đang chọn để hiển thị và gửi đúng doctorId khi thêm ca
    const { data: allDoctors = [] } = useAllDoctors()
    const { data: doctorsByDepartment = [] } = useDoctorsByDepartment(selectedDepartmentId ?? undefined)
    const selectedDoctor = useMemo(() => {
        if (!selectedDoctorId) return null
        return (
            doctorsByDepartment.find((d) => d.id === selectedDoctorId) ??
            allDoctors.find((d) => d.id === selectedDoctorId) ??
            null
        )
    }, [selectedDoctorId, doctorsByDepartment, allDoctors])

    // Calculate week range
    const weekEnd = endOfWeek(currentWeekStart, { weekStartsOn: 1 })

    // Prepare filters for API
    const scheduleFilters = useMemo<ScheduleFilters>(() => ({
        startDate: format(currentWeekStart, 'yyyy-MM-dd'),
        endDate: format(weekEnd, 'yyyy-MM-dd'),
        departmentId: selectedDepartmentId || undefined,
        doctorId: selectedDoctorId || undefined,
    }), [currentWeekStart, weekEnd, selectedDepartmentId, selectedDoctorId])

    // Fetch schedules
    const { data, isLoading, isError: schedulesError } = useAvailableSchedules(scheduleFilters)
    const schedules = data?.data || []

    // Fetch leave requests by selected doctor
    const { data: leaves = [], isLoading: leavesLoading, isError: leavesError } = useLeavesByDoctor(selectedDoctorId, undefined)
    const workflow = useScheduleWorkflow()
    const weeklySchedules = useWeeklySchedules(selectedDoctorId)

    // Count pending leaves for badge
    const pendingLeavesCount = useMemo(() => {
        return leaves.filter(leave => leave.leaveStatus === 'CHO_DUYET').length
    }, [leaves])

    // Week navigation handlers
    const handlePrevWeek = () => {
        setCurrentWeekStart(prev => subWeeks(prev, 1))
    }

    const handleNextWeek = () => {
        setCurrentWeekStart(prev => addWeeks(prev, 1))
    }

    return (
        <>
            <Header fixed>
                <GlobalSearch />
                <div className='ms-auto flex items-center gap-1'>
                    <ThemeSwitch />
                    <ChatButton />
                    <ConfigDrawer />
                    <ProfileDropdown />
                </div>
            </Header>

            <Main className='flex flex-1 flex-col gap-4 sm:gap-6'>
                <div className='flex flex-wrap items-end justify-between gap-2'>
                    <div>
                        <h2 className='text-2xl font-bold tracking-tight'>Lịch làm việc Bác sĩ</h2>
                        <p className='text-muted-foreground'>Quản lý lịch làm việc và ca trực của bác sĩ</p>
                    </div>
                    <Button
                        type='button'
                        onClick={() => setCreateScheduleOpen(true)}
                        disabled={!selectedDoctorId}
                        title={selectedDoctorId ? undefined : 'Chọn bác sĩ ở danh sách bên trái để thêm ca'}
                    >
                        <Plus className='mr-2 h-4 w-4' />
                        Thêm ca
                    </Button>
                </div>

                {/* Tabs for Work Schedule and Leave Schedule */}
                <Tabs defaultValue="schedule" className="w-full">
                    <TabsList>
                        <TabsTrigger value="schedule">Lịch làm việc</TabsTrigger>
                        <TabsTrigger value="leaves">
                            Lịch nghỉ
                            {pendingLeavesCount > 0 && (
                                <Badge variant="destructive" className="ml-2">
                                    {pendingLeavesCount}
                                </Badge>
                            )}
                        </TabsTrigger>
                    </TabsList>

                    {/* Work Schedule Tab */}
                    <TabsContent value="schedule" className="mt-4">
                        <div className="flex gap-4 h-[calc(100vh-280px)]">
                            {/* Left Sidebar */}
                            <div className="w-80 flex-shrink-0">
                                <DoctorScheduleSidebar
                                    selectedDepartmentId={selectedDepartmentId}
                                    selectedDoctorId={selectedDoctorId}
                                    onDepartmentSelect={setSelectedDepartmentId}
                                    onDoctorSelect={setSelectedDoctorId}
                                />
                            </div>

                            {/* Right Calendar */}
                            <div className="min-w-0 flex-1 space-y-4 overflow-y-auto">
                                {schedulesError && <p role='alert' className='mb-2 text-sm text-destructive'>Không tải được lịch làm việc. Vui lòng thử lại.</p>}
                                <ScheduleCalendar
                                    schedules={schedules}
                                    isLoading={isLoading}
                                    weekStart={currentWeekStart}
                                    onPrevWeek={handlePrevWeek}
                                    onNextWeek={handleNextWeek}
                                    onCurrentWeek={() => setCurrentWeekStart(startOfWeek(new Date(), { weekStartsOn: 1 }))}
                                />
                                {selectedDoctorId && (
                                    <div className='rounded-xl border bg-card p-4'>
                                        {weeklySchedules.isPending ? <p role='status'>Đang tải ca tuần…</p>
                                            : weeklySchedules.isError ? <div role='alert'>Không tải được ca tuần. <Button variant='outline' size='sm' onClick={() => void weeklySchedules.refetch()}>Thử lại</Button></div>
                                            : <WeeklyScheduleManagement key={selectedDoctorId} schedules={weeklySchedules.data ?? []} />}
                                    </div>
                                )}
                            </div>
                        </div>
                    </TabsContent>

                    {/* Leave Schedule Tab */}
                    <TabsContent value="leaves" className="mt-4">
                        <div className="flex gap-4 h-[calc(100vh-280px)]">
                            {/* Left Sidebar - Same as schedule tab */}
                            <div className="w-80 flex-shrink-0">
                                <DoctorScheduleSidebar
                                    selectedDepartmentId={selectedDepartmentId}
                                    selectedDoctorId={selectedDoctorId}
                                    onDepartmentSelect={setSelectedDepartmentId}
                                    onDoctorSelect={setSelectedDoctorId}
                                />
                            </div>

                            {/* Right Content - Leave Management */}
                            <div className="flex-1 overflow-hidden">
                                {leavesError && <p role='alert' className='mb-2 text-sm text-destructive'>Không tải được đơn nghỉ. Vui lòng thử lại.</p>}
                                {!selectedDoctorId ? (
                                    <div className="flex items-center justify-center h-full">
                                        <p className="text-muted-foreground">Vui lòng chọn bác sĩ để xem lịch nghỉ</p>
                                    </div>
                                ) : (
                                    <AdminLeavesManagement
                                        leaves={leaves}
                                        isLoading={leavesLoading}
                                        workflowFor={leave => ({
                                            bookingHeld: leave.leaveStatus === 'CHO_DUYET' && leave.suspended === true,
                                            permissions: { canApprove: true, canReject: true, canHold: typeof leave.suspended === 'boolean' },
                                            onInspect: () => inspectLeave(leave.id),
                                            onApprove: () => workflow.mutateAsync({ action: 'approve', id: leave.id }),
                                            onReject: reason => workflow.mutateAsync({ action: 'reject', id: leave.id, reason }),
                                            onHold: () => workflow.mutateAsync({ action: 'suspend', id: leave.id }),
                                        })}
                                    />
                                )}
                            </div>
                        </div>
                    </TabsContent>
                </Tabs>

                <CreateScheduleDialog
                    open={createScheduleOpen}
                    onOpenChange={setCreateScheduleOpen}
                    doctor={selectedDoctor}
                />
            </Main>
        </>
    )
}

export const Route = createFileRoute('/_authenticated/admin/doctor-schedules')({
    beforeLoad: () => {
        if (useAuthStore.getState().user?.role !== UserRole.ADMIN) throw notFound()
    },
    component: AdminDoctorSchedulesPage,
})
