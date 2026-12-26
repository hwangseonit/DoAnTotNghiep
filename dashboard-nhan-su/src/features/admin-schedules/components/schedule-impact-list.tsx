import { format, parseISO } from 'date-fns'
import { Badge } from '@/components/ui/badge'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'

// Mô hình hiển thị. Bộ nối API sẽ chuyển DTO đã chốt sang các dòng này.
export interface ScheduleImpactItem {
    key: string
    kind: 'appointment' | 'allocation'
    reference: string
    date: string
    startTime: string
    endTime?: string
    description: string
}

export interface ScheduleImpact {
    blocked: boolean
    items: ScheduleImpactItem[]
    message?: string
}

export function ScheduleImpactList({ impact }: { impact: ScheduleImpact }) {
    return (
        <div className='space-y-3'>
            <p role={impact.blocked ? 'alert' : 'status'} className={impact.blocked ? 'text-sm text-destructive' : 'text-sm text-muted-foreground'}>
                {impact.message || (impact.blocked
                    ? 'Còn lịch hẹn hoặc phân bổ cần xử lý trước khi tiếp tục.'
                    : 'Kiểm tra ảnh hưởng đã hoàn tất.')}
            </p>
            {impact.items.length > 0 && (
                <div className='max-h-64 overflow-auto rounded-md border'>
                    <Table>
                        <TableHeader>
                            <TableRow>
                                <TableHead>Loại</TableHead>
                                <TableHead>Mã</TableHead>
                                <TableHead>Ngày và giờ</TableHead>
                                <TableHead>Nội dung</TableHead>
                            </TableRow>
                        </TableHeader>
                        <TableBody>
                            {impact.items.map(item => (
                                <TableRow key={item.key}>
                                    <TableCell><Badge variant='outline'>{item.kind === 'appointment' ? 'Lịch hẹn' : 'Phân bổ gói'}</Badge></TableCell>
                                    <TableCell>{item.reference}</TableCell>
                                    <TableCell className='whitespace-nowrap'>
                                        {format(parseISO(item.date), 'dd/MM/yyyy')} · {item.startTime.slice(0, 5)}
                                        {item.endTime && `–${item.endTime.slice(0, 5)}`}
                                    </TableCell>
                                    <TableCell className='whitespace-normal'>{item.description}</TableCell>
                                </TableRow>
                            ))}
                        </TableBody>
                    </Table>
                </div>
            )}
        </div>
    )
}
