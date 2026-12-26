import { useAIAssistant } from './AIAssistant/useAIAssistant';
import { useState, useEffect, useLayoutEffect, useRef } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useAuth } from '../contexts/AuthContext';
import { NotificationBell } from './Notification';
import { ChatIcon } from './Chat';
import ThemeToggle from './ThemeToggle';
import { CONTACT_INFO, telHref } from '../config/contactInfo';
import { isD8PkgEnabled } from '../d8pkg/featureFlag';

const Header = () => {
  const [mobileNavActive, setMobileNavActive] = useState(false);
  const headerRef = useRef(null);
  const topRef = useRef(null);
  const [showUserDropdown, setShowUserDropdown] = useState(false);
  const { user, logout, isAuthenticated } = useAuth();
  const { open: openAssistant } = useAIAssistant();
  const navigate = useNavigate();

  // Đo chiều cao dải trên để header dính với top âm đúng bằng chiều cao đó (CSS: .header { top: calc(-1 * var(--header-top-h)) }).
  // Việc đo không phụ thuộc vị trí cuộn nên không gây vòng lặp đổi bố cục.
  useLayoutEffect(() => {
    const header = headerRef.current;
    const top = topRef.current;
    if (!header || !top) return undefined;
    // Có thể đang áp zoom toàn trang (html { zoom }): getBoundingClientRect trả về px màn hình nên chia lại cho zoom để ra px của CSS.
    const measure = () => {
      const zoom = parseFloat(getComputedStyle(document.documentElement).zoom) || 1;
      const height = top.getBoundingClientRect().height || top.offsetHeight;
      header.style.setProperty('--header-top-h', `${height / zoom}px`);
    };
    measure();
    window.addEventListener('resize', measure);
    const observer = typeof ResizeObserver === 'function' ? new ResizeObserver(measure) : null;
    if (observer) observer.observe(top);
    return () => {
      window.removeEventListener('resize', measure);
      if (observer) observer.disconnect();
    };
  }, []);

  const toggleMobileNav = () => {
    setMobileNavActive(!mobileNavActive);
  };

  const closeMobileNav = () => {
    setMobileNavActive(false);
  };

  const handleLogout = () => {
    logout();
    navigate('/login');
    closeMobileNav();
    setShowUserDropdown(false);
  };

  const toggleUserDropdown = () => {
    setShowUserDropdown(!showUserDropdown);
  };

  // Close dropdown when clicking outside
  useEffect(() => {
    const handleClickOutside = (event) => {
      if (showUserDropdown && !event.target.closest('.user-dropdown-container')) {
        setShowUserDropdown(false);
      }
    };

    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, [showUserDropdown]);

  return (
    <header id="header" ref={headerRef} className="header">
      <div className="header-top-wrapper" ref={topRef}>
        <div className="container header-top-inner">
          <div className="header-top-left">
            <Link to="/" className="header-logo" aria-label="Phòng Khám Đa Khoa Thông Minh">
              <img src="/logo_only.png" alt="" />
              <span className="header-logo-text">Phòng Khám Đa Khoa <em>Thông Minh</em></span>
            </Link>
            <div className="header-search d-none d-md-flex">
              <input type="text" placeholder="Tìm kiếm" aria-label="Tìm kiếm" />
              <button type="button" aria-label="Tìm kiếm">
                <i className="bi bi-search"></i>
              </button>
            </div>
          </div>

          <div className="header-top-right">
            <div className="header-info-group d-none d-lg-flex">
              <div className="header-info-item">
                <div className="info-icon">
                  <i className="bi bi-telephone"></i>
                </div>
                <div className="info-content">
                  <span className="info-label">Đường dây nóng</span>
                  <a href={telHref(CONTACT_INFO.hotline)} className="info-value">{CONTACT_INFO.hotline}</a>
                </div>
              </div>
              <div className="header-info-item">
                <div className="info-icon" onClick={() => {
                  // Toggle chat khi click vào icon
                  document.querySelector('.chat-icon-btn')?.click();
                }} style={{ cursor: 'pointer' }}>
                  <i className="bi bi-chat-dots"></i>
                </div>
                <div className="info-content">
                  <span className="info-label">Liên hệ</span>
                  <span className="info-value">Hỗ trợ khách hàng</span>
                </div>
              </div>
              <Link to="/ai-chat" className="header-info-item header-ai-item" aria-label="Mở trợ lý AI tư vấn y tế" onClick={(e) => { e.preventDefault(); openAssistant(); }}>
                <div className="info-icon info-icon-ai">
                  <i className="bi bi-stars"></i>
                </div>
                <div className="info-content">
                  <span className="info-label">Trợ lý AI</span>
                  <span className="info-value">Tư vấn y tế</span>
                </div>
              </Link>
              <div className="header-info-item header-theme-item">
                <ThemeToggle />
                <div className="info-content">
                  <span className="info-label">Giao diện</span>
                  <span className="info-value">Sáng / Tối</span>
                </div>
              </div>
            </div>

            <div className="header-action-group">
              <Link to="/ai-chat" className="header-ai-btn d-lg-none" aria-label="Mở trợ lý AI tư vấn y tế" onClick={(e) => { e.preventDefault(); openAssistant(); }}>
                <i className="bi bi-stars"></i>
              </Link>
              <ThemeToggle className="d-lg-none" />


              {isAuthenticated ? (
                <div className="auth-actions">
                  {/* Chat icon ẩn để giữ functionality nhưng không hiển thị */}
                  <div style={{ display: 'none' }}>
                    <ChatIcon />
                  </div>
                  <NotificationBell />

                  <div className="user-dropdown-container">
                    <button
                      className="user-info-btn"
                      onClick={toggleUserDropdown}
                      onMouseEnter={(e) => e.currentTarget.classList.add('hovered')}
                      onMouseLeave={(e) => e.currentTarget.classList.remove('hovered')}
                    >
                      <i className="bi bi-person-circle"></i>
                      <span>{user?.name || user?.username}</span>
                      <i className={`bi bi-chevron-${showUserDropdown ? 'up' : 'down'}`}></i>
                    </button>

                    {showUserDropdown && (
                      <div className="user-dropdown">
                        <Link to="/profile" onClick={() => setShowUserDropdown(false)}>
                          <i className="bi bi-person-circle"></i>
                          <span>Thông tin tài khoản</span>
                        </Link>
                        <button onClick={handleLogout}>
                          <i className="bi bi-box-arrow-right"></i>
                          <span>Đăng xuất</span>
                        </button>
                      </div>
                    )}
                  </div>
                </div>
              ) : (
                <div className="auth-links">
                  <Link to="/register">Đăng ký</Link>
                  <span className="divider">|</span>
                  <Link to="/login">Đăng nhập</Link>
                </div>
              )}
            </div>
          </div>
        </div>

        <div className="container header-search-mobile d-md-none">
          <div className="header-search">
            <input type="text" placeholder="Tìm kiếm" aria-label="Tìm kiếm" />
            <button type="button" aria-label="Tìm kiếm">
              <i className="bi bi-search"></i>
            </button>
          </div>
        </div>
      </div>

      <div className="header-bottom">
        <div className="container header-bottom-inner">
          <nav id="navmenu" className={`navmenu ${mobileNavActive ? 'mobile-nav-active' : ''}`}>
            <ul>
              <li>
                <Link to="/" onClick={closeMobileNav}>
                  Trang chủ
                </Link>
              </li>
              <li>
                <Link to="/about" onClick={closeMobileNav}>
                  Giới thiệu
                </Link>
              </li>
              <li>
                <Link to="/services" onClick={closeMobileNav}>
                  Dịch vụ y tế
                </Link>
              </li>
              {isD8PkgEnabled() && (
                <li>
                  <Link to="/goi-kham" onClick={closeMobileNav}>
                    Gói Khám
                  </Link>
                </li>
              )}
              <li>
                <Link to="/doctors" onClick={closeMobileNav}>
                  Đội ngũ Bác sĩ
                </Link>
              </li>
              <li>
                <Link to="/news" onClick={closeMobileNav}>
                  Tin tức y tế
                </Link>
              </li>
              <li>
                <Link to="/contact" onClick={closeMobileNav}>
                  Liên hệ
                </Link>
              </li>

              {isAuthenticated && (
                <li>
                  <Link to="/dat-lich" onClick={closeMobileNav}>
                    Đặt lịch
                  </Link>
                </li>
              )}
            </ul>
            <i
              className={`mobile-nav-toggle d-xl-none ${mobileNavActive ? 'bi-x' : 'bi-list'}`}
              onClick={toggleMobileNav}
            ></i>
          </nav>
        </div>
      </div>
    </header>
  );
};

export default Header;
