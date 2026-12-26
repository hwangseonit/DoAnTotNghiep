import { useState } from 'react'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { addDays, type PackageDto, type ResourceDto, type SlotAdminDto } from './lib'
import { DraftBadge, DraftBanner, ErrorNotice, MockToolbar, RoleGate, money } from './components/common'
import { AdjustTab, AllocationTab, VersionTab } from './admin-extra-tabs'
import { isHttpMode, mockToday, useActor, useD8Action, useD8Query } from './store'

const TIMES = ['08:00', '09:00', '10:00', '13:00', '14:00', '15:00']

function SlotsTab({ packages }: { packages: PackageDto[] }) {
  const { run, error, busy } = useD8Action()
  const [packageId, setPackageId] = useState(packages[0]?.id ?? 1)
  const [date, setDate] = useState(addDays(mockToday(), 1))
  const [times, setTimes] = useState<string[]>(['08:00', '09:00'])
  const [capacity, setCapacity] = useState('3')
  const slots = useD8Query((api) => api.admin.slots({ packageId, date }), [packageId, date])
  return (
    <div className='space-y-3'>
      <div className='flex flex-wrap items-end gap-2'>
        <label className='text-sm'>
          Gói
          <select aria-label='Gói' className='ms-1 rounded border bg-background px-2 py-1' value={packageId} onChange={(e) => setPackageId(Number(e.target.value))}>
            {packages.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
        </label>
        <label className='text-sm'>
          Ngày
          <Input aria-label='Ngày' type='date' className='ms-1 h-8 w-40' value={date} onChange={(e) => setDate(e.target.value)} />
        </label>
        <label className='text-sm'>
          Sức chứa <DraftBadge />
          <Input aria-label='Sức chứa mở' className='ms-1 h-8 w-20' inputMode='numeric' value={capacity} onChange={(e) => setCapacity(e.target.value)} />
        </label>
      </div>
      <div className='flex flex-wrap items-center gap-2 text-sm'>
        Giờ đến <DraftBadge />
        {[...TIMES, '16:30'].map((t) => (
          <label key={t} className='flex items-center gap-1'>
            <input type='checkbox' checked={times.includes(t)} onChange={(e) => setTimes(e.target.checked ? [...times, t] : times.filter((x) => x !== t))} />
            {t}
          </label>
        ))}
        <Button size='sm' disabled={busy || times.length === 0} onClick={() => run((api) => api.admin.bulkOpen({ packageId, fromDate: date, toDate: date, times, capacity: Number(capacity) || 1 }), 'Đã mở suất.')}>
          Mở suất trong ngày
        </Button>
      </div>
      <ErrorNotice error={error ?? slots.error} />
      <table className='w-full text-sm' data-testid='d8-slot-table'>
        <thead>
          <tr className='text-left'>
            <th>Giờ</th>
            <th>Sức chứa</th>
            <th>Đã đặt</th>
            <th>Trạng thái</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {(slots.data ?? []).map((s: SlotAdminDto) => (
            <tr key={s.slotId} className='border-t'>
              <td>{s.time.slice(0, 5)}</td>
              <td>
                <SlotCapacity slot={s} busy={busy} onSave={(cap) => run((api) => api.admin.upsertSlot({ slotId: s.slotId, packageId: s.packageId, date: s.date, time: s.time, capacity: cap, state: s.state, expectedVersion: s.version }), 'Đã đổi sức chứa.')} />
              </td>
              <td>{s.booked}</td>
              <td>
                <Badge variant={s.state === 'OPEN' ? 'default' : 'secondary'}>{s.state === 'OPEN' ? 'Đang mở' : 'Đã đóng'}</Badge>
              </td>
              <td>
                <Button
                  size='sm'
                  variant='outline'
                  disabled={busy}
                  onClick={() => run((api) => api.admin.upsertSlot({ slotId: s.slotId, packageId: s.packageId, date: s.date, time: s.time, capacity: s.capacity, state: s.state === 'OPEN' ? 'CLOSED' : 'OPEN', expectedVersion: s.version }), s.state === 'OPEN' ? 'Đã đóng suất (lịch đã đặt giữ nguyên).' : 'Đã mở lại suất.')}
                >
                  {s.state === 'OPEN' ? 'Đóng suất' : 'Mở lại'}
                </Button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {(slots.data ?? []).length === 0 ? <p className='text-sm text-muted-foreground'>Chưa mở suất cho gói/ngày này.</p> : null}
    </div>
  )
}

function SlotCapacity({ slot, busy, onSave }: { slot: SlotAdminDto; busy: boolean; onSave: (cap: number) => void }) {
  const [v, setV] = useState(String(slot.capacity))
  return (
    <span className='inline-flex items-center gap-1'>
      <Input aria-label={`Sức chứa ${slot.time.slice(0, 5)}`} className='h-7 w-16' inputMode='numeric' value={v} onChange={(e) => setV(e.target.value)} />
      <Button size='sm' variant='ghost' disabled={busy || Number(v) === slot.capacity || !Number(v)} onClick={() => onSave(Number(v))}>
        Lưu
      </Button>
    </span>
  )
}

function ResourcesTab() {
  const { run, error, busy } = useD8Action()
  const resources = useD8Query((api) => api.admin.resources())
  return (
    <div className='space-y-3'>
      <ErrorNotice error={error ?? resources.error} />
      <table className='w-full text-sm' data-testid='d8-resource-table'>
        <thead>
          <tr className='text-left'>
            <th>Nguồn lực</th>
            <th>Loại</th>
            <th>Sức chứa mặc định</th>
            <th>Trạng thái</th>
            <th />
          </tr>
        </thead>
        <tbody>
          {(resources.data ?? []).map((r: ResourceDto) => (
            <tr key={r.id} className='border-t'>
              <td>{r.name}</td>
              <td>{r.type === 'PHONG' ? 'Phòng' : 'Nhân lực'}</td>
              <td>{r.type === 'PHONG' ? r.defaultCapacity : 'theo phân bổ bác sĩ'} {r.type === 'PHONG' ? <DraftBadge /> : null}</td>
              <td>
                <Badge variant={r.active ? 'default' : 'secondary'}>{r.active ? 'Hoạt động' : 'Đã tắt'}</Badge>
              </td>
              <td>
                <Button size='sm' variant='outline' disabled={busy} onClick={() => run((api) => api.admin.upsertResource({ id: r.id, active: !r.active, expectedVersion: r.version }), r.active ? 'Đã tắt nguồn lực.' : 'Đã bật nguồn lực.')}>
                  {r.active ? 'Tắt' : 'Bật'}
                </Button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className='text-xs text-muted-foreground'>Tắt nguồn lực còn lịch hoặc tiến trình đang dùng sẽ bị từ chối (ADM_409_RESOURCE_HAS_BOOKINGS) kèm danh sách bị ảnh hưởng.</p>
    </div>
  )
}

function PackagesTab() {
  const { run, error, busy } = useD8Action()
  const packages = useD8Query((api) => api.getPackages())
  return (
    <div className='space-y-3'>
      <ErrorNotice error={error ?? packages.error} />
      {(packages.data ?? []).map((p) => (
        <div key={p.id} className='grid grid-cols-1 items-center gap-x-4 gap-y-2 rounded-lg border bg-card p-4 shadow-xs sm:grid-cols-[minmax(0,1fr)_auto_auto]'>
          <div className='min-w-0 space-y-1'>
            <div className='truncate text-base font-semibold'>{p.name}</div>
            <div className='flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted-foreground'>
              <span className='font-medium text-foreground'>
                {money(p.price)}
              </span>
              <span>{p.steps.length} bước</span>
              <span>Phiên bản #{p.versionId}</span>
            </div>
          </div>
          <Badge className='justify-self-start sm:justify-self-center' variant={p.salesOpen ? 'default' : 'secondary'}>{p.salesOpen ? 'Đang bán' : 'Tạm ngừng bán'}</Badge>
          <Button
            className='justify-self-start sm:min-w-24 sm:justify-self-end'
            size='sm'
            variant='outline'
            disabled={busy}
            onClick={() => run((api) => api.admin.setSales(p.id, { salesOpen: !p.salesOpen, expectedVersion: p.version }), p.salesOpen ? 'Đã tắt bán (lịch đã đặt vẫn tiếp nhận).' : 'Đã bật bán.')}
          >
            {p.salesOpen ? 'Tắt bán' : 'Bật bán'}
          </Button>
        </div>
      ))}
    </div>
  )
}


/**
 * Các tab Suất khám, Nguồn lực, Phân bổ bác sĩ, Điều chỉnh nguồn lực thuộc luồng đặt theo SUẤT (pk.d8pkg.slots-booking), không dùng trong
 * luồng gói khám đặt như dịch vụ đang chạy. Khi chạy thật (HTTP) chỉ hiện khi bật VITE_D8PKG_SLOT_ADMIN=true; chế độ dữ liệu giả vẫn hiện đủ.
 */
export const showSlotAdminTabs = (): boolean => !isHttpMode() || import.meta.env.VITE_D8PKG_SLOT_ADMIN === 'true'

export function AdminPage() {
  const actor = useActor()
  const slotTabs = showSlotAdminTabs()
  const packages = useD8Query((api) => api.getPackages(), [actor.userId])
  return (
    <div className='space-y-4' data-testid='d8-admin'>
      <DraftBanner />
      <MockToolbar />
      <RoleGate action='MANAGE_SLOTS' role={actor.role}>
        <Card>
          <CardHeader>
            <CardTitle className='text-lg'>Quản lý gói khám</CardTitle>
          </CardHeader>
          <CardContent>
            <Tabs defaultValue={slotTabs ? 'slots' : 'packages'} className='gap-4'>
              <TabsList className='h-auto w-fit max-w-full flex-wrap justify-start gap-1 p-1'>
                {slotTabs ? <TabsTrigger value='slots'>Suất khám</TabsTrigger> : null}
                {slotTabs ? <TabsTrigger value='resources'>Nguồn lực</TabsTrigger> : null}
                <TabsTrigger value='packages'>Gói và bán hàng</TabsTrigger>
                {slotTabs ? <TabsTrigger value='allocations'>Phân bổ bác sĩ</TabsTrigger> : null}
                <TabsTrigger value='versions'>Phiên bản gói</TabsTrigger>
                {slotTabs ? <TabsTrigger value='adjust'>Điều chỉnh nguồn lực</TabsTrigger> : null}
              </TabsList>
              {slotTabs ? (
                <TabsContent value='slots'>{packages.data ? <SlotsTab packages={packages.data} /> : <ErrorNotice error={packages.error} />}</TabsContent>
              ) : null}
              {slotTabs ? (
                <TabsContent value='resources'>
                  <ResourcesTab />
                </TabsContent>
              ) : null}
              <TabsContent value='packages'>
                <PackagesTab />
              </TabsContent>
              {slotTabs ? (
                <TabsContent value='allocations'>
                  <AllocationTab />
                </TabsContent>
              ) : null}
              <TabsContent value='versions'>
                <VersionTab />
              </TabsContent>
              {slotTabs ? (
                <TabsContent value='adjust'>
                  <AdjustTab />
                </TabsContent>
              ) : null}
            </Tabs>
          </CardContent>
        </Card>
      </RoleGate>
    </div>
  )
}
