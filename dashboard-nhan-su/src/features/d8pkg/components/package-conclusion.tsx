import { useState, type FormEvent } from 'react'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/textarea'
import { fetchMedicalRecordDetail, type ClinicalContentPayload, type MedicalRecordDetail } from '@/features/medical-records/api/medical-records'
import type { ReceptionResult } from '../lib'
import { useD8Action, useD8Query } from '../store'
import { ErrorNotice, STEP_LABEL } from './common'

export function PackageConclusion({ record, userId }: { record: ReceptionResult; userId: number }) {
  const { run, busy, error } = useD8Action()
  // Backend báo người xem có đọc được tổng hợp không (labSummaryReadable); false thì không gọi (tránh 403) và nói rõ lý do.
  const readable = record.labSummaryReadable !== false
  const summary = useD8Query((api) => readable ? api.getLabSummary(record.recordId) : Promise.resolve(undefined),
    [userId, record.recordId, readable, record.steps.map((step) => `${step.stepId}:${step.state}:${step.version}`).join(',')])
  const exam = summary.data?.exam
  const examStep = exam ? record.steps.find((step) => step.stepId === exam.stepId) : undefined
  const ownsRunningStep = exam?.state === 'DANG_THUC_HIEN' && (examStep?.permissions?.canConclude === true ||
    record.steps.some((step) => step.stepId === exam.stepId && step.performedById === userId))
  const detail = useD8Query(() => ownsRunningStep ? fetchMedicalRecordDetail(String(record.recordId)) : Promise.resolve(null),
    [userId, record.recordId, ownsRunningStep])
  const requiredDone = record.steps.every((step) => !step.required || step.stepId === exam?.stepId || step.state === 'HOAN_THANH')

  return (
    <section className='space-y-4 border-t pt-5' aria-label='Kết quả và kết luận gói khám'>
      {!readable ? <p role='status' className='text-sm'>Chưa đọc được kết quả tổng hợp: cần chờ mọi xét nghiệm hoàn tất (hoặc phiếu đã giao cho bác sĩ khác).</p> : null}
      {readable && summary.loading ? <p role='status'>Đang tải tổng hợp xét nghiệm…</p> : null}
      <ErrorNotice error={summary.error ?? detail.error ?? error} />
      {summary.data ? (
        <>
          <h3 className='font-medium'>Kết quả xét nghiệm{summary.data.packageName ? ` · ${summary.data.packageName}` : ''}</h3>
          <div className='grid gap-3 md:grid-cols-2 empty:hidden'>
          {summary.data.labs.map((lab) => (
            <div key={lab.stepId} className='min-w-0 space-y-1.5 break-words rounded-lg border bg-muted/20 p-4 text-sm'>
              <h4 className='font-medium'>{lab.name}{lab.room ? ` · ${lab.room}` : ''}</h4>
              <p>{STEP_LABEL[lab.state]}</p>
              {lab.summary ? <p>Kết luận xét nghiệm: {lab.summary}</p> : null}
              {lab.explanation ? <p>Giải thích: {lab.explanation}</p> : null}
              {lab.note ? <p>Ghi chú: {lab.note}</p> : null}
              {lab.values.length ? (
                <ul className='space-y-1'>
                  {lab.values.map((value, index) => (
                    <li key={index}>{value.name}: {value.value ?? '—'} {value.unit ?? ''}{value.range ? ` · Tham chiếu ${value.range}` : ''}</li>
                  ))}
                </ul>
              ) : null}
            </div>
          ))}
          </div>
          {exam && summary.data.canStartExam && record.recordStatus !== 'HOAN_THANH' && (examStep?.permissions ? examStep.permissions.canStart : true) ? (
            <Button size='sm' disabled={busy} onClick={() => run((api) => api.stepCommand(record.recordId, exam.stepId, 'start', { expectedVersion: exam.version }), 'Đã nhận bước khám.')}>
              Nhận bước khám
            </Button>
          ) : null}
          {exam?.state === 'CHO' && !summary.data.canStartExam ? <p className='text-sm'>Chờ các bước bắt buộc trước khi nhận khám.</p> : null}
          {exam && ownsRunningStep && detail.data?.contentVersion && String(detail.data.id) === String(record.recordId) ? (
            <ConclusionForm
              key={exam.stepId}
              detail={detail.data}
              stepVersion={exam.version}
              disabled={busy || !requiredDone || !summary.data.labsDone || record.recordStatus === 'HOAN_THANH' ||
                (examStep?.permissions ? !examStep.permissions.canConclude : false)}
              onSubmit={(content, expectedVersion, expectedStepVersion) => run(
                (api) => api.concludeStep(record.recordId, exam.stepId, { ...content, expectedVersion, expectedStepVersion }),
                'Đã lưu kết luận và hoàn thành phiếu.',
              )}
            />
          ) : null}
        </>
      ) : null}
    </section>
  )
}

const fields = [
  { name: 'symptoms', label: 'Triệu chứng', required: false },
  { name: 'clinicalExamination', label: 'Khám lâm sàng', required: true },
  { name: 'diagnosis', label: 'Chẩn đoán', required: true },
  { name: 'treatmentPlan', label: 'Kế hoạch điều trị', required: true },
  { name: 'note', label: 'Ghi chú bác sĩ', required: false },
] as const

function ConclusionForm({ detail, stepVersion, disabled, onSubmit }: {
  detail: MedicalRecordDetail
  stepVersion: number
  disabled: boolean
  onSubmit: (content: ClinicalContentPayload, expectedVersion: string | null, expectedStepVersion: number) => void
}) {
  const [base] = useState({ contentVersion: detail.contentVersion ?? null, stepVersion })
  const [content, setContent] = useState<ClinicalContentPayload>({
    symptoms: detail.symptoms ?? null,
    clinicalExamination: detail.clinicalExamination ?? null,
    diagnosis: detail.diagnosis ?? null,
    treatmentPlan: detail.treatmentPlan ?? null,
    note: detail.note ?? null,
  })
  const ready = fields.every(({ name, required }) => !required || !!content[name]?.trim())
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!disabled && ready) onSubmit(content, base.contentVersion, base.stepVersion)
  }

  return (
    <form onSubmit={submit} className='grid gap-4 md:grid-cols-2'>
      {fields.map(({ name, label, required }) => (
        <label key={name} className='min-w-0 space-y-1.5 text-sm font-medium last-of-type:md:col-span-2'>
          <span>{label}</span>
          <Textarea className='min-h-20 font-normal' value={content[name] ?? ''} required={required} onChange={(event) => setContent({ ...content, [name]: event.target.value })} />
        </label>
      ))}
      <div className='flex justify-end md:col-span-2'>
        <Button type='submit' disabled={disabled || !ready}>Lưu kết luận và hoàn thành</Button>
      </div>
    </form>
  )
}
