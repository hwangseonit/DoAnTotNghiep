// Tính năng gói khám D8-PKG MẶC ĐỊNH TẮT. Bật bằng VITE_D8PKG_ENABLED=true (đúng chuỗi "true"). Khi tắt: không có mục menu, các
// route /d8pkg/* trả 404 và không nạp mã của tính năng (trang tải lười), nên cấu hình D8 sai không thể làm hỏng ứng dụng.
export const isD8PkgEnabled = (): boolean => import.meta.env.VITE_D8PKG_ENABLED === 'true'
