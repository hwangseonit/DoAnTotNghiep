import { useRef, useState } from 'react'
import { toast } from 'sonner'
import { Loader2, Upload, X } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { post } from '@/lib/api-client'

const MAX_SIZE = 5 * 1024 * 1024 // 5MB (backend cho tối đa 10MB)
const ALLOWED_TYPES = ['image/jpeg', 'image/png', 'image/webp']

type Props = {
    value?: string | null
    /** Ảnh đang lưu trên máy chủ (nếu đang sửa); bấm ✕ sẽ khôi phục về giá trị này. */
    savedValue?: string | null
    onChange: (url: string | undefined) => void
    disabled?: boolean
}

/**
 * Chọn và upload ảnh bác sĩ: POST /api/files (multipart: file + type=doctors),
 * backend trả về URL công khai; URL này được gửi kèm khi lưu bác sĩ (profileImage).
 */
export function DoctorImageUpload({ value, savedValue, onChange, disabled }: Props) {
    const inputRef = useRef<HTMLInputElement>(null)
    const [uploading, setUploading] = useState(false)
    const baseline = savedValue || undefined
    const hasPendingChange = (value ?? '') !== (baseline ?? '')

    const handleFile = async (file: File | undefined) => {
        if (!file) return
        if (!ALLOWED_TYPES.includes(file.type)) {
            toast.error('Chỉ chấp nhận ảnh JPG, PNG hoặc WEBP')
            return
        }
        if (file.size > MAX_SIZE) {
            toast.error('Ảnh quá lớn (tối đa 5MB)')
            return
        }

        const formData = new FormData()
        formData.append('file', file)
        formData.append('type', 'doctors')

        setUploading(true)
        try {
            const { data } = await post<{ data?: string }>('/files', formData, {
                headers: { 'Content-Type': 'multipart/form-data' },
            })
            const url = data?.data
            if (!url || typeof url !== 'string') {
                toast.error('Upload ảnh không thành công')
                return
            }
            onChange(url)
        } catch (error) {
            // Lỗi có phản hồi HTTP đã được interceptor hiện toast
            if (!(error as { response?: unknown })?.response) {
                toast.error('Không thể upload ảnh')
            }
        } finally {
            setUploading(false)
            if (inputRef.current) inputRef.current.value = ''
        }
    }

    return (
        <div className='flex items-center gap-4'>
            <div className='h-24 w-24 shrink-0 overflow-hidden rounded-full border bg-muted'>
                {value ? (
                    <img src={value} alt='Ảnh bác sĩ' className='h-full w-full object-cover' />
                ) : (
                    <div className='flex h-full w-full items-center justify-center text-xs text-muted-foreground'>
                        Chưa có ảnh
                    </div>
                )}
            </div>
            <div className='space-y-2'>
                <input
                    ref={inputRef}
                    type='file'
                    accept='image/jpeg,image/png,image/webp'
                    className='hidden'
                    onChange={(e) => handleFile(e.target.files?.[0])}
                />
                <div className='flex gap-2'>
                    <Button
                        type='button'
                        variant='outline'
                        size='sm'
                        disabled={disabled || uploading}
                        onClick={() => inputRef.current?.click()}
                    >
                        {uploading ? (
                            <Loader2 className='mr-2 h-4 w-4 animate-spin' />
                        ) : (
                            <Upload className='mr-2 h-4 w-4' />
                        )}
                        {value ? 'Đổi ảnh' : 'Chọn ảnh'}
                    </Button>
                    {hasPendingChange && (
                        <Button
                            type='button'
                            variant='ghost'
                            size='sm'
                            disabled={disabled || uploading}
                            aria-label={baseline ? 'Khôi phục ảnh đã lưu' : 'Bỏ ảnh đã chọn'}
                            title={baseline ? 'Khôi phục ảnh đã lưu' : 'Bỏ ảnh đã chọn'}
                            onClick={() => onChange(baseline)}
                        >
                            <X className='h-4 w-4' />
                        </Button>
                    )}
                </div>
                <p className='text-xs text-muted-foreground'>JPG, PNG hoặc WEBP, tối đa 5MB.</p>
                <Input
                    type='text'
                    placeholder='Hoặc dán URL ảnh (https://... hoặc /duong-dan/anh.jpg)'
                    className='h-8 w-72 text-xs'
                    disabled={disabled || uploading}
                    value={value ?? ''}
                    onChange={(e) => {
                        const v = e.target.value.trim()
                        onChange(v === '' ? undefined : v)
                    }}
                />
            </div>
        </div>
    )
}
