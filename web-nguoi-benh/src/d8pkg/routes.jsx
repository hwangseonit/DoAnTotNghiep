import { Suspense, lazy } from 'react';
import { Route } from 'react-router-dom';
import { isD8PkgEnabled } from './featureFlag';

const PackageBookingPage = lazy(() => import('./PackageBookingPage'));
const MyPackageAppointmentsPage = lazy(() => import('./MyPackageAppointmentsPage'));

/** Route của tính năng gói khám; null khi tắt (mặc định). Dùng trong <Routes>: {d8PkgRoutes()}. */
export const d8PkgRoutes = () =>
    isD8PkgEnabled() ? (
        <>
            <Route
                path="/goi-kham"
                element={
                    <Suspense fallback={null}>
                        <PackageBookingPage />
                    </Suspense>
                }
            />
            <Route
                path="/goi-kham/lich-cua-toi"
                element={
                    <Suspense fallback={null}>
                        <MyPackageAppointmentsPage />
                    </Suspense>
                }
            />
        </>
    ) : null;
