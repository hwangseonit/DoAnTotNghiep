import { render, screen } from '@testing-library/react';
import { expect, it } from 'vitest';
import PatientLinkStatus from './PatientLinkStatus';

it.each([
    ['VERIFIED', 'Đã xác thực'],
    ['UNVERIFIED', 'Chưa xác thực'],
    ['NO_LINK', 'Chưa có liên kết'],
    ['UNKNOWN', 'Không xác định được'],
    [undefined, 'Không xác định được'],
])('renders %s without guessing the link state', (status, label) => {
    render(<PatientLinkStatus status={status} />);
    expect(screen.getByText('Liên kết hồ sơ bệnh nhân')).toBeTruthy();
    expect(screen.getByText(label, { exact: true })).toBeTruthy();
});
