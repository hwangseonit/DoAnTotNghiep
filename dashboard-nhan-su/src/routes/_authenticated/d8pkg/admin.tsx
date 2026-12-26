/**
 * D8-PKG (quản trị): tính năng mặc định TẮT (VITE_D8PKG_ENABLED). Trang tải lười để cấu hình D8 không ảnh hưởng ứng dụng khi tắt.
 */

import { Suspense, lazy } from 'react'
import { createFileRoute, notFound } from '@tanstack/react-router'
import { Header } from '@/components/layout/header'
import { Main } from '@/components/layout/main'
import { ProfileDropdown } from '@/components/profile-dropdown'
import { Search as GlobalSearch } from '@/components/search'
import { ThemeSwitch } from '@/components/theme-switch'
import { isD8PkgEnabled } from '@/features/d8pkg/feature-flag'

const AdminPage = lazy(() => import('@/features/d8pkg/admin-page').then((m) => ({ default: m.AdminPage })))

function D8PkgAdminRoute() {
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
          <AdminPage />
        </Suspense>
      </Main>
    </>
  )
}

export const Route = createFileRoute('/_authenticated/d8pkg/admin')({
  beforeLoad: () => {
    if (!isD8PkgEnabled()) throw notFound()
  },
  component: D8PkgAdminRoute,
})
