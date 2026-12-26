import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { fetchDoctorById } from '@/features/departments/api/departments'
import { DoctorName } from './doctor-name'

vi.mock('@/features/departments/api/departments', () => ({ fetchDoctorById: vi.fn() }))

it('keeps a supplied full name and looks up missing names by Doctor ID only', async () => {
  vi.mocked(fetchDoctorById).mockResolvedValue({
    id: 6,
    fullName: 'Bác sĩ theo hồ sơ',
    position: 'Chức danh',
  } as Awaited<ReturnType<typeof fetchDoctorById>>)

  const client = new QueryClient()
  render(
    <QueryClientProvider client={client}>
      <DoctorName id={4} name='Tên đã có trong lịch' />
      <DoctorName id={6} />
      <DoctorName />
    </QueryClientProvider>
  )

  expect(screen.getByText(/Tên đã có trong lịch/)).toBeTruthy()
  expect(await screen.findByText(/Bác sĩ theo hồ sơ/)).toBeTruthy()
  expect(screen.queryByText(/Chức danh/)).toBeNull()
  expect(vi.mocked(fetchDoctorById).mock.calls).toEqual([[6]])
})
