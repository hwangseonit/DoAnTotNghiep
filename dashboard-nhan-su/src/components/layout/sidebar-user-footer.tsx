import { useState } from 'react'
import { LogOut } from 'lucide-react'
import { useAuthStore } from '@/stores/auth-store'
import { SignOutDialog } from '@/components/sign-out-dialog'

/** Khối người dùng cuối sidebar + nút Đăng xuất (dùng chung hộp thoại/luồng đăng xuất của menu hồ sơ). */
export function SidebarUserFooter() {
  const { user } = useAuthStore()
  const [open, setOpen] = useState(false)
  const name = user?.name?.trim() || user?.email?.split('@')[0] || 'Người dùng'
  const initials =
    name
      .split(/\s+/)
      .filter(Boolean)
      .slice(-2)
      .map((w) => w[0]?.toUpperCase())
      .join('') || 'ND'
  return (
    <div className='space-y-2 border-t pt-3'>
      <div className='flex items-center gap-2 rounded-lg px-1 group-data-[collapsible=icon]:justify-center group-data-[collapsible=icon]:px-0'>
        <span className='flex size-9 shrink-0 items-center justify-center rounded-lg bg-primary text-xs font-semibold text-primary-foreground'>{initials}</span>
        <div className='grid min-w-0 flex-1 leading-tight group-data-[collapsible=icon]:hidden'>
          <span className='truncate text-sm font-semibold'>{name}</span>
          <span className='truncate text-xs normal-case text-muted-foreground'>{user?.email ?? ''}</span>
        </div>
      </div>
      <button
        type='button'
        onClick={() => setOpen(true)}
        className='flex h-9 w-full items-center justify-center gap-2 rounded-lg border border-destructive/30 text-sm font-medium text-destructive transition-colors hover:bg-destructive/10 group-data-[collapsible=icon]:hidden'
      >
        <LogOut className='size-4' />
        Đăng xuất
      </button>
      <SignOutDialog open={open} onOpenChange={setOpen} />
    </div>
  )
}
