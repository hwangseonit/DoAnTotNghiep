import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { fetchSpecialtyServices, setSpecialtySales, type SpecialtyService } from './api'

export const SPECIALTY_QUERY_KEY = ['specialty-services']

const money = (n: number | null) => (n == null ? '' : `${n.toLocaleString('vi-VN')} đ`)

const errorText = (error: unknown): string => {
  const e = error as { response?: { data?: { data?: string; message?: string } }; message?: string }
  const code = e?.response?.data?.data
  if (code === 'ADM_409_STALE') return 'Dữ liệu đã thay đổi từ lúc tải. Danh sách đã được tải lại, vui lòng thử lại.'
  if (code === 'ADM_400_REQUEST') return 'Dịch vụ này không phải dịch vụ khám chuyên khoa nên không bật/tắt được ở đây.'
  return e?.response?.data?.message ?? e?.message ?? 'Không cập nhật được trạng thái nhận đặt lịch.'
}

/** Quản trị: bật/tắt nhận đặt lịch trực tuyến từng dịch vụ khám chuyên khoa (mặc định đóng). Xét nghiệm lẻ và gói khám không nằm ở đây. */
export function SpecialtyServicesManagement() {
  const queryClient = useQueryClient()
  const query = useQuery({ queryKey: SPECIALTY_QUERY_KEY, queryFn: fetchSpecialtyServices })
  const mutation = useMutation({
    mutationFn: (s: SpecialtyService) => setSpecialtySales(s.id, !s.salesOpen, s.version),
    onSuccess: (updated) => {
      toast.success(updated.salesOpen ? `Đã mở nhận đặt lịch: ${updated.name}` : `Đã tắt nhận đặt lịch: ${updated.name}`)
    },
    onError: (error) => toast.error(errorText(error)),
    onSettled: () => queryClient.invalidateQueries({ queryKey: SPECIALTY_QUERY_KEY }),
  })
  const rows = query.data ?? []

  return (
    <div className='space-y-4' data-testid='specialty-admin'>
      <div>
        <h2 className='text-2xl font-bold tracking-tight'>Đặt lịch theo dịch vụ</h2>
        <p className='text-muted-foreground text-sm'>
          Chọn các dịch vụ khám và xét nghiệm bệnh nhân được đặt lịch trực tuyến. Bệnh nhân không cần chọn bác sĩ; khi bệnh nhân đến,
          bác sĩ trong khoa khám hoặc phòng xét nghiệm thực hiện. Phí thanh toán tại quầy tiếp nhận.
        </p>
      </div>
      {query.isError ? (
        <p className='text-destructive text-sm' role='alert'>
          Không tải được danh sách dịch vụ.
        </p>
      ) : null}
      <div className='rounded-md border'>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Dịch vụ</TableHead>
              <TableHead>Loại</TableHead>
              <TableHead>Khoa / phòng</TableHead>
              <TableHead>Giá</TableHead>
              <TableHead>Trạng thái</TableHead>
              <TableHead className='text-end'>Thao tác</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map((s) => (
              <TableRow key={s.id} data-service-id={s.id}>
                <TableCell>
                  <div className='font-medium'>{s.name}</div>
                  <div className='text-muted-foreground text-xs'>{s.code}</div>
                </TableCell>
                <TableCell>{s.type === 'XET_NGHIEM' ? 'Xét nghiệm' : 'Khám'}</TableCell>
                <TableCell>
                  {s.departmentName ?? '—'}
                  {s.roomNumber ? ` · phòng ${s.roomNumber}` : ''}
                </TableCell>
                <TableCell>{money(s.price)}</TableCell>
                <TableCell>
                  {s.salesOpen ? <Badge>Đang nhận đặt lịch</Badge> : <Badge variant='secondary'>Tạm ngừng</Badge>}
                </TableCell>
                <TableCell className='text-end'>
                  <Button
                    size='sm'
                    variant={s.salesOpen ? 'outline' : 'default'}
                    disabled={mutation.isPending}
                    onClick={() => mutation.mutate(s)}
                  >
                    {s.salesOpen ? 'Tắt nhận đặt lịch' : 'Mở nhận đặt lịch'}
                  </Button>
                </TableCell>
              </TableRow>
            ))}
            {!query.isLoading && rows.length === 0 ? (
              <TableRow>
                <TableCell colSpan={6} className='text-muted-foreground text-center'>
                  Chưa có dịch vụ nào đủ điều kiện. Dịch vụ khám hoặc xét nghiệm cần có phòng thực hiện và không phải gói khám.
                </TableCell>
              </TableRow>
            ) : null}
          </TableBody>
        </Table>
      </div>
    </div>
  )
}
