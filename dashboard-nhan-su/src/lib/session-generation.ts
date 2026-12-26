/**
 * CHATBOT-HISTORY-FIX5: "thế hệ" phiên đăng nhập của dashboard. Tăng mỗi lần kết thúc phiên (đăng xuất, đổi tài khoản, 401).
 * Mỗi yêu cầu API được đánh dấu thế hệ lúc GỬI và việc có gắn token hay không (không lưu token) để phản hồi đến muộn
 * của phiên cũ — hoặc yêu cầu gửi khi đã đăng xuất — không thể kết thúc/chuyển hướng phiên hiện tại.
 */
let phien = 0
const daGui = new WeakMap<object, { phien: number; coToken: boolean }>()

export const phienHienTai = (): number => phien
export const tangPhien = (): void => { phien += 1 }

export const danhDauYeuCau = (config: object, coToken: boolean): void => {
  daGui.set(config, { phien, coToken })
}

/** true nếu yêu cầu đã gắn token VÀ thuộc phiên hiện tại (chỉ khi đó 401 mới là "phiên hiện tại hết hạn"). */
export const yeuCauCuaPhienHienTai = (config: object | null | undefined): boolean => {
  const d = config ? daGui.get(config) : undefined
  return !!d && d.coToken && d.phien === phien
}
