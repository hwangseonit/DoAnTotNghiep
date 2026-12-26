/**
 * D8-R2-FE-fix1/fix2: in phiếu khám / hóa đơn từ dữ liệu server (GET /api/html/medical-record/{id},
 * GET /api/html/invoice/{medicalRecordId}), dùng lại API xuất HTML hiện có. Không phụ thuộc cờ thanh toán cục bộ:
 * nội dung in (kể cả số đã thu, người thu) do server dựng.
 *
 * Lõi không import để kiểm bằng `node --test`; tải HTML và in thật được truyền vào qua `PrintDeps`.
 * fix2: kiểm ngữ cảnh (`isCurrent`) sau khi tải và ngay trước khi in, để response muộn của phiếu/tài khoản/component
 * cũ không mở bản in; khung in luôn được dọn ở đường thành công lẫn lỗi.
 */

export type PrintDocumentKind = 'medical-record' | 'invoice'

export type PrintFailureReason = 'INVALID_ID' | 'LOAD_FAILED' | 'EMPTY' | 'PRINT_UNAVAILABLE'

export type PrintResult =
  | { ok: true }
  | { ok: false; reason: PrintFailureReason; message: string }
  /** Ngữ cảnh đã đổi (unmount, đổi phiếu/tài khoản): bỏ kết quả, không in, không báo lỗi. */
  | { ok: false; reason: 'STALE' }

export interface PrintDeps {
  fetchHtml: (kind: PrintDocumentKind, medicalRecordId: number) => Promise<string>
  /** Đưa HTML vào khung in của trình duyệt; false nếu không tạo được khung/không gọi được lệnh in. */
  printHtml: (html: string) => boolean
}

export const PRINT_DOCUMENT_LABELS: Record<PrintDocumentKind, string> = {
  'medical-record': 'phiếu khám',
  invoice: 'hóa đơn',
}

/** Chỉ lễ tân/quản trị có thao tác in trên trang phiếu của lễ tân (cùng nhóm quyền với tiếp nhận). */
export function canPrintRecordDocuments(role: string | null | undefined): boolean {
  return role === 'ADMIN' || role === 'LE_TAN'
}

export async function printServerDocument(
  kind: PrintDocumentKind,
  medicalRecordId: number | string,
  deps: PrintDeps,
  isCurrent: () => boolean = () => true,
): Promise<PrintResult> {
  const label = PRINT_DOCUMENT_LABELS[kind]
  const id = typeof medicalRecordId === 'number' ? medicalRecordId : Number(medicalRecordId)
  if (!Number.isInteger(id) || id <= 0) {
    return { ok: false, reason: 'INVALID_ID', message: `Mã phiếu không hợp lệ, không thể in ${label}.` }
  }
  let html: string
  try {
    html = await deps.fetchHtml(kind, id)
  } catch {
    if (!isCurrent()) return { ok: false, reason: 'STALE' }
    return { ok: false, reason: 'LOAD_FAILED', message: `Không tải được bản in ${label} từ máy chủ. Vui lòng thử lại.` }
  }
  // Kiểm ngữ cảnh ngay trước khi tạo khung/in
  if (!isCurrent()) return { ok: false, reason: 'STALE' }
  if (typeof html !== 'string' || html.trim() === '') {
    return { ok: false, reason: 'EMPTY', message: `Máy chủ trả bản in ${label} rỗng; không có gì để in.` }
  }
  let printed = false
  try {
    printed = deps.printHtml(html)
  } catch {
    printed = false
  }
  if (!printed) {
    return {
      ok: false,
      reason: 'PRINT_UNAVAILABLE',
      message: `Trình duyệt không mở được khung in ${label} (có thể bị chặn). Hãy cho phép in rồi thử lại.`,
    }
  }
  return { ok: true }
}

export interface HiddenFramePrintOptions {
  /** Lệnh in trên cửa sổ của khung (mặc định focus() + print()); tách ra để test DOM thay thế. */
  print?: (frameWindow: Window) => void
  /** Thời gian giữ khung sau khi gọi in (ms) trước khi gỡ. */
  removeDelayMs?: number
}

export interface HiddenFramePrintHandle {
  ok: boolean
  /** Gỡ khung ngay (và hủy hẹn giờ gỡ); gọi được nhiều lần. Dùng khi component kết thúc. */
  dispose: () => void
}

/**
 * In HTML qua iframe ẩn (cùng cách form tạo phiếu đang dùng; không mở cửa sổ mới). Khung được gỡ:
 * - ngay lập tức nếu không có cửa sổ/tài liệu khung hoặc write/focus/print ném lỗi;
 * - sau `removeDelayMs` nếu in thành công;
 * - khi gọi `dispose()` (component unmount).
 */
export function printHtmlViaHiddenFrame(
  html: string,
  doc: Document,
  options: HiddenFramePrintOptions = {},
): HiddenFramePrintHandle {
  const print = options.print ?? ((w: Window) => {
    w.focus()
    w.print()
  })
  const removeDelayMs = options.removeDelayMs ?? 1000
  const iframe = doc.createElement('iframe')
  iframe.style.display = 'none'
  iframe.setAttribute('data-print-frame', 'true')
  let timer: ReturnType<typeof setTimeout> | null = null
  const dispose = () => {
    if (timer != null) {
      clearTimeout(timer)
      timer = null
    }
    if (iframe.parentNode) iframe.parentNode.removeChild(iframe)
  }
  try {
    doc.body.appendChild(iframe)
    const frameWindow = iframe.contentWindow
    const frameDoc = frameWindow?.document
    if (!frameWindow || !frameDoc) {
      dispose()
      return { ok: false, dispose }
    }
    frameDoc.open()
    frameDoc.write(html)
    frameDoc.close()
    print(frameWindow)
  } catch {
    dispose()
    return { ok: false, dispose }
  }
  timer = setTimeout(dispose, removeDelayMs)
  return { ok: true, dispose }
}
