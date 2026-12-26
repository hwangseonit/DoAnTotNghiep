import { Button } from '@/components/ui/button'

export function MaintenanceError() {
  return (
    <div className='h-svh'>
      <div className='m-auto flex h-full w-full flex-col items-center justify-center gap-2'>
        <h1 className='text-[7rem] leading-tight font-bold'>503</h1>
        <span className='font-medium'>Hệ thống đang bảo trì</span>
        <p className='text-muted-foreground text-center'>
          Hệ thống tạm thời gián đoạn. <br />
          Vui lòng quay lại sau ít phút.
        </p>
        <div className='mt-6 flex gap-4'>
          <Button variant='outline' onClick={() => window.location.reload()}>Tải lại trang</Button>
        </div>
      </div>
    </div>
  )
}
