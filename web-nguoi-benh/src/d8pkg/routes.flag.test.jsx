// Tính năng gói khám D8-PKG mặc định TẮT: không đăng ký route /goi-kham*, không nạp mã tính năng khi tắt.
import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';

const loadRoutes = async () => {
    vi.resetModules();
    return import('./routes');
};

afterEach(() => vi.unstubAllEnvs());

describe('cờ VITE_D8PKG_ENABLED (mặc định tắt)', () => {
    it('không đặt hoặc giá trị khác "true": không có route nào', async () => {
        for (const value of ['', 'false', '1', 'TRUE', 'yes']) {
            vi.stubEnv('VITE_D8PKG_ENABLED', value);
            const { d8PkgRoutes } = await loadRoutes();
            expect(d8PkgRoutes(), value).toBeNull();
        }
    });

    it('tắt: truy cập /goi-kham không ra trang gói khám; bật: có route (trang tải lười)', async () => {
        vi.stubEnv('VITE_D8PKG_ENABLED', '');
        const off = await loadRoutes();
        const { unmount } = render(
            <MemoryRouter initialEntries={['/goi-kham']}>
                <Routes>
                    <Route path="/" element={<div>trang-chu</div>} />
                    {off.d8PkgRoutes()}
                    <Route path="*" element={<div>khong-tim-thay</div>} />
                </Routes>
            </MemoryRouter>,
        );
        expect(screen.getByText('khong-tim-thay')).toBeInTheDocument();
        unmount();

        vi.stubEnv('VITE_D8PKG_ENABLED', 'true');
        const on = await loadRoutes();
        const paths = [];
        const walk = (node) => {
            if (!node) return;
            if (Array.isArray(node)) return node.forEach(walk);
            if (node.props?.path) paths.push(node.props.path);
            if (node.props?.children) walk(node.props.children);
        };
        walk(on.d8PkgRoutes());
        expect(paths.sort()).toEqual(['/goi-kham', '/goi-kham/lich-cua-toi']);
    });

    it('khi tắt, nạp routes không kéo theo store (cấu hình D8 sai không làm hỏng ứng dụng)', async () => {
        vi.stubEnv('VITE_D8PKG_ENABLED', '');
        vi.stubEnv('VITE_D8PKG_MODE', 'htpp'); // nếu store bị nạp sẽ ném lỗi
        await expect(loadRoutes()).resolves.toBeTruthy();
    });
});
