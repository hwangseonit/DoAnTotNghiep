import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import {
    fetchMedicalRecordDetail,
    payCash,
    type PayCashPayload,
} from '../api/medical-records'

/**
 * Hook to fetch medical record detail
 */
export const useMedicalRecordDetail = (id: string) => {
    return useQuery({
        queryKey: ['medical-record', id],
        queryFn: () => fetchMedicalRecordDetail(id),
        enabled: !!id,
    })
}

// MEDICAL-WORKFLOW-1: bỏ useUpdateMedicalRecord/useUpdateMedicalRecordStatus (không còn nơi dùng; endpoint ghi tự do
// đã đóng). Ghi phiếu đi qua lệnh nghiệp vụ trong api/medical-records.ts.

/**
 * Hook to pay cash for medical record
 */
export const usePayCash = () => {
    const queryClient = useQueryClient()

    return useMutation({
        mutationFn: (payload: PayCashPayload) => payCash(payload),
        onSuccess: (data, variables) => {
            toast.success(data.message)
            // Invalidate queries to refetch updated payment status
            // Use specific medical record ID for better cache invalidation
            queryClient.invalidateQueries({ queryKey: ['medical-record', String(variables.medicalRecordId)] })
            queryClient.invalidateQueries({ queryKey: ['medical-records'] })
        },
        onError: (error: Error, variables) => {
            toast.error('Lỗi thanh toán', {
                description: error.message,
            })
            // MW-CASH-PAYMENT-F2: server từ chối (đã thu, dòng phí đổi/không còn, trùng dòng, lệch số tiền) mà không ghi gì →
            // tải lại phiếu để nút thu tiền và số còn lại dựa trên dữ liệu hiện hành, không gửi lại payload cũ.
            queryClient.invalidateQueries({ queryKey: ['medical-record', String(variables.medicalRecordId)] })
            queryClient.invalidateQueries({ queryKey: ['medical-records'] })
        },
    })
}
