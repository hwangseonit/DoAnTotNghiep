import { Outlet } from '@tanstack/react-router'
import { UserCog } from 'lucide-react'
import { Separator } from '@/components/ui/separator'
import { Header } from '@/components/layout/header'
import { Main } from '@/components/layout/main'
import { HeaderActions } from '@/components/layout/header-actions'
import { Search } from '@/components/search'
import { SidebarNav } from './components/sidebar-nav'

// Các mục Account/Appearance/Notifications/Display của template chỉ hiện lại dữ liệu vừa nhập (không lưu) nên không đưa vào menu
const sidebarNavItems = [
  {
    title: 'Hồ sơ cá nhân',
    href: '/settings',
    icon: <UserCog size={18} />,
  },
]

export function Settings() {
  return (
    <>
      {/* ===== Top Heading ===== */}
      <Header>
        <Search />
        <HeaderActions />
      </Header>

      <Main fixed>
        <div className='space-y-0.5'>
          <h1 className='text-2xl font-bold tracking-tight md:text-3xl'>
            Cài đặt
          </h1>
          <p className='text-muted-foreground'>
            Quản lý thông tin tài khoản của bạn.
          </p>
        </div>
        <Separator className='my-4 lg:my-6' />
        <div className='flex flex-1 flex-col space-y-2 overflow-hidden md:space-y-2 lg:flex-row lg:space-y-0 lg:space-x-12'>
          <aside className='top-0 lg:sticky lg:w-1/5'>
            <SidebarNav items={sidebarNavItems} />
          </aside>
          <div className='flex w-full overflow-y-hidden p-1'>
            <Outlet />
          </div>
        </div>
      </Main>
    </>
  )
}
