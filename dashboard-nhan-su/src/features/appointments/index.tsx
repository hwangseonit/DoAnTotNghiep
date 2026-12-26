import { useCallback, useMemo, useState } from 'react'
import { format } from 'date-fns'
import { getRouteApi } from '@tanstack/react-router'
import {
  useQuery,
  useQueryClient,
  type QueryKey,
} from '@tanstack/react-query'
import { Header } from '@/components/layout/header'
import { Main } from '@/components/layout/main'
import { ChatButton } from '@/components/chat-button'
import { ConfigDrawer } from '@/components/config-drawer'
import { ProfileDropdown } from '@/components/profile-dropdown'
import { NotificationDropdown } from '@/features/notifications'
import { Search as GlobalSearch } from '@/components/search'
import { ThemeSwitch } from '@/components/theme-switch'
import type { NavigateFn } from '@/hooks/use-table-url-state'
import { useAuthStore } from '@/stores/auth-store'
import { UserRole } from '@/types/auth'
import { AppointmentsTable } from './components/appointments-table'
import { ReceptionDialog } from './components/reception-dialog'
import {
  DEFAULT_APPOINTMENT_PAGE,
  DEFAULT_APPOINTMENT_PAGE_SIZE,
  fetchAppointments,
  type AppointmentStatus,
} from './api/appointments'
import type { AppointmentsSearch } from './types'

const appointmentsRoute = getRouteApi('/_authenticated/appointments/')
const appointmentsQueryBaseKey: QueryKey = ['appointments']

const createTodayIso = () => format(new Date(), 'yyyy-MM-dd')

const resolvePhone = (value?: string | null) => {
  if (typeof value !== 'string') return undefined
  const trimmed = value.trim()
  return trimmed ? trimmed : undefined
}

const resolveStatus = (value?: AppointmentStatus[] | null) => {
  if (!Array.isArray(value) || value.length === 0) {
    return undefined
  }

  return value[0]
}

export function AppointmentsManagement() {
  const search = appointmentsRoute.useSearch() as AppointmentsSearch
  const navigate = appointmentsRoute.useNavigate()
  const queryClient = useQueryClient()

  const todayIso = useMemo(() => createTodayIso(), [])
  const resolvedDate = useMemo(() => {
    if (typeof search.date === 'string' && search.date.trim() !== '') {
      return search.date.trim()
    }

    return todayIso
  }, [search.date, todayIso])

  const phoneFilter = resolvePhone(search.phone)
  const statusFilter = resolveStatus(search.status)

  const page = Math.max(1, search.page ?? DEFAULT_APPOINTMENT_PAGE)
  const pageSize = Math.max(1, search.pageSize ?? DEFAULT_APPOINTMENT_PAGE_SIZE)

  const queryInput = useMemo(
    () => ({
      phone: phoneFilter,
      date: resolvedDate,
      status: statusFilter,
      page,
      pageSize,
    }),
    [phoneFilter, resolvedDate, statusFilter, page, pageSize]
  )

  const appointmentsQuery = useQuery({
    queryKey: [...appointmentsQueryBaseKey, queryInput],
    queryFn: () => fetchAppointments(queryInput),
    placeholderData: (previous) => previous,
    staleTime: 30_000,
  })

  // D8-R2-FE: tiếp nhận theo bác sĩ qua dialog (POST …/reception), thay cho confirm HOAN_THANH + localStorage
  const role = useAuthStore((state) => state.user?.role)
  const canReceive = role === UserRole.ADMIN || role === UserRole.LE_TAN
  const [receptionAppointmentId, setReceptionAppointmentId] =
    useState<number | null>(null)

  const handleOpenReception = useCallback((appointmentId: number) => {
    setReceptionAppointmentId(appointmentId)
  }, [])

  const handleCloseReception = useCallback(() => {
    setReceptionAppointmentId(null)
  }, [])

  const handleReceptionSettled = useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: appointmentsQueryBaseKey })
  }, [queryClient])

  const handleDateChange = useCallback(
    (date: Date | undefined) => {
      const dateString = date ? format(date, 'yyyy-MM-dd') : undefined
      navigate({
        search: (prev) => ({
          ...(prev as AppointmentsSearch),
          date: dateString,
          page: undefined,
        }),
      })
    },
    [navigate]
  )

  const handleResetFilters = useCallback(() => {
    navigate({
      search: (prev) => ({
        ...(prev as AppointmentsSearch),
        date: undefined,
      }),
    })
  }, [navigate])

  const appointments = appointmentsQuery.data?.appointments ?? []
  const pagination = appointmentsQuery.data?.pagination ?? {
    page,
    pageSize,
    total: appointments.length,
    totalPages: appointments.length > 0 ? 1 : 0,
  }

  // Note: handlePrintInvoice removed - no longer needed with 3-status system
  // Old 4-status system had: CHO_XAC_NHAN -> DA_XAC_NHAN -> DA_DEN -> KHONG_DEN
  // New 3-status system: DA_XAC_NHAN -> DANG_KHAM or KHONG_DEN

  const isLoading = appointmentsQuery.isPending
  const isRefetching =
    appointmentsQuery.isFetching && !appointmentsQuery.isPending

  return (
    <>
      <Header fixed>
        <GlobalSearch />
        <div className='ms-auto flex items-center gap-1'>
          <ThemeSwitch />
          <ChatButton />
          <ConfigDrawer />
          <NotificationDropdown />
          <ProfileDropdown />
        </div>
      </Header>

      <Main className='flex flex-1 flex-col gap-4 sm:gap-6'>
        <div className='flex flex-wrap items-end justify-between gap-2'>
          <div>
            <h2 className='text-2xl font-bold tracking-tight'>Quản lý lịch khám</h2>
            <p className='text-muted-foreground'>
              Theo dõi và cập nhật trạng thái lịch khám của bệnh nhân.
            </p>
          </div>
        </div>

        <AppointmentsTable
          data={appointments}
          total={pagination.total}
          pageCount={pagination.totalPages}
          isLoading={isLoading}
          isRefetching={isRefetching}
          onOpenReception={handleOpenReception}
          canReceive={canReceive}
          dateValue={resolvedDate}
          onDateChange={handleDateChange}
          onResetFilters={handleResetFilters}
          search={search}
          navigate={navigate as NavigateFn}
        />
      </Main>

      <ReceptionDialog
        appointmentId={receptionAppointmentId}
        canReceive={canReceive}
        onClose={handleCloseReception}
        onSettled={handleReceptionSettled}
      />

    </>
  )
}

