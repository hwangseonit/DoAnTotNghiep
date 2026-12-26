import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { UserCog } from 'lucide-react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { fetchAllDoctors } from '@/features/admin-doctors/api/doctors'
import { reassignDoctor, workflowErrorCode } from '../api/medical-records'
import type { MedicalRecordStatus } from '../types'

type ReassignDoctorDialogProps = {
  recordId: string
  status: MedicalRecordStatus
  currentDoctorId: number | null | undefined
  currentDoctorName: string | null | undefined
  appointmentLinked: boolean | null | undefined
  role: string | undefined
}

/**
 * MEDICAL-WORKFLOW-1: lễ tân đổi bác sĩ khi phiếu CHO_KHAM; admin khi phiếu chưa kết thúc. Phiếu từ lịch hẹn giữ bác sĩ
 * của lịch (D8) nên không hiện nút. Gửi kèm bác sĩ đang thấy (expectedDoctorId); server kiểm lại dưới khóa phiếu và
 * trả 409 nếu phân công đã đổi, bác sĩ không hoạt động hoặc khác khoa của dịch vụ.
 */
function canReassignDoctor(
  role: string | undefined,
  status: MedicalRecordStatus,
  appointmentLinked: boolean | null | undefined
) {
  if (appointmentLinked) return false
  if (role === 'LE_TAN') return status === 'CHO_KHAM'
  if (role === 'ADMIN') return status === 'CHO_KHAM' || status === 'DANG_KHAM' || status === 'CHO_XET_NGHIEM'
  return false
}

export function ReassignDoctorDialog({
  recordId,
  status,
  currentDoctorId,
  currentDoctorName,
  appointmentLinked,
  role,
}: ReassignDoctorDialogProps) {
  const queryClient = useQueryClient()
  const [open, setOpen] = useState(false)
  const [selected, setSelected] = useState('')

  const doctorsQuery = useQuery({
    queryKey: ['doctors', 'all'],
    queryFn: fetchAllDoctors,
    enabled: open,
  })

  const refresh = () => {
    queryClient.invalidateQueries({ queryKey: ['medical-record', recordId] })
    queryClient.invalidateQueries({ queryKey: ['medical-records'] })
  }

  const mutation = useMutation({
    mutationFn: (doctorId: number) => reassignDoctor(recordId, doctorId, currentDoctorId ?? null),
    onSuccess: (result) => {
      toast.success(result.outcome === 'ALREADY' ? 'Phiếu đã được phân công cho bác sĩ này' : 'Đã đổi bác sĩ khám')
      setOpen(false)
      setSelected('')
      refresh()
    },
    onError: (error) => {
      // Thông báo lỗi do api-client hiển thị; phân công đã đổi thì tải lại để thấy bác sĩ hiện tại
      if (workflowErrorCode(error) === 'MR_409_ASSIGNMENT_CHANGED') refresh()
    },
  })

  if (!canReassignDoctor(role, status, appointmentLinked)) return null

  const doctors = (doctorsQuery.data ?? []).filter((d) => d.id !== currentDoctorId)

  return (
    <>
      <Button variant='outline' size='sm' className='gap-2' onClick={() => setOpen(true)}>
        <UserCog className='h-4 w-4' />
        Đổi bác sĩ
      </Button>
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Đổi bác sĩ khám</DialogTitle>
            <DialogDescription>
              Bác sĩ hiện tại: {currentDoctorName || 'Chưa phân công'}. Bác sĩ cũ sẽ không còn quyền ghi phiếu này.
            </DialogDescription>
          </DialogHeader>
          <div className='space-y-2 py-2'>
            <Label htmlFor='reassign-doctor'>Bác sĩ mới</Label>
            <Select value={selected} onValueChange={setSelected}>
              <SelectTrigger id='reassign-doctor'>
                <SelectValue placeholder={doctorsQuery.isLoading ? 'Đang tải...' : 'Chọn bác sĩ'} />
              </SelectTrigger>
              <SelectContent>
                {doctors.map((d) => (
                  <SelectItem key={d.id} value={String(d.id)}>
                    {d.fullName}
                    {d.departmentResponse?.name ? ` - ${d.departmentResponse.name}` : ''}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
          <DialogFooter>
            <Button variant='outline' onClick={() => setOpen(false)}>
              Hủy
            </Button>
            <Button onClick={() => mutation.mutate(Number(selected))} disabled={!selected || mutation.isPending}>
              Xác nhận
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  )
}
