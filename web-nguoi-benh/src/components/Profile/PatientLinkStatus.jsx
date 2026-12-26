const labels = new Map([
    ['VERIFIED', 'Đã xác thực'],
    ['UNVERIFIED', 'Chưa xác thực'],
    ['NO_LINK', 'Chưa có liên kết'],
]);

export default function PatientLinkStatus({ status }) {
    return (
        <>
            <label>Liên kết hồ sơ bệnh nhân</label>
            <span className={status === 'VERIFIED' ? 'badge-success' : 'badge-warning'}>
                {labels.get(status) ?? 'Không xác định được'}
            </span>
        </>
    );
}
