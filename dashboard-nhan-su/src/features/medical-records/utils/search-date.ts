/**
 * DASHBOARD-MEDICAL-SEARCH-DATE-FIX: quy tắc ngày/từ khóa dùng chung cho danh sách phiếu của lễ tân và bác sĩ.
 * - Có từ khóa (sau khi bỏ khoảng trắng): tìm trên mọi ngày người gọi được phép xem → KHÔNG gửi `date`.
 * - Từ khóa trống: áp ngày đang chọn, hoặc ngày mặc định (hôm nay).
 * Mã phiếu là UNIQUE nên tìm theo mã không cần giới hạn ngày; backend và phân quyền không đổi.
 */

export const resolveKeyword = (value?: string | null): string | undefined => {
  if (typeof value !== 'string') return undefined
  const trimmed = value.trim()
  return trimmed ? trimmed : undefined
}

/** Ngày đang chọn trên URL, nếu trống thì ngày mặc định. */
export const resolveSelectedDate = (selected: string | undefined | null, defaultDate: string): string =>
  typeof selected === 'string' && selected.trim() !== '' ? selected.trim() : defaultDate

/** Ngày gửi lên API: `undefined` khi đang tìm kiếm (không gửi tham số date), ngược lại là ngày đang chọn. */
export const dateForQuery = (keyword: string | undefined, selectedDate: string): string | undefined =>
  resolveKeyword(keyword) ? undefined : selectedDate
