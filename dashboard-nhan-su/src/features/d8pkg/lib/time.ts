// Hàm thời gian thuần (không phụ thuộc múi giờ máy): mọi giờ trong D8-PKG là giờ Việt Nam dạng chuỗi YYYY-MM-DD, HH:mm.
export const BUCKET_MINUTES = 30
export const OPEN_FROM = '07:00'
export const OPEN_UNTIL = '17:00' // giờ hoạt động tối đa của nguồn lực (nháp, chờ duyệt)

export const pad = (n: number) => String(n).padStart(2, '0')

export const toMinutes = (hhmm: string): number => {
  const [h, m] = hhmm.split(':')
  return Number(h) * 60 + Number(m)
}

export const fromMinutes = (total: number): string => `${pad(Math.floor(total / 60))}:${pad(total % 60)}`

/** Chuẩn hóa HH:mm hoặc HH:mm:ss thành HH:mm. */
export const hhmm = (time: string): string => time.slice(0, 5)

export const withSeconds = (time: string): string => `${hhmm(time)}:00`

export const shiftOf = (time: string): 'SANG' | 'CHIEU' => (toMinutes(time) < 12 * 60 ? 'SANG' : 'CHIEU')

export const bucketKey = (date: string, minutes: number): string => `${date} ${fromMinutes(Math.floor(minutes / BUCKET_MINUTES) * BUCKET_MINUTES)}`

/** Các khung 30 phút mà [start, start+duration) chạm tới. */
export function bucketsOf(date: string, startMinutes: number, durationMinutes: number): string[] {
  const end = startMinutes + Math.max(durationMinutes, 1)
  const out: string[] = []
  for (let m = Math.floor(startMinutes / BUCKET_MINUTES) * BUCKET_MINUTES; m < end; m += BUCKET_MINUTES) {
    out.push(bucketKey(date, m))
  }
  return out
}

export const addDays = (date: string, days: number): string => {
  const [y, mo, d] = date.split('-').map(Number)
  const dt = new Date(Date.UTC(y, mo - 1, d + days))
  return `${dt.getUTCFullYear()}-${pad(dt.getUTCMonth() + 1)}-${pad(dt.getUTCDate())}`
}

export const dateOf = (iso: string): string => iso.slice(0, 10)

/** So sánh phút kể từ nửa đêm của ngày bất kỳ: dùng cho hạn hủy (hẹn − hiện tại). */
export function minutesBetween(fromDate: string, fromTime: string, toDate: string, toTime: string): number {
  const a = Date.UTC(Number(fromDate.slice(0, 4)), Number(fromDate.slice(5, 7)) - 1, Number(fromDate.slice(8, 10)))
  const b = Date.UTC(Number(toDate.slice(0, 4)), Number(toDate.slice(5, 7)) - 1, Number(toDate.slice(8, 10)))
  return Math.round((b - a) / 60000) + toMinutes(toTime) - toMinutes(fromTime)
}

/** Giờ Việt Nam (UTC+7) của một Date. */
export function vnParts(now: Date): { date: string; time: string } {
  const vn = new Date(now.getTime() + 7 * 3600 * 1000)
  return { date: `${vn.getUTCFullYear()}-${pad(vn.getUTCMonth() + 1)}-${pad(vn.getUTCDate())}`, time: `${pad(vn.getUTCHours())}:${pad(vn.getUTCMinutes())}` }
}
