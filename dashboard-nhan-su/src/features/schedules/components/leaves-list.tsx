import { useState } from 'react'
import { format, parseISO } from 'date-fns'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { useMyLeaves } from '../hooks/use-leaves'
import type { LeaveRequest } from '../types'
import { LeaveActions } from '@/features/admin-schedules/components/leave-actions'
import { useScheduleWorkflow } from '@/features/admin-schedules/hooks/use-schedule-workflow'
import { inspectLeave } from '@/features/admin-schedules/api/schedule-workflow'
import { EditLeaveDialog } from './edit-leave-dialog'

const statusMap = {
    CHO_DUYET: { label: 'Chờ duyệt', variant: 'secondary' as const },
    DA_DUYET: { label: 'Đã duyệt', variant: 'default' as const },
    TU_CHOI: { label: 'Từ chối', variant: 'destructive' as const },
}

export function LeavesList({ status }: { status?: LeaveRequest['leaveStatus'] }) {
    const { data: leaves = [], isLoading, isError, refetch } = useMyLeaves({ leaveStatus: status })
    const workflow = useScheduleWorkflow()
    const [editingId, setEditingId] = useState<number | null>(null)
    const editing = leaves.find(leave => leave.id === editingId)

    if (isLoading) return <p role='status' className='py-8 text-center text-sm text-muted-foreground'>Đang tải…</p>
    if (isError) return <div role='alert'>Không tải được đơn nghỉ. <Button variant='outline' onClick={() => void refetch()}>Thử lại</Button></div>
    if (leaves.length === 0) return <p className='py-8 text-center text-sm text-muted-foreground'>Không có lịch nghỉ nào</p>

    return (
        <>
            <div className='rounded-md border'>
                <Table>
                    <TableHeader>
                        <TableRow>
                            <TableHead>Ngày nghỉ</TableHead>
                            <TableHead>Giờ nghỉ</TableHead>
                            <TableHead>Lý do</TableHead>
                            <TableHead>Trạng thái</TableHead>
                            <TableHead>Thao tác</TableHead>
                        </TableRow>
                    </TableHeader>
                    <TableBody>
                        {leaves.map(leave => {
                            const info = statusMap[leave.leaveStatus]
                            const pending = leave.leaveStatus === 'CHO_DUYET'
                            return (
                                <TableRow key={leave.id}>
                                    <TableCell>{format(parseISO(leave.date), 'dd/MM/yyyy')}</TableCell>
                                    <TableCell className='whitespace-nowrap'>{leave.startTime.slice(0, 5)}–{leave.endTime.slice(0, 5)}</TableCell>
                                    <TableCell className='max-w-80 whitespace-normal break-words'>
                                        {leave.reason}
                                        {leave.rejectReason && <p className='mt-1 text-sm text-destructive'>Lý do từ chối — {leave.rejectReason}</p>}
                                    </TableCell>
                                    <TableCell>
                                        <div className='flex flex-wrap gap-1'>
                                            <Badge variant={info.variant}>{info.label}</Badge>
                                            {pending && leave.suspended && <Badge variant='outline'>Tạm ngừng nhận lịch</Badge>}
                                        </div>
                                    </TableCell>
                                    <TableCell>
                                        <div className='flex flex-wrap gap-2'>
                                            {pending && leave.suspended === false && <Button size='sm' variant='outline' onClick={() => setEditingId(leave.id)}>Sửa đơn</Button>}
                                            <LeaveActions
                                                leave={{ ...leave, pending, bookingHeld: pending && leave.suspended === true }}
                                                permissions={{ canWithdraw: true }}
                                                onInspect={() => inspectLeave(leave.id)}
                                                onWithdraw={() => workflow.mutateAsync({ action: 'withdraw', id: leave.id })}
                                            />
                                        </div>
                                    </TableCell>
                                </TableRow>
                            )
                        })}
                    </TableBody>
                </Table>
            </div>
            {editing && <EditLeaveDialog
                key={editing.id}
                leave={editing}
                onClose={() => setEditingId(null)}
                onSave={values => workflow.mutateAsync({ action: 'edit', id: editing.id, values })}
            />}
        </>
    )
}
