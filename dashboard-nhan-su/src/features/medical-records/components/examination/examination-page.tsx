import { useState, useEffect } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, PlayCircle } from 'lucide-react'
import { Link, useNavigate } from '@tanstack/react-router'
import { Button } from '@/components/ui/button'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { Card } from '@/components/ui/card'
import { useToast } from '@/hooks/use-toast'
import {
  fetchMedicalRecordDetail,
  startExam,
} from '../../api/medical-records'
import { fetchPatient } from '@/features/patients/api/patients'
import { PatientInfo } from './patient-info'
import { ExaminationForm } from './examination-form'
import { LabOrders } from './lab-orders'
import { PrescriptionTab } from './prescription'
import { MedicalHistory } from './medical-history'

type ExaminationPageProps = {
  id: string
  fromRecordId?: string
  /** Mở từ trang tiến trình gói khám D8-PKG: nút quay lại về đó (trang đó tải lại trạng thái phiếu). */
  returnTo?: 'd8pkg-progress'
  /** MEDICAL-WORKFLOW-1: trang xem phiếu của bác sĩ (không thu tiền/in, không ghi). */
  viewOnly?: boolean
}

export function ExaminationPage({ id, fromRecordId, returnTo, viewOnly = false }: ExaminationPageProps) {
  const { toast } = useToast()
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  // Check if viewing history (has fromRecordId)
  const isViewingHistory = !!fromRecordId
  const isReadOnlyPage = isViewingHistory || viewOnly

  // Set default tab based on mode
  // - When viewing history (from medical history): Default to 'examination'
  // - When normal examination: Default to 'patient-info'
  const [activeTab, setActiveTab] = useState(
    isViewingHistory ? 'examination' : 'patient-info'
  )

  // Update tab when isViewingHistory changes (e.g., when navigating from history)
  useEffect(() => {
    if (isViewingHistory) {
      setActiveTab('examination')
    }
  }, [isViewingHistory, id])

  // Fetch medical record detail
  const { data: medicalRecord, isLoading: isLoadingRecord } = useQuery({
    queryKey: ['medical-record-detail', id],
    queryFn: () => fetchMedicalRecordDetail(id),
  })

  // Fetch patient detail
  const { data: patient, isLoading: isLoadingPatient } = useQuery({
    queryKey: ['patient', medicalRecord?.patientId],
    queryFn: () =>
      medicalRecord?.patientId ? fetchPatient(medicalRecord.patientId) : Promise.resolve(null),
    enabled: !!medicalRecord?.patientId,
  })

  // MEDICAL-WORKFLOW-1: mở trang KHÔNG ghi. Bắt đầu/nhận phiếu là thao tác tường minh (POST /start); server quyết định
  // quyền (phiếu của mình hoặc phiếu chung của khoa) và chống nhận trùng. Lỗi nghiệp vụ do api-client hiển thị.
  const startMutation = useMutation({
    mutationFn: () => startExam(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['medical-record-detail', id] })
      toast({
        title: 'Thành công',
        description: 'Đã bắt đầu khám bệnh',
      })
    },
  })

  if (isLoadingRecord || isLoadingPatient) {
    return (
      <div className='flex h-96 items-center justify-center'>
        <div className='text-center'>
          <div className='mb-4 text-lg font-medium'>Đang tải thông tin...</div>
        </div>
      </div>
    )
  }

  if (!medicalRecord) {
    return (
      <div className='flex h-96 items-center justify-center'>
        <div className='text-center'>
          <div className='mb-4 text-lg font-medium text-destructive'>
            Không tìm thấy phiếu khám
          </div>
          <Link to='/doctor-medical-records'>
            <Button variant='outline'>
              <ArrowLeft className='mr-2 h-4 w-4' />
              Quay lại
            </Button>
          </Link>
        </div>
      </div>
    )
  }

  const handleBackToOriginalRecord = () => {
    if (fromRecordId) {
      navigate({
        to: '/doctor-medical-records/examine/$id',
        params: { id: fromRecordId },
      })
    }
  }

  // Ghi chỉ định/đơn thuốc: chỉ khi server trả contentVersion (người xem là bác sĩ phân công) và phiếu đang khám
  const canEdit =
    !isReadOnlyPage &&
    !!medicalRecord.contentVersion &&
    (medicalRecord.status === 'DANG_KHAM' || medicalRecord.status === 'CHO_XET_NGHIEM')
  const canStart = !isReadOnlyPage && medicalRecord.status === 'CHO_KHAM'

  return (
    <div className='flex flex-col gap-6'>
      {/* Header */}
      <div className='flex items-center justify-between'>
        <div className='flex items-center gap-4'>
          {isViewingHistory ? (
            <Button variant='outline' size='icon' onClick={handleBackToOriginalRecord} aria-label='Quay lại phiếu đang khám'>
              <ArrowLeft className='h-4 w-4' />
            </Button>
          ) : returnTo === 'd8pkg-progress' ? (
            <Link to='/d8pkg/progress'>
              <Button variant='outline' size='icon' aria-label='Quay lại tiến trình gói khám'>
                <ArrowLeft className='h-4 w-4' />
              </Button>
            </Link>
          ) : (
            <Link to='/doctor-medical-records'>
              <Button variant='outline' size='icon'>
                <ArrowLeft className='h-4 w-4' />
              </Button>
            </Link>
          )}
          <div>
            <h1 className='text-2xl font-bold'>
              {isViewingHistory ? 'Lịch sử khám bệnh' : viewOnly ? 'Phiếu khám' : 'Khám bệnh'}
            </h1>
            <p className='text-sm text-muted-foreground'>
              Mã phiếu: {medicalRecord.code} | Bệnh nhân: {medicalRecord.patientName}
            </p>
          </div>
        </div>
        {canStart && (
          <Button onClick={() => startMutation.mutate()} disabled={startMutation.isPending} className='gap-2'>
            <PlayCircle className='h-4 w-4' />
            Bắt đầu khám
          </Button>
        )}
      </div>

      {/* Tabs */}
      <Card className='p-6'>
        <Tabs value={activeTab} onValueChange={setActiveTab}>
          <TabsList className={`grid w-full ${isReadOnlyPage ? 'grid-cols-4' : 'grid-cols-5'}`}>
            <TabsTrigger value='patient-info'>Thông tin BN</TabsTrigger>
            <TabsTrigger value='examination'>Khám bệnh</TabsTrigger>
            <TabsTrigger value='lab-orders'>Chỉ định</TabsTrigger>
            <TabsTrigger value='prescription'>Đơn thuốc</TabsTrigger>
            {!isReadOnlyPage && <TabsTrigger value='history'>Lịch sử</TabsTrigger>}
          </TabsList>

          <TabsContent value='patient-info' className='mt-6'>
            <PatientInfo patient={patient || null} />
          </TabsContent>

          <TabsContent value='examination' className='mt-6'>
            {/* key: đổi phiếu (điều hướng lịch sử) thì dựng lại form, không mang nội dung chưa lưu sang phiếu khác */}
            <ExaminationForm key={medicalRecord.id} medicalRecord={medicalRecord} readOnly={isReadOnlyPage} />
          </TabsContent>

          <TabsContent value='lab-orders' className='mt-6'>
            <LabOrders medicalRecord={medicalRecord} readOnly={!canEdit} />
          </TabsContent>

          <TabsContent value='prescription' className='mt-6'>
            <PrescriptionTab medicalRecord={medicalRecord} readOnly={!canEdit} />
          </TabsContent>

          {!isReadOnlyPage && (
            <TabsContent value='history' className='mt-6'>
              {medicalRecord.patientId ? (
                <MedicalHistory
                  patientId={medicalRecord.patientId}
                  currentRecordId={medicalRecord.id}
                />
              ) : (
                <div className='text-center py-8 text-muted-foreground'>
                  Không có thông tin bệnh nhân
                </div>
              )}
            </TabsContent>
          )}
        </Tabs>
      </Card>
    </div>
  )
}
