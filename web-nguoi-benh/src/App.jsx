import { BrowserRouter as Router, Routes, Route, useLocation } from 'react-router-dom';
import { useEffect } from 'react';
import { Toaster } from 'sonner';
import { AuthProvider } from './contexts/AuthContext';
import { ChatProvider, useChat } from './contexts/ChatContext';
import { useAuth } from './contexts/AuthContext';
import { ChatButton } from './components/ui';
import FloatingContact from './components/FloatingContact';
import ScrollReveal from './components/ScrollReveal/ScrollReveal';
import ChatPopup from './components/Chat/ChatPopup';
import HomePage from './pages/HomePage';
import AboutPage from './pages/AboutPage';
import ServicesPage from './pages/ServicesPage';
import ServiceDetailPage from './pages/ServiceDetailPage';
import DoctorsPage from './pages/DoctorsPage';
import ContactPage from './pages/ContactPage';
import NewsPage from './pages/NewsPage';
import NewsDetailPage from './pages/NewsDetailPage';
import AppointmentPage from './pages/AppointmentPage';
import PaymentPage from './pages/PaymentPage';
import AppointmentSuccessPage from './pages/AppointmentSuccessPage';
import Login from './components/Auth/Login';
import Register from './components/Auth/Register';
import ProfilePage from './pages/ProfilePage';
import MedicalRecordDetailPage from './pages/MedicalRecordDetailPage';
import ChatPage from './pages/ChatPage';
import { AIAssistantProvider } from './components/AIAssistant/AIAssistantContext';
import { useAIAssistant } from './components/AIAssistant/useAIAssistant';
import AIAssistantWidget, { AIChatRedirect } from './components/AIAssistant/AIAssistantWidget';
import ZaloPage from './pages/ZaloPage';
// D8-PKG-FE: route gói khám, mặc định TẮT (VITE_D8PKG_ENABLED)
import { d8PkgRoutes } from './d8pkg/routes';

// Import CSS
import 'bootstrap/dist/css/bootstrap.min.css';
import 'bootstrap-icons/font/bootstrap-icons.css';
import '@fortawesome/fontawesome-free/css/all.min.css';
// import 'aos/dist/aos.css';
import './assets/css/main.css';
import './assets/css/dark-theme.generated.css';
import './assets/css/dark-theme.css';

// Import AOS
// import AOS from 'aos';

function FloatingButtonsWrapper() {
  const { isChatOpen, isChatPopupOpen } = useChat();
  const { isOpen: isAIOpen } = useAIAssistant();
  const location = useLocation();

  // Ẩn buttons khi ở các trang đặc biệt hoặc khi khung trợ lý AI đang mở (khung chiếm góc phải)
  const isAuthPage = location.pathname === '/login' || location.pathname === '/register';
  const isZaloPage = location.pathname === '/zalo';

  if (isAuthPage || isZaloPage || isAIOpen) return null;

  // Ẩn buttons khi ở trong phòng chat
  if (isChatOpen || isChatPopupOpen) return null;

  return (
    <FloatingContact />
  );
} function App() {
  // Initialize AOS for all pages
  // useEffect(() => {
  //   AOS.init({
  //     duration: 1000,
  //     once: true,
  //     mirror: false,
  //   });

  //   // Refresh AOS on route change
  //   AOS.refresh();
  // }, []);

  return (
    <Router>
      <AuthProvider>
        <ChatProvider>
        <AIAssistantProvider>
          <ScrollReveal />
          <Toaster position="top-right" richColors />
          <FloatingButtonsWrapper />
          <ChatPopup />
          <AIAssistantWidget />
          <Routes>
            {/* Public Routes - Authentication */}
            <Route path="/login" element={<Login />} />
            <Route path="/register" element={<Register />} />

            {/* Public Pages */}
            <Route path="/" element={<HomePage />} />
            <Route path="/about" element={<AboutPage />} />
            <Route path="/services" element={<ServicesPage />} />
            <Route path="/services/:id" element={<ServiceDetailPage />} />
            <Route path="/doctors" element={<DoctorsPage />} />
            <Route path="/contact" element={<ContactPage />} />
            <Route path="/news" element={<NewsPage />} />
            <Route path="/news/:id" element={<NewsDetailPage />} />

            {/* Protected Routes - Appointment */}
            {d8PkgRoutes()}
            <Route path="/dat-lich" element={<AppointmentPage />} />
            <Route path="/dat-lich/thanh-toan/:id" element={<PaymentPage />} />
            <Route path="/dat-lich/thanh-cong/:id" element={<AppointmentSuccessPage />} />

            {/* Profile */}
            <Route path="/profile" element={<ProfilePage />} />

            {/* Medical Record Detail */}
            <Route path="/ho-so/:id" element={<MedicalRecordDetailPage />} />

            {/* Chat */}
            <Route path="/chat" element={<ChatPage />} />

            {/* AI Chat - No Header/Footer */}
            <Route path="/ai-chat" element={<AIChatRedirect />} />

            {/* Trang Zalo của phòng khám - không Header/Footer */}
            <Route path="/zalo" element={<ZaloPage />} />

            {/* Protected Routes - Add your protected pages here */}
            {/* Example:
          <Route
            path="/appointments"
            element={
              <ProtectedRoute>
                <AppointmentsPage />
              </ProtectedRoute>
            }
          />
          */}
          </Routes>
        </AIAssistantProvider>
        </ChatProvider>
      </AuthProvider>
    </Router>
  );
}

export default App
