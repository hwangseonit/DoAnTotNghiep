/**
 * Kiểm lõi in phiếu/hóa đơn D8-R2-FE-fix1 bằng node:test (không DOM, không mạng):
 *   node --test src/features/medical-records/print/print-documents.test.ts
 * Không chứng minh trình duyệt thật in được; chỉ kiểm chọn API, xử lý lỗi tải/rỗng/khung in bị chặn và quyền hiển thị.
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'

import { canPrintRecordDocuments, printServerDocument, type PrintDocumentKind } from './print-documents.ts'

function deps(over: { html?: string; fetchError?: unknown; printOk?: boolean; printThrows?: boolean } = {}) {
  const calls: { kind: PrintDocumentKind; id: number }[] = []
  const printed: string[] = []
  return {
    calls,
    printed,
    value: {
      fetchHtml: async (kind: PrintDocumentKind, id: number) => {
        calls.push({ kind, id })
        if (over.fetchError !== undefined) throw over.fetchError
        return over.html ?? '<html><body>PKL901</body></html>'
      },
      printHtml: (html: string) => {
        if (over.printThrows) throw new Error('blocked')
        printed.push(html)
        return over.printOk ?? true
      },
    },
  }
}

test('in phiếu khám và hóa đơn: gọi đúng loại tài liệu và ID phiếu server, không cần cờ thanh toán', async () => {
  for (const kind of ['medical-record', 'invoice'] as const) {
    const d = deps()
    const result = await printServerDocument(kind, '901', d.value)
    assert.deepEqual(result, { ok: true })
    assert.deepEqual(d.calls, [{ kind, id: 901 }])
    assert.equal(d.printed.length, 1)
  }
})

test('lỗi tải bản in: báo rõ, không gọi in', async () => {
  const d = deps({ fetchError: new Error('network') })
  const result = await printServerDocument('invoice', 901, d.value)
  assert.equal(result.ok, false)
  assert.equal(!result.ok && result.reason, 'LOAD_FAILED')
  assert.equal(d.printed.length, 0)
})

test('bản in rỗng: không in trang trắng', async () => {
  const d = deps({ html: '   ' })
  const result = await printServerDocument('medical-record', 901, d.value)
  assert.equal(!result.ok && result.reason, 'EMPTY')
  assert.equal(d.printed.length, 0)
})

test('trình duyệt chặn/không tạo được khung in: báo PRINT_UNAVAILABLE', async () => {
  for (const over of [{ printOk: false }, { printThrows: true }]) {
    const result = await printServerDocument('invoice', 901, deps(over).value)
    assert.equal(!result.ok && result.reason, 'PRINT_UNAVAILABLE')
    assert.match(!result.ok && result.reason !== 'STALE' ? result.message : '', /chặn/)
  }
})

test('ID phiếu không hợp lệ: không gọi API', async () => {
  for (const id of ['', 'abc', '0', '-3', '1.5']) {
    const d = deps()
    const result = await printServerDocument('invoice', id, d.value)
    assert.equal(!result.ok && result.reason, 'INVALID_ID')
    assert.equal(d.calls.length, 0)
  }
})

test('[fix2] ngữ cảnh đổi trong lúc tải (unmount/đổi phiếu/tài khoản): bỏ kết quả, không in, không báo lỗi', async () => {
  let current = true
  const d = deps()
  const slow = {
    fetchHtml: async (kind: PrintDocumentKind, id: number) => {
      const html = await d.value.fetchHtml(kind, id)
      current = false // ngữ cảnh đổi trước khi response về
      return html
    },
    printHtml: d.value.printHtml,
  }
  const result = await printServerDocument('invoice', 901, slow, () => current)
  assert.deepEqual(result, { ok: false, reason: 'STALE' })
  assert.equal(d.printed.length, 0)

  current = true
  const failing = {
    fetchHtml: async () => {
      current = false
      throw new Error('late failure')
    },
    printHtml: d.value.printHtml,
  }
  assert.deepEqual(await printServerDocument('invoice', 901, failing, () => current), { ok: false, reason: 'STALE' })
})

test('quyền hiển thị thao tác in: chỉ ADMIN/LE_TAN', () => {
  assert.equal(canPrintRecordDocuments('ADMIN'), true)
  assert.equal(canPrintRecordDocuments('LE_TAN'), true)
  assert.equal(canPrintRecordDocuments('BAC_SI'), false)
  assert.equal(canPrintRecordDocuments(null), false)
  assert.equal(canPrintRecordDocuments(undefined), false)
})
