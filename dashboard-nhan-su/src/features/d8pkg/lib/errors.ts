// D8-PKG v2.0 mục 13: bảng mã lỗi (nguồn duy nhất cho B). Chuỗi mã tái dùng giữ nguyên chuỗi hiện hành của ErrorCode.java.
// `message` là thông báo hiển thị cho người dùng (tiếng Việt); `hint` gợi ý bước tiếp theo theo ngữ cảnh.

export interface ErrorSpec {
  code: string
  status: number
  message: string
  hint?: string
  group: 'new' | 'reuse'
}

const e = (code: string, status: number, message: string, group: 'new' | 'reuse', hint?: string): ErrorSpec => ({ code, status, message, group, hint })

export const ERROR_TABLE: ErrorSpec[] = [
  // ---- Mới (mục 13) ----
  e('APPT_409_PACKAGE_SLOT_CLOSED', 409, 'Suất khám này không mở hoặc không còn tồn tại.', 'new', 'Chọn suất khác còn mở.'),
  e('APPT_409_PACKAGE_NOT_ON_SALE', 409, 'Gói khám này đang tạm ngừng nhận đặt lịch.', 'new', 'Chọn gói khác hoặc liên hệ phòng khám.'),
  e('APPT_409_PACKAGE_FULL', 409, 'Suất khám này đã hết chỗ.', 'new', 'Chọn giờ khác.'),
  e('APPT_409_PACKAGE_RESOURCE_FULL', 409, 'Phòng hoặc nhân lực cho gói này ở khung giờ đó đã hết chỗ hoặc không khả dụng.', 'new', 'Chọn giờ khác.'),
  e('APPT_409_CANCEL_NOT_ALLOWED', 409, 'Không thể hủy lịch này (quá hạn, sai quyền hoặc sai trạng thái).', 'new', 'Liên hệ quầy lễ tân nếu cần hỗ trợ.'),
  e('APPT_409_CANCEL_AFTER_RECEPTION', 409, 'Lịch đã được tiếp nhận nên không hủy được qua đường này.', 'new'),
  e('RCP_409_RESOURCE_UNAVAILABLE', 409, 'Một số phòng hoặc nhân lực của gói không còn đáp ứng; chưa thể tiếp nhận.', 'new', 'Báo quản trị viên để thay nguồn lực hoặc hủy lịch.'),
  e('RCP_409_PACKAGE_VERSION_MISSING', 409, 'Phiên bản gói đã chốt khi đặt không còn; cần quản trị viên xử lý.', 'new'),
  e('STEP_409_ORDER', 409, 'Chưa thể thực hiện bước này vì còn bước tiên quyết chưa xong.', 'new'),
  e('STEP_409_STATE', 409, 'Trạng thái bước không cho phép thao tác này.', 'new'),
  e('STEP_409_SKIP_REQUIRED', 409, 'Bước bắt buộc không được bỏ qua.', 'new'),
  e('STEP_409_STALE', 409, 'Bước vừa được người khác thay đổi. Tải lại rồi thử lại.', 'new'),
  e('STEP_403_FORBIDDEN', 403, 'Bạn không có quyền thao tác bước này.', 'new'),
  e('STEP_404_NOT_FOUND', 404, 'Không tìm thấy phiếu hoặc bước.', 'new'),
  e('MR_409_STEPS_PENDING', 409, 'Còn bước bắt buộc chưa hoàn thành, chưa thể hoàn tất phiếu.', 'new'),
  e('ADM_409_CAPACITY_BELOW_HELD', 409, 'Sức chứa mới thấp hơn số chỗ đang giữ. Không có lịch nào bị hủy.', 'new', 'Chờ lịch được thực hiện hoặc hủy trước khi giảm.'),
  e('ADM_409_RESOURCE_HAS_BOOKINGS', 409, 'Còn lịch hoặc tiến trình đang dùng nguồn lực này.', 'new', 'Xem danh sách bị ảnh hưởng rồi thay nguồn lực hoặc hủy lịch.'),
  e('ADM_409_ALLOCATION_CONFLICT', 409, 'Bác sĩ đã được phân bổ cho nhóm khác ở khung giờ này.', 'new'),
  e('ADM_409_STALE', 409, 'Dữ liệu vừa được người khác thay đổi. Tải lại rồi thử lại.', 'new'),
  e('ADM_400_STEP_GRAPH_INVALID', 400, 'Phụ thuộc giữa các bước không hợp lệ (có chu trình hoặc tham chiếu sai).', 'new'),
  e('ADM_400_OFFSET_INVALID', 400, 'Thời điểm bắt đầu của bước sớm hơn lúc bước tiên quyết kết thúc.', 'new'),
  e('ADM_400_SLOT_OUT_OF_HOURS', 400, 'Bước cuối của gói vượt giờ hoạt động nếu mở suất ở giờ này.', 'new'),
  e('APPT_400_CANCEL_REASON', 400, 'Lễ tân hoặc quản trị viên phải ghi lý do khi hủy lịch.', 'new'),
  e('STEP_400_SKIP_REASON', 400, 'Phải ghi lý do khi bỏ qua bước.', 'new'),
  e('ADM_400_EXAM_STEP_REQUIRED', 400, 'Gói phải có bước Khám bắt buộc với phòng và nhóm bác sĩ hợp lệ (nhóm đang hoạt động, cùng khoa với phòng, khoa còn bác sĩ hoạt động).', 'new', 'Thêm hoặc sửa bước Khám (bắt buộc, có phòng và nhóm nhân lực cùng khoa) rồi tạo phiên bản lại; bật bán một gói không có bước Khám hợp lệ cũng bị chặn.'),
  e('ADM_409_ADJUST_STATE', 409, 'Chỉ điều chỉnh nguồn lực cho lịch đang chờ tiếp nhận.', 'new'),
  e('ADM_403_FORBIDDEN', 403, 'Chỉ quản trị viên được thực hiện thao tác này.', 'new'),
  // ---- Tái dùng nguyên chuỗi hiện hành ----
  e('APPT_409_PATIENT', 409, 'Bệnh nhân đã có lịch hẹn trùng khung giờ.', 'reuse', 'Chọn giờ khác.'),
  e('APPT_409_LOCK', 409, 'Đang có thao tác khác trên lịch này, vui lòng thử lại.', 'reuse'),
  e('APPT_409_RETRY', 409, 'Lịch vừa được thay đổi bởi thao tác khác, vui lòng tải lại.', 'reuse'),
  e('APPT_400_TARGET', 400, 'Lịch hẹn phải chọn đúng một trong bác sĩ hoặc dịch vụ.', 'reuse'),
  e('APPT_400_REQ', 400, 'Thiếu bệnh nhân, ngày hoặc giờ khám.', 'reuse'),
  e('APPT_400_DATE', 400, 'Ngày khám nằm ngoài khoảng được phép đặt.', 'reuse'),
  e('APPT_400_PAST', 400, 'Giờ khám phải ở tương lai.', 'reuse'),
  e('APPT_400_SERVICE', 400, 'Gói không tồn tại hoặc không được phép đặt lịch.', 'reuse'),
  e('APPT_403', 403, 'Bạn không có quyền thực hiện thao tác này.', 'reuse'),
  e('APPT_404', 404, 'Không tìm thấy lịch hẹn.', 'reuse'),
  e('APPT_409_CHANGE_DISABLED', 409, 'Chưa hỗ trợ đổi lịch hoặc đổi trạng thái lịch qua chức năng này.', 'reuse'),
  e('RCP_409_DATE', 409, 'Chỉ tiếp nhận lịch hẹn đúng ngày hẹn.', 'reuse'),
  e('RCP_400_PAYMENT', 400, 'Cần xác nhận đã thu đủ tiền gói trước khi tiếp nhận.', 'reuse'),
  e('RCP_409_STATUS', 409, 'Chỉ tiếp nhận lịch ở trạng thái đã xác nhận.', 'reuse'),
  e('RCP_409_CONFLICT', 409, 'Xung đột khi ghi dữ liệu tiếp nhận; tải lại kết quả theo lịch hẹn.', 'reuse'),
  e('RCP_409_INCONSISTENT', 409, 'Lịch, phiếu và hóa đơn mâu thuẫn: cần đối soát.', 'reuse'),
  e('RCP_409_UNRECONCILED', 409, 'Lịch đã hoàn thành nhưng không có phiếu: cần đối soát.', 'reuse'),
  e('RCP_409_USE_RECEPTION', 409, 'Phải tiếp nhận lịch qua chức năng tiếp nhận.', 'reuse'),
  e('RCP_409_TARGET', 409, 'Lịch không có đúng một bác sĩ/dịch vụ hoặc thiếu bệnh nhân.', 'reuse'),
  e('MR_409_LABS_PENDING', 409, 'Còn chỉ định chưa hoàn thành.', 'reuse'),
  e('MR_409_COMPLETED', 409, 'Phiếu khám đã hoàn tất, không thể sửa.', 'reuse'),
  e('MR_400_INCOMPLETE', 400, 'Cần điền đầy đủ nội dung khám trước khi hoàn tất.', 'reuse'),
  e('MR_400_REQ', 400, 'Thiếu hoặc sai dữ liệu yêu cầu của phiếu khám.', 'reuse'),
  e('MR_403', 403, 'Không có quyền thao tác trên phiếu khám này.', 'reuse'),
  e('MR_404', 404, 'Không tìm thấy phiếu khám.', 'reuse'),
  e('MR_409_STALE', 409, 'Phiếu khám đã thay đổi từ lúc tải; tải lại trước khi lưu.', 'reuse'),
  e('MR_409_USE_ACTION', 409, 'Endpoint cũ đã ngừng; dùng lệnh tương ứng của phiếu.', 'reuse'),
  e('LAB_409_PACKAGE', 409, 'Không thể xóa chỉ định thuộc gói khám.', 'reuse'),
  e('PAY_409_ALREADY_PAID', 409, 'Khoản này đã được thu.', 'reuse'),
  e('PAY_409_AMOUNT', 409, 'Số tiền thu khác số còn phải thu; tải lại phiếu.', 'reuse'),
  e('PAY_409_UNRECONCILED', 409, 'Số liệu hóa đơn không khớp; cần đối soát.', 'reuse'),
  // ---- Có ở backend (ErrorCode.java), nằm trên luồng đặt/hủy/tiếp nhận gói; chuỗi và HTTP status lấy theo source backend ----
  e('APPT_400_PATIENT', 400, 'Bệnh nhân không hợp lệ.', 'reuse'),
  e('APPT_400_STATUS', 400, 'Thiếu hoặc sai mã lịch hẹn hoặc trạng thái yêu cầu.', 'reuse'),
  e('APPT_409_SERVICE_ONLINE_CLOSED', 409, 'Chưa mở đặt trực tuyến cho dịch vụ này.', 'reuse', 'Chọn một gói khám đang mở bán.'),
  e('RCP_400_REQ', 400, 'Thiếu hoặc sai mã lịch hẹn cần tiếp nhận.', 'reuse'),
  e('RCP_409_SERVICE_UNSUPPORTED', 409, 'Chưa hỗ trợ tiếp nhận lịch hẹn theo dịch vụ này.', 'reuse'),
  e('RCP_409_AMOUNT', 409, 'Giá trên lịch hẹn không hợp lệ (thiếu hoặc âm).', 'reuse'),
  e('REQ_400_MALFORMED', 400, 'Dữ liệu gửi lên sai định dạng.', 'reuse'),
  e('ADM_400_REQUEST', 400, 'Yêu cầu quản trị gói khám thiếu hoặc sai dữ liệu.', 'new'), // B thêm; chờ chốt với A
  e('AUTH_401_REQUIRED', 401, 'Cần đăng nhập để thực hiện thao tác này.', 'reuse'),
  // Backend trả HTTP 400 (không phải 401) cho hai mã token này: không suy trạng thái đăng nhập từ HTTP status.
  e('TOKEN_401', 400, 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.', 'reuse'),
  e('JWT_401', 400, 'Phiên đăng nhập không hợp lệ. Vui lòng đăng nhập lại.', 'reuse'),
  e('PATIENT_403', 403, 'Không có quyền thao tác hồ sơ bệnh nhân này.', 'reuse'),
  e('AUTH_403_PATIENT', 403, 'Tài khoản chưa có hồ sơ bệnh nhân.', 'reuse'),
  // ---- Mã phía client (adapter HTTP tự sinh, KHÔNG phải mã nghiệp vụ của backend) ----
  e('CLIENT_NETWORK', 0, 'Không kết nối được tới máy chủ. Kiểm tra mạng hoặc địa chỉ API.', 'new'),
  e('CLIENT_DECODE', 0, 'Máy chủ trả dữ liệu không đọc được. Kết quả thao tác chưa xác định, hãy tải lại trước khi thử lại.', 'new'),
  e('CLIENT_HTTP_NOT_AVAILABLE', 0, 'Chức năng này chưa có API ở backend nên chưa dùng được ở chế độ HTTP.', 'new'),
  e('CLIENT_COMPLETE_NEEDS_CONTENT', 0, 'Hoàn tất phiếu cần nội dung khám (khám lâm sàng, chẩn đoán, kế hoạch điều trị) và phiên bản nội dung. Hoàn tất ở màn Khám bệnh.', 'new'),
  e('CLIENT_EXTRA_NEEDS_SERVICE', 0, 'Thêm chỉ định phát sinh cần chọn dịch vụ xét nghiệm (mã dịch vụ).', 'new'),
  e('CLIENT_EXTRA_UNMAPPED', 0, 'Không ghép được khoản phát sinh với dòng hóa đơn (thiếu mã dịch vụ hoặc số dòng không khớp). Tải lại phiếu; nếu vẫn lỗi hãy báo B.', 'new'),
  e('CLIENT_HTTP_ERROR', 0, 'Máy chủ trả lỗi không theo khuôn {data, message}.', 'new'),
]

const BY_CODE = new Map(ERROR_TABLE.map((spec) => [spec.code, spec]))

export const errorSpec = (code: string): ErrorSpec | undefined => BY_CODE.get(code)

export class AppError extends Error {
  readonly code: string
  readonly status: number
  readonly hint?: string
  readonly details?: unknown

  constructor(code: string, details?: unknown, overrideMessage?: string, httpStatus?: number) {
    const spec = BY_CODE.get(code)
    super(overrideMessage ?? spec?.message ?? code)
    this.name = 'AppError'
    this.code = code
    // Có phản hồi HTTP thì dùng status THẬT của nó; mock (không có phản hồi) dùng status theo bảng; mã lạ không mặc định 500 khi biết status.
    this.status = httpStatus ?? spec?.status ?? 500
    this.hint = spec?.hint
    this.details = details
  }
}

/** Chuẩn hóa lỗi bất kỳ (từ mock hoặc HTTP `{code, message}`) thành nội dung hiển thị. Mã lạ vẫn hiện được. */
export function describeError(err: unknown): { code: string; status: number; message: string; hint?: string; details?: unknown } {
  if (err instanceof AppError) {
    return { code: err.code, status: err.status, message: err.message, hint: err.hint, details: err.details }
  }
  const raw = err as { code?: string; message?: string; status?: number; response?: { status?: number; data?: { code?: string; data?: unknown; message?: string } } }
  // Backend: { data: "<MÃ>", message }. Ưu tiên mã này; raw.code của axios (vd. ERR_BAD_REQUEST) chỉ là mã mạng, không được che mã nghiệp vụ.
  const bodyCode = typeof raw?.response?.data?.data === 'string' ? raw.response.data.data : undefined
  const code = bodyCode ?? raw?.response?.data?.code ?? raw?.code ?? 'UNKNOWN'
  const spec = BY_CODE.get(code)
  return {
    code,
    status: spec?.status ?? raw?.status ?? raw?.response?.status ?? 500,
    message: spec?.message ?? raw?.response?.data?.message ?? raw?.message ?? 'Có lỗi xảy ra, vui lòng thử lại.',
    hint: spec?.hint,
  }
}
