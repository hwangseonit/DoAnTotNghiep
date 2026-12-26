/**
 * D8-PKG (tiến trình): tính năng mặc định TẮT (VITE_D8PKG_ENABLED). Trang tải lười để cấu hình D8 không ảnh hưởng ứng dụng khi tắt.
 */

import { Suspense, lazy } from 'react'
import { createFileRoute, notFound } from '@tanstack/react-router'
import { Header } from '@/components/layout/header'
import { Main } from '@/components/layout/main'
import { ProfileDropdown } from '@/components/profile-dropdown'
import { Search as GlobalSearch } from '@/components/search'
import { ThemeSwitch } from '@/components/theme-switch'
import { isD8PkgEnabled } from '@/features/d8pkg/feature-flag'

const ProgressPage = lazy(() => import('@/features/d8pkg/progress-page').then((m) => ({ default: m.ProgressPage })))

function D8PkgProgressRoute() {
  const { appointmentId } = Route.useSearch()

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
          <ProgressPage appointmentId={appointmentId} />
        </Suspense>
      </Main>
    </>
  )
}

export const Route = createFileRoute('/_authenticated/d8pkg/progress')({
  beforeLoad: () => {
    if (!isD8PkgEnabled()) throw notFound()
  },
  validateSearch: (search: Record<string, unknown>): { appointmentId?: number } => {
    const id = search.appointmentId
    return typeof id === 'number' && Number.isSafeInteger(id) && id > 0 ? { appointmentId: id } : {}
  },
  component: D8PkgProgressRoute,
})
