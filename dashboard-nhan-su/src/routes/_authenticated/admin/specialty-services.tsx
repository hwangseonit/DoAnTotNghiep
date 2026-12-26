/**
 * Quản trị: bật/tắt nhận đặt lịch trực tuyến từng dịch vụ khám chuyên khoa. Phụ thuộc cờ D8-PKG (cột dang_ban có từ migration V2),
 * nên mặc định TẮT (VITE_D8PKG_ENABLED): khi tắt route trả 404 và mã trang không được nạp.
 */

import { Suspense, lazy } from 'react'
import { createFileRoute, notFound } from '@tanstack/react-router'
import { Header } from '@/components/layout/header'
import { Main } from '@/components/layout/main'
import { ProfileDropdown } from '@/components/profile-dropdown'
import { Search as GlobalSearch } from '@/components/search'
import { ThemeSwitch } from '@/components/theme-switch'
import { isD8PkgEnabled } from '@/features/d8pkg/feature-flag'
import { useAuthStore } from '@/stores/auth-store'
import { UserRole } from '@/types/auth'

const Page = lazy(() => import('@/features/admin-specialty').then((m) => ({ default: m.SpecialtyServicesManagement })))

function AdminSpecialtyServicesPage() {
  return (
    <>
      <Header fixed>
        <GlobalSearch />
        <div className='ms-auto flex items-center gap-1'>
          <ThemeSwitch />
          <ProfileDropdown />
        </div>
      </Header>

      <Main className='flex flex-1 flex-col gap-4 sm:gap-6'>
        <Suspense fallback={null}>
          <Page />
        </Suspense>
      </Main>
    </>
  )
}

export const Route = createFileRoute('/_authenticated/admin/specialty-services')({
  beforeLoad: () => {
    if (!isD8PkgEnabled()) throw notFound()
    // chỉ quản trị viên (backend cũng kiểm ADMIN khi ghi); vai trò khác gõ thẳng đường dẫn thì như không có trang
    if (useAuthStore.getState().user?.role !== UserRole.ADMIN) throw notFound()
  },
  component: AdminSpecialtyServicesPage,
})
