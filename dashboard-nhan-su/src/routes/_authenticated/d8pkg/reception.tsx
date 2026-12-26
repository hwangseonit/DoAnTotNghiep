/**
 * D8-PKG (tiếp nhận): tính năng mặc định TẮT (VITE_D8PKG_ENABLED). Trang tải lười để cấu hình D8 không ảnh hưởng ứng dụng khi tắt.
 */

import { Suspense, lazy } from 'react'
import { createFileRoute, notFound } from '@tanstack/react-router'
import { Header } from '@/components/layout/header'
import { Main } from '@/components/layout/main'
import { ProfileDropdown } from '@/components/profile-dropdown'
import { Search as GlobalSearch } from '@/components/search'
import { ThemeSwitch } from '@/components/theme-switch'
import { isD8PkgEnabled } from '@/features/d8pkg/feature-flag'

const ReceptionPage = lazy(() => import('@/features/d8pkg/reception-page').then((m) => ({ default: m.ReceptionPage })))

function D8PkgReceptionRoute() {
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
          <ReceptionPage />
        </Suspense>
      </Main>
    </>
  )
}

export const Route = createFileRoute('/_authenticated/d8pkg/reception')({
  beforeLoad: () => {
    if (!isD8PkgEnabled()) throw notFound()
  },
  component: D8PkgReceptionRoute,
})
