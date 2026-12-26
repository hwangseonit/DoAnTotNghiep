import { useEffect, useState } from 'react';
import Header from '../components/Header';
import Carousel from '../components/Carousel';
import CustomerServices from '../components/CustomerServices';
import Hero from '../components/Hero';
import News from '../components/News';
import Services from '../components/Services';
import Departments from '../components/Departments';
import Membership from '../components/Membership';
import Testimonials from '../components/Testimonials';
import Doctors from '../components/Doctors';
import Contact from '../components/Contact';
import Footer from '../components/Footer';

// Nút cuộn lên đầu trang chỉ hiện sau khi người dùng đã cuộn xuống quá ngưỡng này (px).
const SCROLL_TOP_SHOW_AFTER = 300;

const HomePage = () => {
    const [showScrollTop, setShowScrollTop] = useState(false);

    useEffect(() => {
        const onScroll = () => setShowScrollTop(window.scrollY > SCROLL_TOP_SHOW_AFTER);
        onScroll();
        window.addEventListener('scroll', onScroll, { passive: true });
        return () => window.removeEventListener('scroll', onScroll);
    }, []);

    return (
        <div className="index-page">
            <Header />
            <div className="home-first-screen">
                <Carousel />
            </div>
            <main className="main">
                <CustomerServices />
                <News isHomePage={true} />
                <Doctors isHomePage={true} />
                <Services isHomePage={true} />
                <Departments />
                <Membership />
                <Testimonials />
                <Contact isHomePage={true} />
            </main>
            <Footer />
            <a
                href="#"
                className={`scroll-top scroll-top-home d-flex align-items-center justify-content-center${showScrollTop ? ' active' : ''}`}
                aria-label="Cuộn lên đầu trang"
                aria-hidden={!showScrollTop}
                tabIndex={showScrollTop ? 0 : -1}
                onClick={(e) => {
                    e.preventDefault();
                    window.scrollTo({ top: 0, behavior: 'smooth' });
                }}
            >
                <i className="bi bi-arrow-up-short"></i>
            </a>
        </div>
    );
};

export default HomePage;
