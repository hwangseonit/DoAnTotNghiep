import { Avatar, AvatarFallback, AvatarImage } from '@/components/ui/avatar'

const portraits = import.meta.glob<string>('../../../assets/schedule-portraits/doctor-*.jpg', {
    eager: true, import: 'default',
})

export function ScheduleDoctorAvatar({ doctorId, src, large }: { doctorId: number; src?: string; large?: boolean }) {
    const portraitNumber = (doctorId - 1) % Object.keys(portraits).length + 1
    const portrait = portraits[`../../../assets/schedule-portraits/doctor-${portraitNumber}.jpg`]
    let image = src?.trim()
    if (image?.startsWith('/doctors/')) {
        const origin = new URL(window.location.origin)
        if (['localhost', '127.0.0.1'].includes(origin.hostname)) {
            if (origin.port === '15174') origin.port = '15173'
            if (origin.port === '5174') origin.port = '5173'
        }
        image = new URL(image, import.meta.env.VITE_PATIENT_WEB_ORIGIN || origin.origin).href
    }

    return (
        <Avatar aria-hidden='true' className={large ? 'size-10' : 'size-8'}>
            <AvatarImage src={image || undefined} alt='' className='object-cover' />
            <AvatarFallback>
                <img src={portrait} alt='' title='Ảnh minh họa' className='size-full object-cover' />
            </AvatarFallback>
        </Avatar>
    )
}
