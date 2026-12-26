// Thông tin liên hệ hiển thị trên web bệnh nhân — MỘT nguồn dùng chung cho đầu trang, chân trang, trang Liên hệ và
// trang thông tin lịch hẹn để các vị trí không lệch nhau (BRAND-CONTACT).
//
// - hotline/phone/email: do người dùng chốt. Email do người dùng chốt: hoangsonvq1@gmail.com (đã sửa từ "gmai.com" gõ thiếu chữ "l").
// - address: địa chỉ hiển thị trên Google Maps của địa điểm "Phòng khám Vinmec Gardenia" trong iframe bản đồ cũ
//   (đối chiếu trực tiếp trên Maps, mã địa điểm 0x31345557560111bd:0x966c9b1d158cda38). Chỉ dùng làm vị trí THAM CHIẾU,
//   không phải địa chỉ cơ sở của hệ thống.
// - mapEmbedUrl: đúng iframe cũ, không sửa tham số.
export const CONTACT_INFO = Object.freeze({
    hotline: '0979783601',
    phone: '0979783601',
    email: 'hoangsonvq1@gmail.com',
    address: 'A1 Vinhomes Gardenia, P. Hàm Nghi, Từ Liêm, Hà Nội, Việt Nam',
    mapTitle: 'Bản đồ vị trí tham chiếu',
    mapEmbedUrl: 'https://www.google.com/maps/embed?pb=!1m18!1m12!1m3!1d29791.425401859316!2d105.75217074636357!3d21.035559701940375!2m3!1f0!2f0!3f0!3m2!1i1024!2i768!4f13.1!3m3!1m2!1s0x31345557560111bd%3A0x966c9b1d158cda38!2sPh%C3%B2ng%20kh%C3%A1m%20Vinmec%20Gardenia!5e0!3m2!1svi!2s!4v1794139630015!5m2!1svi!2s',
});

export const telHref = (number) => `tel:${number}`;
export const mailHref = (email) => `mailto:${email}`;
