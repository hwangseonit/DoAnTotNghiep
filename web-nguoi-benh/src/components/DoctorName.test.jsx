import { render, screen, within } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { apiRequest } from '../services/api';
import DoctorName from './DoctorName';

vi.mock('../services/api', () => ({ apiRequest: vi.fn() }));

it('uses the name on the appointment and resolves a missing name by Doctor ID', async () => {
    apiRequest.mockResolvedValue({ data: { fullName: 'Tên trong hồ sơ bác sĩ', position: 'Chức danh' } });
    const view = render(
        <div>
            <span><DoctorName id={4} name="Tên có sẵn" /></span>
            <span><DoctorName id={6} /></span>
        </div>
    );

    expect(within(view.container).getByText('Tên có sẵn')).toBeTruthy();
    expect(await screen.findByText('Tên trong hồ sơ bác sĩ')).toBeTruthy();
    expect(screen.queryByText('Chức danh')).toBeNull();
    expect(apiRequest.mock.calls).toEqual([['/doctors/6', 'GET', null, false]]);
});
