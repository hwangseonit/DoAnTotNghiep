import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { Button } from '@/components/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { changeSchedule, inspectSchedule } from '../api/schedule-workflow'
import { scheduleKeys } from '../hooks/use-schedules'
import { ScheduleChangeDialog, type WeeklyScheduleView } from './schedule-change-dialog'

const days = { MONDAY: 'Thứ 2', TUESDAY: 'Thứ 3', WEDNESDAY: 'Thứ 4', THURSDAY: 'Thứ 5', FRIDAY: 'Thứ 6', SATURDAY: 'Thứ 7', SUNDAY: 'Chủ nhật' }

export function WeeklyScheduleManagement({ schedules }: { schedules: WeeklyScheduleView[] }) {
    const [selection, setSelection] = useState<{ id: number; action: 'edit' | 'delete' } | null>(null)
    const client = useQueryClient()
    const selected = schedules.find(schedule => schedule.id === selection?.id)
    return (
        <div className='space-y-3'>
            <h3 className='font-medium'>Các ca lặp hằng tuần</h3>
            {schedules.length === 0 ? <p className='text-sm text-muted-foreground'>Bác sĩ chưa có ca tuần.</p> : (
                <div className='rounded-md border'>
                    <Table>
                        <TableHeader><TableRow><TableHead>Thứ</TableHead><TableHead>Khung giờ</TableHead><TableHead>Thao tác</TableHead></TableRow></TableHeader>
                        <TableBody>
                            {schedules.map(schedule => (
                                <TableRow key={schedule.id}>
                                    <TableCell>{days[schedule.day]}</TableCell>
                                    <TableCell>{schedule.startTime.slice(0, 5)}–{schedule.endTime.slice(0, 5)}</TableCell>
                                    <TableCell>
                                        <div className='flex gap-2'>
                                            <Button variant='outline' size='sm' onClick={() => setSelection({ id: schedule.id, action: 'edit' })} aria-label={`Sửa ca ${schedule.id}`}>Sửa</Button>
                                            <Button variant='outline' size='sm' onClick={() => setSelection({ id: schedule.id, action: 'delete' })} aria-label={`Xóa ca ${schedule.id}`}>Xóa</Button>
                                        </div>
                                    </TableCell>
                                </TableRow>
                            ))}
                        </TableBody>
                    </Table>
                </div>
            )}
            {selected && selection && <ScheduleChangeDialog
                key={`${selected.id}-${selection.action}`}
                schedule={selected}
                action={selection.action}
                onClose={() => setSelection(null)}
                onInspect={change => inspectSchedule(selected.id, change)}
                onConfirm={async change => {
                    try {
                        await changeSchedule(selected.id, change)
                    } finally {
                        await Promise.all([
                            client.invalidateQueries({ queryKey: scheduleKeys.all }),
                            client.invalidateQueries({ queryKey: ['available-schedules'] }),
                        ])
                    }
                }}
            />}
        </div>
    )
}
