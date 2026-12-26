import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { AxiosHeaders, type AxiosResponse } from 'axios'
import { describe, expect, it, vi } from 'vitest'
import { get } from '@/lib/api-client'
import { fetchPatients, type Patient } from '../api/patients'
import { EditPatientDialog } from './edit-patient-dialog'
import { PatientsTable } from './patients-table-view'

vi.mock('@/lib/api-client', () => ({ get: vi.fn(), post: vi.fn(), put: vi.fn() }))

const patient: Patient = {
  id: 1,
  code: 'TEST-1',
  fullName: 'Fixture Patient',
  gender: null,
  registrationDate: '2026-01-01T08:00:00',
  birth: null,
  phone: null,
  address: null,
  cccd: null,
  bloodType: null,
  weight: null,
  height: null,
  profileImage: null,
  relationship: null,
  email: null,
  verified: false,
}

function listResponse(data: unknown): AxiosResponse<unknown> {
  return {
    data: { data },
    status: 200,
    statusText: 'OK',
    headers: {},
    config: { headers: new AxiosHeaders() },
  }
}

describe('patient list gender', () => {
  it.each([
    [null, 'Ch\u01b0a c\u1eadp nh\u1eadt'],
    ['NAM', 'Nam'],
    ['NU', 'N\u1eef'],
  ] as const)('keeps one API patient with gender %s and renders the label', async (gender, label) => {
    const rowData = { ...patient, gender }
    vi.mocked(get).mockResolvedValueOnce(listResponse({
      content: [rowData],
      totalElements: 1,
      totalPages: 1,
      number: 0,
      size: 10,
    }))
    const { patients, pagination } = await fetchPatients()
    expect(get).toHaveBeenLastCalledWith('/patients')
    expect(patients).toEqual([rowData])
    expect(pagination.total).toBe(1)

    const onCreateMedicalRecord = vi.fn()
    render(
      <PatientsTable
        data={patients}
        total={pagination.total}
        pageCount={pagination.totalPages}
        isLoading={false}
        isRefetching={false}
        onViewDetail={vi.fn()}
        onCreateMedicalRecord={onCreateMedicalRecord}
        onResetFilters={vi.fn()}
        search={{}}
        navigate={vi.fn()}
      />
    )
    expect(screen.getAllByRole('row')).toHaveLength(2)
    const row = screen.getByRole('row', { name: /TEST-1/ })
    expect(within(row).getByText(label)).toBeTruthy()
    if (gender === null) {
      fireEvent.keyDown(within(row).getByRole('button', { name: 'M\u1edf menu' }), { key: 'Enter' })
      fireEvent.click(await screen.findByRole('menuitem', { name: 'T\u1ea1o phi\u1ebfu kh\u00e1m' }))
      expect(onCreateMedicalRecord).toHaveBeenCalledWith(rowData)
    }
  })

  it('still rejects malformed rows', async () => {
    vi.mocked(get).mockResolvedValueOnce(listResponse([
      { ...patient, id: '1' },
      { ...patient, code: null },
      { ...patient, fullName: null },
      { ...patient, gender: 1 },
      { ...patient, gender: undefined },
    ]))
    expect((await fetchPatients()).patients).toEqual([])
  })

  it('opens the edit form without preselecting a gender', () => {
    render(
      <QueryClientProvider client={new QueryClient()}>
        <EditPatientDialog open onOpenChange={vi.fn()} patient={patient} />
      </QueryClientProvider>
    )
    expect(screen.getByText('Ch\u1ecdn gi\u1edbi t\u00ednh')).toBeTruthy()
  })
})
