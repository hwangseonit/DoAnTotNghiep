import { useMemo } from 'react'
import { format, parseISO } from 'date-fns'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Badge } from '@/components/ui/badge'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import type { LeaveRequest } from '../api/schedules'
import { LeaveActions, type LeaveActionsProps } from './leave-actions'

interface AdminLeavesManagementProps {
    leaves: LeaveRequest[]
    isLoading: boolean
    workflowFor: (leave: LeaveRequest) => Omit<LeaveActionsProps, 'leave'> & { bookingHeld?: boolean }
}

const statusMap = {
    CHO_DUYET: { label: 'Chờ duyệt', variant: 'secondary' as const },
    DA_DUYET: { label: 'Đã duyệt', variant: 'default' as const },
    TU_CHOI: { label: 'Từ chối', variant: 'destructive' as const },
}

export function AdminLeavesManagement({ leaves, isLoading, workflowFor }: AdminLeavesManagementProps) {
    const sortedLeaves = useMemo(() => [...leaves].sort((a, b) =>
        a.date.localeCompare(b.date) || a.startTime.localeCompare(b.startTime)
    ), [leaves])

    return (
        <Card>
            <CardHeader>
                <CardTitle>Quản lý lịch nghỉ</CardTitle>
                <CardDescription>Duyệt và quản lý đơn xin nghỉ của bác sĩ</CardDescription>
            </CardHeader>
            <CardContent>
                {isLoading ? (
                    <p role='status' className='py-8 text-center text-sm text-muted-foreground'>Đang tải…</p>
                ) : sortedLeaves.length === 0 ? (
                    <p className='py-8 text-center text-sm text-muted-foreground'>Không có đơn xin nghỉ nào</p>
                ) : (
                    <div className='rounded-md border'>
                        <Table>
                            <TableHeader>
                                <TableRow>
                                    <TableHead>Bác sĩ</TableHead>
                                    <TableHead>Ngày nghỉ</TableHead>
                                    <TableHead>Giờ nghỉ</TableHead>
                                    <TableHead>Lý do</TableHead>
                                    <TableHead>Ngày gửi</TableHead>
                                    <TableHead>Trạng thái</TableHead>
                                    <TableHead>Thao tác</TableHead>
                                </TableRow>
                            </TableHeader>
                            <TableBody>
                                {sortedLeaves.map(leave => {
                                    const status = statusMap[leave.leaveStatus]
                                    const workflow = workflowFor(leave)
                                    return (
                                        <TableRow key={leave.id}>
                                            <TableCell className='font-medium'>{leave.doctorName}</TableCell>
                                            <TableCell>{format(parseISO(leave.date), 'dd/MM/yyyy')}</TableCell>
                                            <TableCell className='whitespace-nowrap'>{leave.startTime.slice(0, 5)}–{leave.endTime.slice(0, 5)}</TableCell>
                                            <TableCell className='max-w-64 whitespace-normal break-words'>
                                                {leave.reason}
                                                {leave.rejectReason && <p className='mt-1 text-sm text-destructive'>Lý do từ chối — {leave.rejectReason}</p>}
                                            </TableCell>
                                            <TableCell>{format(parseISO(leave.submitDate), 'dd/MM/yyyy')}</TableCell>
                                            <TableCell>
                                                <div className='flex flex-wrap gap-1'>
                                                    <Badge variant={status.variant}>{status.label}</Badge>
                                                    {leave.leaveStatus === 'CHO_DUYET' && workflow.bookingHeld && <Badge variant='outline'>Tạm ngừng nhận lịch</Badge>}
                                                </div>
                                            </TableCell>
                                            <TableCell>
                                                <LeaveActions
                                                    leave={{ ...leave, pending: leave.leaveStatus === 'CHO_DUYET', bookingHeld: workflow.bookingHeld }}
                                                    {...workflow}
                                                />
                                            </TableCell>
                                        </TableRow>
                                    )
                                })}
                            </TableBody>
                        </Table>
                    </div>
                )}
            </CardContent>
        </Card>
    )
}
