import { useEffect, useRef, useState } from 'react'
import { Loader2, Printer } from 'lucide-react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { useAuthStore } from '@/stores/auth-store'
import { exportInvoiceHtml, exportMedicalRecordHtml } from '../api/medical-records'
import {
  PRINT_DOCUMENT_LABELS,
  printHtmlViaHiddenFrame,
  printServerDocument,
  type HiddenFramePrintHandle,
  type PrintDocumentKind,
} from '../print/print-documents'

const fetchHtml = (kind: PrintDocumentKind, medicalRecordId: number) =>
  kind === 'invoice' ? exportInvoiceHtml(medicalRecordId) : exportMedicalRecordHtml(medicalRecordId)

type PrintDocumentsCardProps = {
  medicalRecordId: string | number
}

/**
 * Phiên ngữ cảnh (phiếu + tài khoản): mỗi lần ngữ cảnh đổi là một object mới, kể cả khi quay lại cùng phiếu/tài khoản
 * (A → B → A) — so sánh theo identity, không theo khóa chuỗi.
 */
type PrintSession = { readonly contextKey: string }
/** Thao tác in đang chạy / lỗi gần nhất; object thao tác là token riêng, gắn với phiên đã khởi tạo nó. */
type PrintOperation = { readonly kind: PrintDocumentKind; readonly session: PrintSession }
type PrintError = { readonly message: string; readonly session: PrintSession }

/**
 * D8-R2-FE-fix1/fix2/fix3/fix4: thao tác in phiếu khám/hóa đơn trên trang phiếu, luôn có (với quyền phù hợp) và dựa trên
 * ID phiếu server; dùng cho phiếu vừa tiếp nhận (CREATED/EXISTING) và phiếu khác. Không yêu cầu thanh toán lại.
 * Response tải muộn bị bỏ nếu component đã unmount hoặc phiên ngữ cảnh đã đổi (đổi phiếu/tài khoản, kể cả quay lại phiếu
 * cũ): không in, không báo lỗi, không đổi trạng thái của phiên/thao tác mới. Khung in được gỡ khi lỗi, sau khi in và khi
 * component kết thúc.
 */
export function PrintDocumentsCard({ medicalRecordId }: PrintDocumentsCardProps) {
  const userId = useAuthStore((state) => state.user?.id ?? null)
  const recordKey = String(medicalRecordId)
  const contextKey = `${userId ?? '-'}:${recordKey}`

  // fix4: phiên mới mỗi khi ngữ cảnh đổi (cập nhật trong render theo mẫu "lưu thông tin từ render trước" của React)
  const [session, setSession] = useState<PrintSession>(() => ({ contextKey }))
  if (session.contextKey !== contextKey) setSession({ contextKey })

  const [operation, setOperation] = useState<PrintOperation | null>(null)
  const [lastError, setLastError] = useState<PrintError | null>(null)
  // trạng thái của phiên cũ không áp lên phiên hiện tại
  const printing = operation?.session === session ? operation.kind : null
  const error = lastError?.session === session ? lastError.message : null

  /**
   * `mounted` tách khỏi ngữ cảnh phiếu/tài khoản: cleanup unmount luôn vô hiệu đúng cờ hiện tại, kể cả khi ngữ cảnh đã
   * được thay sau khi đổi phiếu/tài khoản (fix3).
   */
  const mounted = useRef(false)
  const currentSession = useRef(session)
  const frames = useRef(new Set<HiddenFramePrintHandle>())

  useEffect(() => {
    currentSession.current = session
  }, [session])

  useEffect(() => {
    const activeFrames = frames.current
    mounted.current = true
    return () => {
      mounted.current = false
      for (const frame of activeFrames) frame.dispose()
      activeFrames.clear()
    }
  }, [])

  const handlePrint = async (kind: PrintDocumentKind) => {
    if (printing) return
    const started: PrintOperation = { kind, session }
    // token: còn mount và vẫn đúng phiên đã khởi tạo thao tác (kiểm sau tải, ngay trước in, trước cập nhật lỗi)
    const isCurrent = () => mounted.current && currentSession.current === started.session
    setOperation(started)
    setLastError(null)
    const result = await printServerDocument(kind, recordKey, {
      fetchHtml,
      printHtml: (html) => {
        const handle = printHtmlViaHiddenFrame(html, document)
        if (handle.ok) frames.current.add(handle)
        return handle.ok
      },
    }, isCurrent)
    if (!mounted.current) return
    // chỉ kết thúc đúng thao tác này (so token); thao tác mới hơn của phiên khác giữ nguyên
    setOperation((current) => (current === started ? null : current))
    if (result.ok || result.reason === 'STALE' || !isCurrent()) return
    setLastError({ message: result.message, session: started.session })
    toast.error(`Không in được ${PRINT_DOCUMENT_LABELS[kind]}`, { description: result.message })
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>In giấy tờ</CardTitle>
        <CardDescription>Bản in lấy từ dữ liệu phiếu và hóa đơn đang lưu trên máy chủ.</CardDescription>
      </CardHeader>
      <CardContent className='space-y-3'>
        <div className='flex flex-wrap gap-2'>
          <Button
            variant='outline'
            className='gap-2'
            disabled={printing != null}
            onClick={() => void handlePrint('medical-record')}
          >
            {printing === 'medical-record' ? <Loader2 className='h-4 w-4 animate-spin' /> : <Printer className='h-4 w-4' />}
            In phiếu khám
          </Button>
          <Button
            variant='outline'
            className='gap-2'
            disabled={printing != null}
            onClick={() => void handlePrint('invoice')}
          >
            {printing === 'invoice' ? <Loader2 className='h-4 w-4 animate-spin' /> : <Printer className='h-4 w-4' />}
            In hóa đơn
          </Button>
        </div>
        {error ? <p className='text-sm text-destructive'>{error}</p> : null}
      </CardContent>
    </Card>
  )
}
