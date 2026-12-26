import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Save, CheckCircle2, AlertTriangle } from 'lucide-react'
import { toast } from 'sonner'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/textarea'
import { Label } from '@/components/ui/label'
import {
  completeExam,
  saveDraft,
  workflowErrorCode,
  type ClinicalContentPayload,
  type MedicalRecordDetail,
  type WorkflowResult,
} from '../../api/medical-records'

type ExaminationFormProps = {
  medicalRecord: MedicalRecordDetail
  readOnly?: boolean
}

type FormState = {
  symptoms: string
  clinicalExamination: string
  diagnosis: string
  treatmentPlan: string
  note: string
}

const FIELDS: (keyof FormState)[] = ['symptoms', 'clinicalExamination', 'diagnosis', 'treatmentPlan', 'note']

const toForm = (record: MedicalRecordDetail): FormState => ({
  symptoms: record.symptoms ?? '',
  clinicalExamination: record.clinicalExamination ?? '',
  diagnosis: record.diagnosis ?? '',
  treatmentPlan: record.treatmentPlan ?? '',
  note: record.note ?? '',
})

const sameForm = (a: FormState, b: FormState) => FIELDS.every((f) => a[f] === b[f])

/** Đủ 5 trường; ô để trống trên trường đang NULL giữ NULL (không đổi NULL thành chuỗi rỗng). */
const toPayload = (form: FormState, base: MedicalRecordDetail): ClinicalContentPayload => {
  const pick = (f: keyof FormState) => (form[f] === '' && base[f] == null ? null : form[f])
  return {
    symptoms: pick('symptoms'),
    clinicalExamination: pick('clinicalExamination'),
    diagnosis: pick('diagnosis'),
    treatmentPlan: pick('treatmentPlan'),
    note: pick('note'),
  }
}

type Snapshot = { record: MedicalRecordDetail; form: FormState }

/**
 * MEDICAL-WORKFLOW-1: form nội dung khám của bác sĩ được phân công.
 * - Lưu nháp / Hoàn tất gửi đúng nội dung đang nhập kèm dấu vân tay (contentVersion) của bản đã tải.
 * - Bản mới từ server chỉ thay form khi KHÔNG có nội dung chưa lưu; có thì giữ nguyên, không âm thầm ghi đè.
 * - 409 MR_409_STALE: giữ nguyên form, báo phiếu đã đổi; người dùng tự chọn tải bản mới (bỏ nội dung đang nhập).
 * - Chỉ ghi được khi server trả contentVersion (người xem là bác sĩ phân công) và phiếu DANG_KHAM/CHO_XET_NGHIEM.
 */
export function ExaminationForm({ medicalRecord, readOnly = false }: ExaminationFormProps) {
  const queryClient = useQueryClient()

  const [form, setForm] = useState<FormState>(() => toForm(medicalRecord))
  const [base, setBase] = useState<Snapshot>(() => ({ record: medicalRecord, form: toForm(medicalRecord) }))
  const [seenRecord, setSeenRecord] = useState(medicalRecord)
  const [stale, setStale] = useState(false)

  const dirty = !sameForm(form, base.form)

  // Đồng bộ khi prop đổi (refetch): chỉ khi không có nội dung chưa lưu
  if (seenRecord !== medicalRecord) {
    setSeenRecord(medicalRecord)
    if (!dirty) {
      setForm(toForm(medicalRecord))
      setBase({ record: medicalRecord, form: toForm(medicalRecord) })
      setStale(false)
    }
  }

  const isCompleted = medicalRecord.status === 'HOAN_THANH'
  const writableState = medicalRecord.status === 'DANG_KHAM' || medicalRecord.status === 'CHO_XET_NGHIEM'
  const canEdit = !readOnly && writableState && !!base.record.contentVersion
  const isReadOnly = !canEdit

  const isFormComplete =
    form.clinicalExamination.trim() !== '' && form.diagnosis.trim() !== '' && form.treatmentPlan.trim() !== ''

  // Gợi ý phía FE; server kiểm lại (MR_409_LABS_PENDING)
  const pendingLab = medicalRecord.invoiceDetailsResponse?.some((invoice) => {
    const labs = invoice.multipleLab ?? (invoice.singleLab ? [invoice.singleLab] : [])
    return labs.some((lab) => lab.status !== 'HOAN_THANH' && (lab.status as string) !== 'HUY_BO')
  }) ?? false

  const markSaved = (result: WorkflowResult, saved: FormState, payload: ClinicalContentPayload) => {
    setBase({
      record: { ...base.record, ...payload, status: result.status, contentVersion: result.contentVersion },
      form: saved,
    })
    setStale(false)
    queryClient.invalidateQueries({ queryKey: ['medical-record-detail', medicalRecord.id] })
  }

  const onWorkflowError = (error: unknown) => {
    if (workflowErrorCode(error) === 'MR_409_STALE') {
      // api-client đã hiện thông báo của server; giữ nguyên nội dung đang nhập
      setStale(true)
    }
  }

  const draftMutation = useMutation({
    mutationFn: (vars: { form: FormState; payload: ClinicalContentPayload }) =>
      saveDraft(medicalRecord.id, vars.payload, base.record.contentVersion ?? null),
    onSuccess: (result, vars) => {
      markSaved(result, vars.form, vars.payload)
      toast.success(result.outcome === 'ALREADY' ? 'Nội dung không thay đổi' : 'Đã lưu nháp phiếu khám')
    },
    onError: onWorkflowError,
  })

  const completeMutation = useMutation({
    mutationFn: (vars: { form: FormState; payload: ClinicalContentPayload }) =>
      completeExam(medicalRecord.id, vars.payload, base.record.contentVersion ?? null),
    onSuccess: (result, vars) => {
      markSaved(result, vars.form, vars.payload)
      toast.success('Hoàn thành khám bệnh thành công')
    },
    onError: onWorkflowError,
  })

  const submit = (mutation: typeof draftMutation) => {
    const snapshot = { ...form }
    mutation.mutate({ form: snapshot, payload: toPayload(snapshot, base.record) })
  }

  const handleComplete = () => {
    if (!isFormComplete) {
      toast.error('Vui lòng điền đầy đủ thông tin khám bệnh')
      return
    }
    submit(completeMutation)
  }

  const reloadLatest = () => {
    setForm(toForm(medicalRecord))
    setBase({ record: medicalRecord, form: toForm(medicalRecord) })
    setStale(false)
    queryClient.invalidateQueries({ queryKey: ['medical-record-detail', medicalRecord.id] })
  }

  const isUpdating = draftMutation.isPending || completeMutation.isPending

  const field = (id: keyof FormState, label: string, placeholder: string, rows: number, required = false) => (
    <div className='space-y-2'>
      <Label htmlFor={id}>
        {label} {required && <span className='text-destructive'>*</span>}
      </Label>
      <Textarea
        id={id}
        value={form[id]}
        onChange={(e) => setForm({ ...form, [id]: e.target.value })}
        placeholder={placeholder}
        rows={rows}
        disabled={isReadOnly}
      />
    </div>
  )

  return (
    <div className='space-y-6'>
      {stale && (
        <Card className='border-destructive' role='alert'>
          <CardContent className='flex flex-col gap-3 pt-6 sm:flex-row sm:items-center sm:justify-between'>
            <div className='flex items-start gap-2 text-sm'>
              <AlertTriangle className='mt-0.5 h-4 w-4 text-destructive' />
              <span>
                Phiếu khám đã thay đổi từ lúc bạn tải. Nội dung bạn đang nhập vẫn được giữ trên màn hình và chưa được lưu.
              </span>
            </div>
            <Button variant='outline' size='sm' onClick={reloadLatest}>
              Tải bản mới (bỏ nội dung đang nhập)
            </Button>
          </CardContent>
        </Card>
      )}

      <Card>
        <CardHeader>
          <CardTitle>Thông tin khám bệnh</CardTitle>
        </CardHeader>
        <CardContent className='space-y-4'>
          {field('symptoms', 'Triệu chứng', 'Nhập triệu chứng...', 3)}
          {field('clinicalExamination', 'Khám lâm sàng', 'Nhập kết quả khám lâm sàng...', 4, true)}
          {field('diagnosis', 'Chẩn đoán', 'Nhập chẩn đoán...', 3, true)}
          {field('treatmentPlan', 'Kế hoạch điều trị', 'Nhập kế hoạch điều trị...', 4, true)}
          {field('note', 'Ghi chú', 'Nhập ghi chú (nếu có)...', 3)}
        </CardContent>
      </Card>

      {canEdit && (
        <Card>
          <CardContent className='pt-6'>
            <div className='flex flex-col gap-3 sm:flex-row sm:justify-end'>
              <Button onClick={() => submit(draftMutation)} disabled={isUpdating} className='gap-2'>
                <Save className='h-4 w-4' />
                Lưu nháp
              </Button>

              <Button
                variant='default'
                onClick={handleComplete}
                disabled={isUpdating || !isFormComplete || pendingLab}
                className='gap-2 bg-green-600 hover:bg-green-700'
              >
                <CheckCircle2 className='h-4 w-4' />
                Hoàn thành khám
              </Button>
            </div>

            <div className='mt-4 space-y-2 text-sm text-muted-foreground'>
              {dirty && <p>• Có nội dung chưa lưu</p>}
              {!isFormComplete && <p>• Cần điền đầy đủ: Khám lâm sàng, Chẩn đoán, Kế hoạch điều trị</p>}
              {pendingLab && <p>• Nút "Hoàn thành" chỉ khả dụng khi tất cả chỉ định đã hoàn thành</p>}
            </div>
          </CardContent>
        </Card>
      )}

      {isReadOnly && (
        <Card>
          <CardContent className='pt-6'>
            <div className='flex items-center gap-2 text-sm text-muted-foreground'>
              <CheckCircle2 className='h-5 w-5 text-green-600' />
              <span>
                {readOnly
                  ? 'Đang xem phiếu khám - Không thể chỉnh sửa.'
                  : isCompleted
                    ? 'Phiếu khám này đã hoàn thành và không thể chỉnh sửa.'
                    : medicalRecord.status === 'CHO_KHAM'
                      ? 'Phiếu chưa bắt đầu khám. Bấm "Bắt đầu khám" để nhập nội dung.'
                      : 'Bạn không phải bác sĩ được phân công cho phiếu này.'}
              </span>
            </div>
          </CardContent>
        </Card>
      )}
    </div>
  )
}
