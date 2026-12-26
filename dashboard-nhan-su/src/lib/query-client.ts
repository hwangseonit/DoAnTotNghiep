import { AxiosError } from 'axios'
import { QueryCache, QueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { handleServerError } from '@/lib/handle-server-error'
import { yeuCauCuaPhienHienTai } from '@/lib/session-generation'

/**
 * Shared QueryClient instance for the application
 * Can be imported and used anywhere in the app
 */
export const queryClient = new QueryClient({
    defaultOptions: {
        queries: {
            retry: (failureCount, error) => {
                // CHATBOT-HISTORY-FIX3: không log nguyên AxiosError (config.headers chứa Authorization) — chỉ trạng thái + thông điệp
                if (import.meta.env.DEV) {
                    const e = error as { message?: string; response?: { status?: number } } | null
                    // eslint-disable-next-line no-console
                    console.log({ failureCount, status: e?.response?.status, message: e?.message })
                }

                if (failureCount >= 0 && import.meta.env.DEV) return false
                if (failureCount > 3 && import.meta.env.PROD) return false

                return !(
                    error instanceof AxiosError &&
                    [401, 403].includes(error.response?.status ?? 0)
                )
            },
            refetchOnWindowFocus: import.meta.env.PROD,
            staleTime: 10 * 1000, // 10s
        },
        mutations: {
            onError: (error) => {
                handleServerError(error)

                if (error instanceof AxiosError) {
                    if (error.response?.status === 304) {
                        toast.error('Content not modified!')
                    }
                }
            },
        },
    },
    queryCache: new QueryCache({
        onError: (error) => {
            if (error instanceof AxiosError) {
                // CHATBOT-HISTORY-FIX5: không báo "hết hạn" cho 401 của yêu cầu gửi khi đã đăng xuất / của phiên cũ
                if (error.response?.status === 401 && yeuCauCuaPhienHienTai(error.config)) {
                    toast.error('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.')
                    // Note: Actual redirect logic should be handled in the component/store
                    // to avoid circular dependency with router
                }
                if (error.response?.status === 500) {
                    toast.error('Internal Server Error!')
                }
                if (error.response?.status === 403) {
                    // router.navigate("/forbidden", { replace: true });
                }
            }
        },
    }),
})
