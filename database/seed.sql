-- Du lieu mau toi thieu de dang nhap va thu cac luong chinh. Du lieu gia, khong phai du lieu that.
-- Mat khau chung cua 4 tai khoan mau: Demo@12345 (da ma hoa BCrypt)
SET NAMES utf8mb4;

INSERT INTO khoa_bac_si (id_khoa, ten_khoa, sdt, mo_ta, trang_thai)
VALUES (1, 'Nội tổng quát', '0900000001', 'Khám và tư vấn nội khoa ngoại trú', b'1');

INSERT INTO loai_bang_cap (id_bang_cap, ten_bang_cap, ma_chuc_danh, phi_kham)
VALUES (1, 'Bác sĩ', 'BS', 200000);

INSERT INTO phong_kham (id_phong_kham, so_phong, ten_phong_kham, id_khoa)
VALUES (1, 'P101', 'Phòng khám nội 1', 1);

INSERT INTO dich_vu_kham (id_dich_vu, ma_dich_vu, ten_dich_vu, mo_ta, gia, loai, id_phong, trang_thai)
VALUES (1, 'KHAM-NOI', 'Khám nội tổng quát', 'Khám lâm sàng ban đầu', 200000, 'CHUYEN_KHOA', 1, b'1');

INSERT INTO nguoi_dung (id_nguoi_dung, email, mat_khau, name, vai_tro, trang_thai, ngay_tao) VALUES
(1, 'admin@example.com',    '$2a$10$EaoaZGSbRWpwsl5XiHMuNuNjCI1YDVi19fVKSRW83bTGDIYtNFRjS', 'Quản trị viên mẫu', 'ADMIN',     b'1', NOW(6)),
(2, 'letan@example.com',    '$2a$10$EaoaZGSbRWpwsl5XiHMuNuNjCI1YDVi19fVKSRW83bTGDIYtNFRjS', 'Lễ tân mẫu',       'LE_TAN',    b'1', NOW(6)),
(3, 'bacsi@example.com',    '$2a$10$EaoaZGSbRWpwsl5XiHMuNuNjCI1YDVi19fVKSRW83bTGDIYtNFRjS', 'Bác sĩ mẫu',       'BAC_SI',    b'1', NOW(6)),
(4, 'benhnhan@example.com', '$2a$10$EaoaZGSbRWpwsl5XiHMuNuNjCI1YDVi19fVKSRW83bTGDIYtNFRjS', 'Người bệnh mẫu',   'BENH_NHAN', b'1', NOW(6));

INSERT INTO bac_si (id_bac_si, id_nguoi_dung, id_bang_cap, id_khoa, ho_ten, gioi_tinh, so_nam_kinh_nghiem, chuc_danh, trang_thai)
VALUES (1, 3, 1, 1, 'Nguyễn Văn An', 'NAM', 10, 'Bác sĩ', b'1');

INSERT INTO lich_lam_viec_bac_si (id_bac_si, id_khoa, thu_trong_tuan, ca_lam_viec, khung_gio_bat_dau, khung_gio_ket_thuc) VALUES
(1, 1, 'MONDAY',    'SANG', '08:00:00', '11:30:00'),
(1, 1, 'TUESDAY',   'SANG', '08:00:00', '11:30:00'),
(1, 1, 'WEDNESDAY', 'SANG', '08:00:00', '11:30:00'),
(1, 1, 'THURSDAY',  'SANG', '08:00:00', '11:30:00'),
(1, 1, 'FRIDAY',    'SANG', '08:00:00', '11:30:00');

INSERT INTO benh_nhan (id_benh_nhan, ma_benh_nhan, ho_ten, gioi_tinh, ngay_sinh, ngay_dang_ky)
VALUES (1, 'BN-0001', 'Người bệnh mẫu', 'NU', '1995-05-20', NOW(6));

INSERT INTO lien_ket_benh_nhan (id_nguoi_dung, id_benh_nhan, vai_tro, da_xac_thuc)
VALUES (4, 1, 'BAN_THAN', b'1');

INSERT INTO thuoc (ten_thuoc, ham_luong, dang_bao_che, don_vi_tinh, mo_ta) VALUES
('Paracetamol', '500mg', 'Viên nén', 'Viên', 'Hạ sốt, giảm đau'),
('Amoxicillin', '500mg', 'Viên nang', 'Viên', 'Kháng sinh nhóm penicillin');
