import { useQuery } from '@tanstack/react-query'
import { fetchDoctorById } from '@/features/departments/api/departments'

export function DoctorName({ id, name }: { id?: number | null; name?: string | null }) {
  const suppliedName = name?.trim()
  const { data } = useQuery({
    queryKey: ['doctor-display-name', id],
    queryFn: () => fetchDoctorById(id!),
    enabled: !suppliedName && id != null && id > 0,
    staleTime: 60_000,
    retry: false,
    select: (doctor) => doctor?.fullName,
  })

  return <>{suppliedName || data || '—'}</>
}
