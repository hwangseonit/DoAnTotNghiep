-- MySQL dump 10.13  Distrib 8.4.11, for Linux (x86_64)
--
-- Host: 127.0.0.1    Database: pk_local
-- ------------------------------------------------------
-- Server version	8.4.11

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `anh_xet_nghiem`
--

DROP TABLE IF EXISTS `anh_xet_nghiem`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `anh_xet_nghiem` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_ket_qua` int DEFAULT NULL,
  `url` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKs1soqlobrc7tdmc4eok2o7gd0` (`id_ket_qua`),
  CONSTRAINT `FKs1soqlobrc7tdmc4eok2o7gd0` FOREIGN KEY (`id_ket_qua`) REFERENCES `ket_qua_xet_nghiem` (`id_ket_qua`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `bac_si`
--

DROP TABLE IF EXISTS `bac_si`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `bac_si` (
  `id_bac_si` int NOT NULL AUTO_INCREMENT,
  `id_bang_cap` int DEFAULT NULL,
  `id_khoa` int DEFAULT NULL,
  `id_nguoi_dung` int DEFAULT NULL,
  `ngay_sinh` date DEFAULT NULL,
  `so_nam_kinh_nghiem` int DEFAULT NULL,
  `trang_thai` bit(1) DEFAULT NULL,
  `sdt` varchar(20) DEFAULT NULL,
  `anh_nguoi_dung` varchar(500) DEFAULT NULL,
  `chuc_danh` varchar(255) DEFAULT NULL,
  `dia_chi` varchar(255) DEFAULT NULL,
  `ho_ten` varchar(255) NOT NULL,
  `gioi_tinh` enum('NAM','NU') DEFAULT NULL,
  PRIMARY KEY (`id_bac_si`),
  UNIQUE KEY `UK3gbt3by3qufgul206tqe5qnyy` (`id_nguoi_dung`),
  KEY `FKep0rc9lsc3n051kbm8be2o5a6` (`id_bang_cap`),
  KEY `FKlfy6uhfwoocrasoa16e3gr23c` (`id_khoa`),
  CONSTRAINT `FK7rbj92ucs9drjd5cpiffjtsek` FOREIGN KEY (`id_nguoi_dung`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `FKep0rc9lsc3n051kbm8be2o5a6` FOREIGN KEY (`id_bang_cap`) REFERENCES `loai_bang_cap` (`id_bang_cap`),
  CONSTRAINT `FKlfy6uhfwoocrasoa16e3gr23c` FOREIGN KEY (`id_khoa`) REFERENCES `khoa_bac_si` (`id_khoa`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `banner`
--

DROP TABLE IF EXISTS `banner`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `banner` (
  `id_banner` int NOT NULL AUTO_INCREMENT,
  `ngay_bat_dau` date DEFAULT NULL,
  `ngay_ket_thuc` date DEFAULT NULL,
  `trang_thai` varchar(50) DEFAULT NULL,
  `hinh_anh` varchar(255) NOT NULL,
  `lien_ket` varchar(255) DEFAULT NULL,
  `tieu_de` varchar(255) NOT NULL,
  PRIMARY KEY (`id_banner`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `benh_nhan`
--

DROP TABLE IF EXISTS `benh_nhan`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `benh_nhan` (
  `can_nang` decimal(5,2) DEFAULT NULL,
  `chieu_cao` decimal(5,2) DEFAULT NULL,
  `id_benh_nhan` int NOT NULL AUTO_INCREMENT,
  `ngay_sinh` date DEFAULT NULL,
  `ngay_dang_ky` datetime(6) DEFAULT NULL,
  `nhom_mau` varchar(10) DEFAULT NULL,
  `ma_benh_nhan` varchar(20) DEFAULT NULL,
  `anh_nguoi_dung` varchar(500) DEFAULT NULL,
  `cccd` varchar(255) DEFAULT NULL,
  `dia_chi` varchar(255) DEFAULT NULL,
  `ho_ten` varchar(255) DEFAULT NULL,
  `sdt` varchar(255) DEFAULT NULL,
  `sync` varchar(255) DEFAULT NULL,
  `gioi_tinh` enum('NAM','NU') DEFAULT NULL,
  PRIMARY KEY (`id_benh_nhan`),
  UNIQUE KEY `UKa94ta90fn2kv5pxfsllvofx1f` (`ma_benh_nhan`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `blog`
--

DROP TABLE IF EXISTS `blog`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `blog` (
  `id_blog` int NOT NULL AUTO_INCREMENT,
  `ngay_dang` date DEFAULT NULL,
  `trang_thai` varchar(50) DEFAULT NULL,
  `hinh_anh` varchar(255) DEFAULT NULL,
  `noi_dung` text,
  `tac_gia` varchar(255) DEFAULT NULL,
  `tieu_de` varchar(255) NOT NULL,
  PRIMARY KEY (`id_blog`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `buoc_goi`
--

DROP TABLE IF EXISTS `buoc_goi`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `buoc_goi` (
  `id_buoc` int NOT NULL AUTO_INCREMENT,
  `id_phien_ban` int NOT NULL,
  `thu_tu` int NOT NULL,
  `loai` enum('TIEP_NHAN','SINH_HIEU','XET_NGHIEM','KHAM','KET_LUAN') NOT NULL,
  `ten` varchar(255) NOT NULL,
  `bat_buoc` bit(1) NOT NULL,
  `id_nguon_luc_phong` int NOT NULL,
  `id_nguon_luc_nhan_luc` int DEFAULT NULL,
  `id_dich_vu_xet_nghiem` int DEFAULT NULL,
  `offset_phut` int NOT NULL,
  `thoi_luong_phut` int NOT NULL,
  PRIMARY KEY (`id_buoc`),
  UNIQUE KEY `uk_buoc_goi_thu_tu` (`id_phien_ban`,`thu_tu`),
  KEY `fk_buoc_goi_phong` (`id_nguon_luc_phong`),
  KEY `fk_buoc_goi_nhan_luc` (`id_nguon_luc_nhan_luc`),
  KEY `fk_buoc_goi_xet_nghiem` (`id_dich_vu_xet_nghiem`),
  CONSTRAINT `fk_buoc_goi_nhan_luc` FOREIGN KEY (`id_nguon_luc_nhan_luc`) REFERENCES `nguon_luc` (`id_nguon_luc`),
  CONSTRAINT `fk_buoc_goi_phien_ban` FOREIGN KEY (`id_phien_ban`) REFERENCES `phien_ban_goi` (`id_phien_ban`),
  CONSTRAINT `fk_buoc_goi_phong` FOREIGN KEY (`id_nguon_luc_phong`) REFERENCES `nguon_luc` (`id_nguon_luc`),
  CONSTRAINT `fk_buoc_goi_xet_nghiem` FOREIGN KEY (`id_dich_vu_xet_nghiem`) REFERENCES `dich_vu_kham` (`id_dich_vu`),
  CONSTRAINT `ck_buoc_goi_thoi_gian` CHECK (((`offset_phut` >= 0) and (`thoi_luong_phut` > 0))),
  CONSTRAINT `ck_buoc_goi_xet_nghiem` CHECK (((`loai` = _utf8mb4'XET_NGHIEM') = (`id_dich_vu_xet_nghiem` is not null)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `buoc_goi_tien_quyet`
--

DROP TABLE IF EXISTS `buoc_goi_tien_quyet`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `buoc_goi_tien_quyet` (
  `id_buoc` int NOT NULL,
  `id_buoc_tien_quyet` int NOT NULL,
  PRIMARY KEY (`id_buoc`,`id_buoc_tien_quyet`),
  KEY `fk_tien_quyet_truoc` (`id_buoc_tien_quyet`),
  CONSTRAINT `fk_tien_quyet_buoc` FOREIGN KEY (`id_buoc`) REFERENCES `buoc_goi` (`id_buoc`),
  CONSTRAINT `fk_tien_quyet_truoc` FOREIGN KEY (`id_buoc_tien_quyet`) REFERENCES `buoc_goi` (`id_buoc`),
  CONSTRAINT `ck_tien_quyet_khac` CHECK ((`id_buoc` <> `id_buoc_tien_quyet`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chat_session`
--

DROP TABLE IF EXISTS `chat_session`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_session` (
  `id_admin` int NOT NULL,
  `id_benh_nhan` int NOT NULL,
  `id_chat_session` int NOT NULL AUTO_INCREMENT,
  `ngay_bat_dau` datetime(6) DEFAULT NULL,
  `ngay_ket_thuc` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id_chat_session`),
  KEY `FKqskw3oy5lh3iuott3edbq1042` (`id_admin`),
  KEY `FKr6m486n9b2wctffq47pcy54vk` (`id_benh_nhan`),
  CONSTRAINT `FKqskw3oy5lh3iuott3edbq1042` FOREIGN KEY (`id_admin`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `FKr6m486n9b2wctffq47pcy54vk` FOREIGN KEY (`id_benh_nhan`) REFERENCES `benh_nhan` (`id_benh_nhan`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chi_dinh_xet_nghiem`
--

DROP TABLE IF EXISTS `chi_dinh_xet_nghiem`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chi_dinh_xet_nghiem` (
  `gia` decimal(15,2) DEFAULT NULL,
  `id_bac_si_chi_dinh` int DEFAULT NULL,
  `id_bac_si_thuc_hien` int DEFAULT NULL,
  `id_chi_dinh` int NOT NULL AUTO_INCREMENT,
  `id_dich_vu` int DEFAULT NULL,
  `id_phieu_kham` int DEFAULT NULL,
  `ngay_chi_dinh` datetime(6) DEFAULT NULL,
  `ngay_hen_tra_ket_qua` datetime(6) DEFAULT NULL,
  `thoi_gian_vao_hang` datetime(6) DEFAULT NULL,
  `chuan_doan` varchar(255) DEFAULT NULL,
  `ma_chi_dinh` varchar(255) DEFAULT NULL,
  `phong_thuc_hien` varchar(255) DEFAULT NULL,
  `trang_thai` enum('CHO_KET_QUA','CHO_THUC_HIEN','DANG_THUC_HIEN','HOAN_THANH','HUY_BO') DEFAULT NULL,
  PRIMARY KEY (`id_chi_dinh`),
  KEY `FKhdrcokcg6ks93eynpsh2bfbpd` (`id_dich_vu`),
  KEY `FK1ugbl1vif0ji9nodsohc58yt7` (`id_phieu_kham`),
  KEY `FKibmrnoo0bq7acmwnk4ou2sf3v` (`id_bac_si_chi_dinh`),
  KEY `FKesneoppqj189hviebdkkd7hxs` (`id_bac_si_thuc_hien`),
  CONSTRAINT `FK1ugbl1vif0ji9nodsohc58yt7` FOREIGN KEY (`id_phieu_kham`) REFERENCES `phieu_kham_benh` (`id_phieu_kham`),
  CONSTRAINT `FKesneoppqj189hviebdkkd7hxs` FOREIGN KEY (`id_bac_si_thuc_hien`) REFERENCES `bac_si` (`id_bac_si`),
  CONSTRAINT `FKhdrcokcg6ks93eynpsh2bfbpd` FOREIGN KEY (`id_dich_vu`) REFERENCES `dich_vu_kham` (`id_dich_vu`),
  CONSTRAINT `FKibmrnoo0bq7acmwnk4ou2sf3v` FOREIGN KEY (`id_bac_si_chi_dinh`) REFERENCES `bac_si` (`id_bac_si`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chi_so_do`
--

DROP TABLE IF EXISTS `chi_so_do`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chi_so_do` (
  `id` int NOT NULL AUTO_INCREMENT,
  `don_vi` varchar(255) DEFAULT NULL,
  `khoang_tham_chieu` varchar(255) DEFAULT NULL,
  `phuong_thuc` varchar(255) DEFAULT NULL,
  `ten_chi_so` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chi_tiet_chi_so_dich_vu`
--

DROP TABLE IF EXISTS `chi_tiet_chi_so_dich_vu`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chi_tiet_chi_so_dich_vu` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_chi_so` int DEFAULT NULL,
  `id_dich_vu` int DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKhshchoaapo7g8s0x94vjoc9gf` (`id_dich_vu`),
  KEY `FKphsu3ctkgunu3wr551l888tmm` (`id_chi_so`),
  CONSTRAINT `FKhshchoaapo7g8s0x94vjoc9gf` FOREIGN KEY (`id_dich_vu`) REFERENCES `dich_vu_kham` (`id_dich_vu`),
  CONSTRAINT `FKphsu3ctkgunu3wr551l888tmm` FOREIGN KEY (`id_chi_so`) REFERENCES `chi_so_do` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chi_tiet_dich_vu`
--

DROP TABLE IF EXISTS `chi_tiet_dich_vu`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chi_tiet_dich_vu` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_goi_kham` int DEFAULT NULL,
  `id_xet_nghiem` int DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKkcs07r15f46lpd5f70qbe6x73` (`id_goi_kham`),
  KEY `FK1ercy0fr5iqib43b819mk3s4y` (`id_xet_nghiem`),
  CONSTRAINT `FK1ercy0fr5iqib43b819mk3s4y` FOREIGN KEY (`id_xet_nghiem`) REFERENCES `dich_vu_kham` (`id_dich_vu`),
  CONSTRAINT `FKkcs07r15f46lpd5f70qbe6x73` FOREIGN KEY (`id_goi_kham`) REFERENCES `dich_vu_kham` (`id_dich_vu`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chi_tiet_don_thuoc`
--

DROP TABLE IF EXISTS `chi_tiet_don_thuoc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chi_tiet_don_thuoc` (
  `id_chi_tiet` int NOT NULL AUTO_INCREMENT,
  `id_don_thuoc` int NOT NULL,
  `id_thuoc` int DEFAULT NULL,
  `so_luong` int DEFAULT NULL,
  `huong_dan_su_dung` text,
  PRIMARY KEY (`id_chi_tiet`),
  KEY `FKhe10idrtn99vnfs13j47y3oex` (`id_thuoc`),
  KEY `FKlrc9igeljfpk58gww1s2ywl9f` (`id_don_thuoc`),
  CONSTRAINT `FKhe10idrtn99vnfs13j47y3oex` FOREIGN KEY (`id_thuoc`) REFERENCES `thuoc` (`id_thuoc`),
  CONSTRAINT `FKlrc9igeljfpk58gww1s2ywl9f` FOREIGN KEY (`id_don_thuoc`) REFERENCES `don_thuoc` (`id_don_thuoc`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chi_tiet_hoa_don`
--

DROP TABLE IF EXISTS `chi_tiet_hoa_don`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chi_tiet_hoa_don` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_dich_vu` int NOT NULL,
  `id_hoa_don` int NOT NULL,
  `phi_dich_vu` decimal(38,2) DEFAULT NULL,
  `so_tien_thanh_toan` decimal(38,2) DEFAULT NULL,
  `mo_ta` varchar(255) DEFAULT NULL,
  `phuong_thuc_thanh_toan` enum('CHUYEN_KHOAN','TIEN_MAT') DEFAULT NULL,
  `trang_thai` enum('CHUA_THANH_TOAN','DA_THANH_TOAN','THANH_TOAN_MOT_PHAN') DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKlkekh9jmg1dvsbsrbvkast0pt` (`id_dich_vu`),
  KEY `FKl5tm936ouxmdokqbas281el5i` (`id_hoa_don`),
  CONSTRAINT `FKl5tm936ouxmdokqbas281el5i` FOREIGN KEY (`id_hoa_don`) REFERENCES `hoa_don_thanh_toan` (`id_hoa_don`),
  CONSTRAINT `FKlkekh9jmg1dvsbsrbvkast0pt` FOREIGN KEY (`id_dich_vu`) REFERENCES `dich_vu_kham` (`id_dich_vu`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chi_tiet_ket_qua`
--

DROP TABLE IF EXISTS `chi_tiet_ket_qua`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chi_tiet_ket_qua` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_chi_so` int DEFAULT NULL,
  `id_ket_qua` int DEFAULT NULL,
  `don_vi` varchar(255) DEFAULT NULL,
  `gia_tri_thuc_te` varchar(255) DEFAULT NULL,
  `khoang_tham_chieu` varchar(255) DEFAULT NULL,
  `ten_chi_so` varchar(255) DEFAULT NULL,
  `danh_gia_nguong` enum('CAO','CHUA_XAC_DINH','THAP','TRUNG_BINH') DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKh6nm1w0kipperk0hg3x1c7dmj` (`id_ket_qua`),
  KEY `FKsc7ip1bqf4bkk73metdf3fn28` (`id_chi_so`),
  CONSTRAINT `FKh6nm1w0kipperk0hg3x1c7dmj` FOREIGN KEY (`id_ket_qua`) REFERENCES `ket_qua_xet_nghiem` (`id_ket_qua`),
  CONSTRAINT `FKsc7ip1bqf4bkk73metdf3fn28` FOREIGN KEY (`id_chi_so`) REFERENCES `chi_so_do` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `danh_gia`
--

DROP TABLE IF EXISTS `danh_gia`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `danh_gia` (
  `diem_danh_gia` int DEFAULT NULL,
  `id_danh_gia` int NOT NULL AUTO_INCREMENT,
  `id_nguoi_dung` int DEFAULT NULL,
  `nhan_xet` text,
  PRIMARY KEY (`id_danh_gia`),
  KEY `FKjchlar6sa2olqd5c2nn8dbag6` (`id_nguoi_dung`),
  CONSTRAINT `FKjchlar6sa2olqd5c2nn8dbag6` FOREIGN KEY (`id_nguoi_dung`) REFERENCES `nguoi_dung` (`id_nguoi_dung`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `dat_lich_kham`
--

DROP TABLE IF EXISTS `dat_lich_kham`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dat_lich_kham` (
  `gio_kham` time(6) NOT NULL,
  `id_bac_si` int DEFAULT NULL,
  `id_benh_nhan` int DEFAULT NULL,
  `id_dat_lich` int NOT NULL AUTO_INCREMENT,
  `id_dich_vu_kham` int DEFAULT NULL,
  `ngay_kham` date NOT NULL,
  `nguoi_xac_nhan` int DEFAULT NULL,
  `tong_tien` decimal(38,2) DEFAULT NULL,
  `ngay_dat_lich` datetime(6) DEFAULT NULL,
  `email` varchar(255) DEFAULT NULL,
  `trieu_chung` text,
  `trang_thai` enum('DA_XAC_NHAN','HOAN_THANH','HUY','KHONG_DEN') DEFAULT NULL,
  `id_suat` int DEFAULT NULL,
  `id_phien_ban_goi` int DEFAULT NULL,
  `ly_do_huy` varchar(500) DEFAULT NULL,
  `nguoi_huy` int DEFAULT NULL,
  `thoi_diem_huy` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id_dat_lich`),
  KEY `FK6rjrtq1t4y3vohlny5y9sa3gh` (`nguoi_xac_nhan`),
  KEY `FKf1kehnmis7kw0dytibncu2i52` (`id_bac_si`),
  KEY `FK304j3ymn5hc3fh0yacvfuagro` (`id_dich_vu_kham`),
  KEY `FKehclvbt3uwac7saa93llqa09i` (`id_benh_nhan`),
  KEY `idx_dat_lich_suat` (`id_suat`),
  KEY `fk_dat_lich_phien_ban` (`id_phien_ban_goi`),
  KEY `fk_dat_lich_nguoi_huy` (`nguoi_huy`),
  CONSTRAINT `FK304j3ymn5hc3fh0yacvfuagro` FOREIGN KEY (`id_dich_vu_kham`) REFERENCES `dich_vu_kham` (`id_dich_vu`),
  CONSTRAINT `FK6rjrtq1t4y3vohlny5y9sa3gh` FOREIGN KEY (`nguoi_xac_nhan`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `fk_dat_lich_nguoi_huy` FOREIGN KEY (`nguoi_huy`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `fk_dat_lich_phien_ban` FOREIGN KEY (`id_phien_ban_goi`) REFERENCES `phien_ban_goi` (`id_phien_ban`),
  CONSTRAINT `fk_dat_lich_suat` FOREIGN KEY (`id_suat`) REFERENCES `suat_goi_kham` (`id_suat`),
  CONSTRAINT `FKehclvbt3uwac7saa93llqa09i` FOREIGN KEY (`id_benh_nhan`) REFERENCES `benh_nhan` (`id_benh_nhan`),
  CONSTRAINT `FKf1kehnmis7kw0dytibncu2i52` FOREIGN KEY (`id_bac_si`) REFERENCES `bac_si` (`id_bac_si`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `dich_vu_kham`
--

DROP TABLE IF EXISTS `dich_vu_kham`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dich_vu_kham` (
  `gia` decimal(15,2) DEFAULT NULL,
  `id_dich_vu` int NOT NULL AUTO_INCREMENT,
  `id_phong` int DEFAULT NULL,
  `trang_thai` bit(1) DEFAULT NULL,
  `ma_dich_vu` varchar(50) DEFAULT NULL,
  `mo_ta` text,
  `ten_dich_vu` varchar(255) NOT NULL,
  `loai` enum('CHUAN_DOAN_HINH_ANH','CHUYEN_KHOA','DICH_VU','KHAC','XET_NGHIEM') DEFAULT NULL,
  `dang_ban` bit(1) DEFAULT NULL,
  `id_phien_ban_hien_hanh` int DEFAULT NULL,
  `version_goi` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id_dich_vu`),
  UNIQUE KEY `UKecx2na1d5i0tgp3ipywgyj150` (`id_phong`),
  UNIQUE KEY `UKm3g8ocsmvedbt70ma6g1un8uq` (`ma_dich_vu`),
  KEY `fk_dich_vu_phien_ban_hien_hanh` (`id_phien_ban_hien_hanh`),
  CONSTRAINT `fk_dich_vu_phien_ban_hien_hanh` FOREIGN KEY (`id_phien_ban_hien_hanh`) REFERENCES `phien_ban_goi` (`id_phien_ban`),
  CONSTRAINT `FKmv4vj7mbtm67cs1p4dcmdynvt` FOREIGN KEY (`id_phong`) REFERENCES `phong_kham` (`id_phong_kham`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `dieu_chinh_nguon_luc`
--

DROP TABLE IF EXISTS `dieu_chinh_nguon_luc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `dieu_chinh_nguon_luc` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_dat_lich` int NOT NULL,
  `id_buoc` int NOT NULL,
  `loai` enum('PHONG','NHAN_LUC') NOT NULL,
  `id_nguon_luc_cu` int NOT NULL,
  `id_nguon_luc_moi` int NOT NULL,
  `ly_do` varchar(500) NOT NULL,
  `nguoi_duyet` int NOT NULL,
  `thoi_diem` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_dieu_chinh_lich_buoc` (`id_dat_lich`,`id_buoc`,`loai`),
  KEY `fk_dieu_chinh_buoc` (`id_buoc`),
  KEY `fk_dieu_chinh_cu` (`id_nguon_luc_cu`),
  KEY `fk_dieu_chinh_moi` (`id_nguon_luc_moi`),
  KEY `fk_dieu_chinh_nguoi` (`nguoi_duyet`),
  CONSTRAINT `fk_dieu_chinh_buoc` FOREIGN KEY (`id_buoc`) REFERENCES `buoc_goi` (`id_buoc`),
  CONSTRAINT `fk_dieu_chinh_cu` FOREIGN KEY (`id_nguon_luc_cu`) REFERENCES `nguon_luc` (`id_nguon_luc`),
  CONSTRAINT `fk_dieu_chinh_lich` FOREIGN KEY (`id_dat_lich`) REFERENCES `dat_lich_kham` (`id_dat_lich`),
  CONSTRAINT `fk_dieu_chinh_moi` FOREIGN KEY (`id_nguon_luc_moi`) REFERENCES `nguon_luc` (`id_nguon_luc`),
  CONSTRAINT `fk_dieu_chinh_nguoi` FOREIGN KEY (`nguoi_duyet`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `ck_dieu_chinh_khac` CHECK ((`id_nguon_luc_cu` <> `id_nguon_luc_moi`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `don_thuoc`
--

DROP TABLE IF EXISTS `don_thuoc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `don_thuoc` (
  `id_don_thuoc` int NOT NULL AUTO_INCREMENT,
  `id_phieu_kham` int NOT NULL,
  `ngay_ke_don` datetime(6) DEFAULT NULL,
  `ma_don_thuoc` varchar(20) DEFAULT NULL,
  `bac_si_ke_thuoc` varchar(255) DEFAULT NULL,
  `huong_dan_chung` text,
  PRIMARY KEY (`id_don_thuoc`),
  UNIQUE KEY `UKme2rcyrky8128n0dhnvw24312` (`id_phieu_kham`),
  UNIQUE KEY `UKsmj9lyrja5xk3iogk6xhcf7kb` (`ma_don_thuoc`),
  CONSTRAINT `FKb31w909wqjeh7yvn8tiivihq8` FOREIGN KEY (`id_phieu_kham`) REFERENCES `phieu_kham_benh` (`id_phieu_kham`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `giu_cho`
--

DROP TABLE IF EXISTS `giu_cho`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `giu_cho` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_dat_lich` int NOT NULL,
  `id_buoc` int NOT NULL,
  `id_nguon_luc` int NOT NULL,
  `ngay` date NOT NULL,
  `khung` time NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_giu_cho` (`id_dat_lich`,`id_buoc`,`id_nguon_luc`,`khung`),
  KEY `idx_giu_cho_nguon_luc` (`id_nguon_luc`,`ngay`,`khung`),
  KEY `fk_giu_cho_buoc` (`id_buoc`),
  CONSTRAINT `fk_giu_cho_buoc` FOREIGN KEY (`id_buoc`) REFERENCES `buoc_goi` (`id_buoc`),
  CONSTRAINT `fk_giu_cho_dat_lich` FOREIGN KEY (`id_dat_lich`) REFERENCES `dat_lich_kham` (`id_dat_lich`),
  CONSTRAINT `fk_giu_cho_nguon_luc` FOREIGN KEY (`id_nguon_luc`) REFERENCES `nguon_luc` (`id_nguon_luc`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `hoa_don_thanh_toan`
--

DROP TABLE IF EXISTS `hoa_don_thanh_toan`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `hoa_don_thanh_toan` (
  `id_benh_nhan` int NOT NULL,
  `id_hoa_don` int NOT NULL AUTO_INCREMENT,
  `id_phieu_kham` int NOT NULL,
  `nguoi_thu_tien` int DEFAULT NULL,
  `so_tien_thanh_toan` decimal(15,2) NOT NULL,
  `tong_tien` decimal(15,2) NOT NULL,
  `ngay_thanh_toan` datetime(6) DEFAULT NULL,
  `payos_order` bigint DEFAULT NULL,
  `ma_hoa_don` varchar(50) DEFAULT NULL,
  `ghi_chu` text,
  `phuong_thuc` enum('CHUYEN_KHOAN','TIEN_MAT') DEFAULT NULL,
  `trang_thai` enum('CHUA_THANH_TOAN','DA_THANH_TOAN','THANH_TOAN_MOT_PHAN') DEFAULT NULL,
  PRIMARY KEY (`id_hoa_don`),
  UNIQUE KEY `UK7anqudvcro93sabwkmmmuiw1a` (`id_phieu_kham`),
  UNIQUE KEY `UK71nnc0chwo5er6kvy4mxyvky5` (`ma_hoa_don`),
  KEY `FKeyaqqkpse36332jfkyocqwdgt` (`nguoi_thu_tien`),
  KEY `FK85dsjyvg6bg09kcr45vrg1xky` (`id_benh_nhan`),
  CONSTRAINT `FK85dsjyvg6bg09kcr45vrg1xky` FOREIGN KEY (`id_benh_nhan`) REFERENCES `benh_nhan` (`id_benh_nhan`),
  CONSTRAINT `FK8vx0un1rvlofj5w6qitls2mrk` FOREIGN KEY (`id_phieu_kham`) REFERENCES `phieu_kham_benh` (`id_phieu_kham`),
  CONSTRAINT `FKeyaqqkpse36332jfkyocqwdgt` FOREIGN KEY (`nguoi_thu_tien`) REFERENCES `nguoi_dung` (`id_nguoi_dung`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `ket_qua_xet_nghiem`
--

DROP TABLE IF EXISTS `ket_qua_xet_nghiem`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ket_qua_xet_nghiem` (
  `id_chi_dinh` int NOT NULL,
  `id_ket_qua` int NOT NULL AUTO_INCREMENT,
  `ngay_thuc_hien` datetime(6) DEFAULT NULL,
  `thoi_gian_lay_mau` datetime(6) DEFAULT NULL,
  `ghi_chu_ky_thuat` varchar(255) DEFAULT NULL,
  `giai_thich` varchar(255) DEFAULT NULL,
  `ket_luan` varchar(255) DEFAULT NULL,
  `ket_qua_chi_tiet` text,
  `trang_thai` enum('CAN_KIEM_TRA_LAI','HOAN_THANH') DEFAULT NULL,
  PRIMARY KEY (`id_ket_qua`),
  UNIQUE KEY `UKd808fmfelbcwxhdvd3wqa3e1s` (`id_chi_dinh`),
  CONSTRAINT `FKbqmo6jy0gq6rfcloyk61uny9b` FOREIGN KEY (`id_chi_dinh`) REFERENCES `chi_dinh_xet_nghiem` (`id_chi_dinh`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `khoa_bac_si`
--

DROP TABLE IF EXISTS `khoa_bac_si`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `khoa_bac_si` (
  `id_khoa` int NOT NULL AUTO_INCREMENT,
  `trang_thai` bit(1) DEFAULT NULL,
  `sdt` varchar(15) NOT NULL,
  `mo_ta` text,
  `ten_khoa` varchar(255) NOT NULL,
  PRIMARY KEY (`id_khoa`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `lich_lam_viec_bac_si`
--

DROP TABLE IF EXISTS `lich_lam_viec_bac_si`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `lich_lam_viec_bac_si` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_bac_si` int NOT NULL,
  `id_khoa` int DEFAULT NULL,
  `khung_gio_bat_dau` time(6) NOT NULL,
  `khung_gio_ket_thuc` time(6) NOT NULL,
  `ca_lam_viec` enum('CHIEU','SANG','TOI') NOT NULL,
  `thu_trong_tuan` enum('FRIDAY','MONDAY','SATURDAY','SUNDAY','THURSDAY','TUESDAY','WEDNESDAY') NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FK4npt4qh0mudlajmfqiydbr66b` (`id_bac_si`),
  CONSTRAINT `FK4npt4qh0mudlajmfqiydbr66b` FOREIGN KEY (`id_bac_si`) REFERENCES `bac_si` (`id_bac_si`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `lien_ket_benh_nhan`
--

DROP TABLE IF EXISTS `lien_ket_benh_nhan`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `lien_ket_benh_nhan` (
  `da_xac_thuc` bit(1) DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `id_benh_nhan` int DEFAULT NULL,
  `id_nguoi_dung` int DEFAULT NULL,
  `vai_tro` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK8ramig3lt7p5swaquqctbh744` (`id_benh_nhan`),
  KEY `FKnep8vcw36pejl6ks0mb2exbq4` (`id_nguoi_dung`),
  CONSTRAINT `FK8ramig3lt7p5swaquqctbh744` FOREIGN KEY (`id_benh_nhan`) REFERENCES `benh_nhan` (`id_benh_nhan`),
  CONSTRAINT `FKnep8vcw36pejl6ks0mb2exbq4` FOREIGN KEY (`id_nguoi_dung`) REFERENCES `nguoi_dung` (`id_nguoi_dung`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `loai_bang_cap`
--

DROP TABLE IF EXISTS `loai_bang_cap`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `loai_bang_cap` (
  `id_bang_cap` int NOT NULL AUTO_INCREMENT,
  `phi_kham` decimal(12,0) NOT NULL,
  `ma_chuc_danh` varchar(255) DEFAULT NULL,
  `ten_bang_cap` varchar(255) NOT NULL,
  PRIMARY KEY (`id_bang_cap`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `nghi_phep`
--

DROP TABLE IF EXISTS `nghi_phep`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `nghi_phep` (
  `bat_dau` time(6) DEFAULT NULL,
  `id` int NOT NULL AUTO_INCREMENT,
  `id_bac_si` int DEFAULT NULL,
  `ket_thuc` time(6) DEFAULT NULL,
  `ngay_gui` date DEFAULT NULL,
  `ngay_nghi` date DEFAULT NULL,
  `nguoi_duyet` int DEFAULT NULL,
  `ly_do_nghi` varchar(255) DEFAULT NULL,
  `trang_thai_nghi` enum('CHO_DUYET','DA_DUYET','TU_CHOI') DEFAULT NULL,
  `tam_khoa` bit(1) NOT NULL DEFAULT b'0',
  `thoi_diem_tam_khoa` datetime(6) DEFAULT NULL,
  `nguoi_tam_khoa` int DEFAULT NULL,
  `ly_do_tu_choi` varchar(500) DEFAULT NULL,
  `thoi_diem_xu_ly` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKqh4qk4i0lsp3dmn45enp90lv2` (`nguoi_duyet`),
  KEY `idx_nghi_phep_bac_si_ngay` (`id_bac_si`,`ngay_nghi`),
  KEY `idx_nghi_phep_nguoi_tam_khoa` (`nguoi_tam_khoa`),
  CONSTRAINT `fk_nghi_phep_nguoi_tam_khoa` FOREIGN KEY (`nguoi_tam_khoa`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `FKh4qelbj24n0w8voh0u3mmefr9` FOREIGN KEY (`id_bac_si`) REFERENCES `bac_si` (`id_bac_si`),
  CONSTRAINT `FKqh4qk4i0lsp3dmn45enp90lv2` FOREIGN KEY (`nguoi_duyet`) REFERENCES `nguoi_dung` (`id_nguoi_dung`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `nguoi_dung`
--

DROP TABLE IF EXISTS `nguoi_dung`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `nguoi_dung` (
  `id_nguoi_dung` int NOT NULL AUTO_INCREMENT,
  `trang_thai` bit(1) DEFAULT NULL,
  `ngay_tao` datetime(6) DEFAULT NULL,
  `email` varchar(100) DEFAULT NULL,
  `mat_khau` varchar(255) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `sdt` varchar(255) DEFAULT NULL,
  `vai_tro` enum('ADMIN','BAC_SI','BENH_NHAN','LE_TAN') NOT NULL,
  PRIMARY KEY (`id_nguoi_dung`),
  UNIQUE KEY `UKmajqh5g4djy2tp3p9dvr64brp` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `nguon_luc`
--

DROP TABLE IF EXISTS `nguon_luc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `nguon_luc` (
  `id_nguon_luc` int NOT NULL AUTO_INCREMENT,
  `loai` enum('PHONG','NHAN_LUC') NOT NULL,
  `id_phong` int DEFAULT NULL,
  `id_khoa` int DEFAULT NULL,
  `ten` varchar(255) NOT NULL,
  `hoat_dong` bit(1) NOT NULL DEFAULT b'1',
  `version` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id_nguon_luc`),
  UNIQUE KEY `uk_nguon_luc_phong` (`id_phong`),
  KEY `idx_nguon_luc_khoa` (`id_khoa`),
  CONSTRAINT `fk_nguon_luc_khoa` FOREIGN KEY (`id_khoa`) REFERENCES `khoa_bac_si` (`id_khoa`),
  CONSTRAINT `fk_nguon_luc_phong` FOREIGN KEY (`id_phong`) REFERENCES `phong_kham` (`id_phong_kham`),
  CONSTRAINT `ck_nguon_luc_loai` CHECK ((((`loai` = _utf8mb4'PHONG') and (`id_phong` is not null)) or ((`loai` = _utf8mb4'NHAN_LUC') and (`id_phong` is null))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `phan_bo_bac_si`
--

DROP TABLE IF EXISTS `phan_bo_bac_si`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `phan_bo_bac_si` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_bac_si` int NOT NULL,
  `ngay` date NOT NULL,
  `khung` time NOT NULL,
  `id_nguon_luc` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_phan_bo_bac_si_khung` (`id_bac_si`,`ngay`,`khung`),
  KEY `idx_phan_bo_nguon_luc` (`id_nguon_luc`,`ngay`,`khung`),
  CONSTRAINT `fk_phan_bo_bac_si` FOREIGN KEY (`id_bac_si`) REFERENCES `bac_si` (`id_bac_si`),
  CONSTRAINT `fk_phan_bo_nguon_luc` FOREIGN KEY (`id_nguon_luc`) REFERENCES `nguon_luc` (`id_nguon_luc`),
  CONSTRAINT `ck_phan_bo_khung` CHECK (((minute(`khung`) in (0,30)) and (second(`khung`) = 0)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `phien_ban_goi`
--

DROP TABLE IF EXISTS `phien_ban_goi`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `phien_ban_goi` (
  `id_phien_ban` int NOT NULL AUTO_INCREMENT,
  `id_dich_vu` int NOT NULL,
  `so_phien_ban` int NOT NULL,
  `gia` decimal(15,2) NOT NULL,
  `ngay_tao` datetime(6) DEFAULT NULL,
  `nguoi_tao` int DEFAULT NULL,
  PRIMARY KEY (`id_phien_ban`),
  UNIQUE KEY `uk_phien_ban_goi_so` (`id_dich_vu`,`so_phien_ban`),
  KEY `fk_phien_ban_goi_nguoi_tao` (`nguoi_tao`),
  CONSTRAINT `fk_phien_ban_goi_dich_vu` FOREIGN KEY (`id_dich_vu`) REFERENCES `dich_vu_kham` (`id_dich_vu`),
  CONSTRAINT `fk_phien_ban_goi_nguoi_tao` FOREIGN KEY (`nguoi_tao`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `ck_phien_ban_goi_gia` CHECK ((`gia` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `phieu_kham_benh`
--

DROP TABLE IF EXISTS `phieu_kham_benh`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `phieu_kham_benh` (
  `id_bac_si` int DEFAULT NULL,
  `id_benh_nhan` int DEFAULT NULL,
  `id_goi_kham` int DEFAULT NULL,
  `id_phieu_kham` int NOT NULL AUTO_INCREMENT,
  `phi_kham` decimal(15,2) DEFAULT NULL,
  `tong_chi_phi` decimal(15,2) DEFAULT NULL,
  `ngay_kham` datetime(6) DEFAULT NULL,
  `ma_phieu_kham` varchar(20) DEFAULT NULL,
  `chan_doan` text,
  `ghi_chu_bac_si` text,
  `ke_hoach_dieu_tri` text,
  `kham_lam_sang` text,
  `trieu_chung_chinh` text,
  `trang_thai` enum('CHO_KHAM','CHO_XET_NGHIEM','DANG_KHAM','HOAN_THANH','HUY') DEFAULT NULL,
  `id_dat_lich` int DEFAULT NULL,
  PRIMARY KEY (`id_phieu_kham`),
  UNIQUE KEY `UKr8ecixl44fyt0djdoio53hfcl` (`ma_phieu_kham`),
  UNIQUE KEY `uk_phieu_kham_benh_id_dat_lich` (`id_dat_lich`),
  KEY `FKk2ymo9b3sgnbanb2nrj6qth2u` (`id_bac_si`),
  KEY `FKni40c3gkr97kyx3a4xt3nw87t` (`id_goi_kham`),
  KEY `FK1iavcbqpa8kuhit8t7o0023m8` (`id_benh_nhan`),
  CONSTRAINT `FK1iavcbqpa8kuhit8t7o0023m8` FOREIGN KEY (`id_benh_nhan`) REFERENCES `benh_nhan` (`id_benh_nhan`),
  CONSTRAINT `fk_phieu_kham_benh_dat_lich` FOREIGN KEY (`id_dat_lich`) REFERENCES `dat_lich_kham` (`id_dat_lich`) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT `FKk2ymo9b3sgnbanb2nrj6qth2u` FOREIGN KEY (`id_bac_si`) REFERENCES `bac_si` (`id_bac_si`),
  CONSTRAINT `FKni40c3gkr97kyx3a4xt3nw87t` FOREIGN KEY (`id_goi_kham`) REFERENCES `dich_vu_kham` (`id_dich_vu`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `phong_chat`
--

DROP TABLE IF EXISTS `phong_chat`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `phong_chat` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_benh_nhan` int NOT NULL,
  `last_message` int DEFAULT NULL,
  `last_read_ad` int DEFAULT NULL,
  `last_read_patient` int DEFAULT NULL,
  `nguoi_phan_hoi` varchar(255) NOT NULL,
  `ten_phong` varchar(255) NOT NULL,
  `khoa_phong_le_tan` int GENERATED ALWAYS AS (if((`nguoi_phan_hoi` = _utf8mb4'LE_TAN'),`id_benh_nhan`,NULL)) VIRTUAL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_phong_chat_le_tan` (`khoa_phong_le_tan`),
  KEY `idx_phong_chat_benh_nhan` (`id_benh_nhan`),
  CONSTRAINT `FKpkbbatdsyl06s7boovb8jyuwf` FOREIGN KEY (`id_benh_nhan`) REFERENCES `nguoi_dung` (`id_nguoi_dung`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `phong_kham`
--

DROP TABLE IF EXISTS `phong_kham`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `phong_kham` (
  `id_khoa` int DEFAULT NULL,
  `id_phong_kham` int NOT NULL AUTO_INCREMENT,
  `so_phong` varchar(10) NOT NULL,
  `ten_phong_kham` varchar(255) NOT NULL,
  PRIMARY KEY (`id_phong_kham`),
  KEY `FKqbdp3tyjkwdj6ja5rvy7tpdg9` (`id_khoa`),
  CONSTRAINT `FKqbdp3tyjkwdj6ja5rvy7tpdg9` FOREIGN KEY (`id_khoa`) REFERENCES `khoa_bac_si` (`id_khoa`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `suat_goi_kham`
--

DROP TABLE IF EXISTS `suat_goi_kham`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `suat_goi_kham` (
  `id_suat` int NOT NULL AUTO_INCREMENT,
  `id_dich_vu` int NOT NULL,
  `ngay` date NOT NULL,
  `gio_den` time NOT NULL,
  `suc_chua` int NOT NULL,
  `trang_thai` enum('OPEN','CLOSED') NOT NULL,
  `version` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id_suat`),
  UNIQUE KEY `uk_suat_goi_kham` (`id_dich_vu`,`ngay`,`gio_den`),
  CONSTRAINT `fk_suat_goi_dich_vu` FOREIGN KEY (`id_dich_vu`) REFERENCES `dich_vu_kham` (`id_dich_vu`),
  CONSTRAINT `ck_suat_goi_gio` CHECK (((minute(`gio_den`) in (0,30)) and (second(`gio_den`) = 0))),
  CONSTRAINT `ck_suat_goi_suc_chua` CHECK ((`suc_chua` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `suc_chua_nguon_luc`
--

DROP TABLE IF EXISTS `suc_chua_nguon_luc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `suc_chua_nguon_luc` (
  `id_nguon_luc` int NOT NULL,
  `khung` time NOT NULL,
  `suc_chua` int NOT NULL,
  PRIMARY KEY (`id_nguon_luc`,`khung`),
  CONSTRAINT `fk_suc_chua_nguon_luc` FOREIGN KEY (`id_nguon_luc`) REFERENCES `nguon_luc` (`id_nguon_luc`),
  CONSTRAINT `ck_suc_chua_khong_am` CHECK ((`suc_chua` >= 0)),
  CONSTRAINT `ck_suc_chua_khung` CHECK (((minute(`khung`) in (0,30)) and (second(`khung`) = 0)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `thong_bao`
--

DROP TABLE IF EXISTS `thong_bao`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `thong_bao` (
  `id` int NOT NULL AUTO_INCREMENT,
  `is_admin_read` bit(1) DEFAULT NULL,
  `is_user_read` bit(1) DEFAULT NULL,
  `loai_id` int DEFAULT NULL,
  `nguoi_nhan` int DEFAULT NULL,
  `thoi_gian_tao` datetime(6) DEFAULT NULL,
  `anh` varchar(255) DEFAULT NULL,
  `noi_dung` varchar(255) DEFAULT NULL,
  `tieu_de` varchar(255) DEFAULT NULL,
  `loai_thong_bao` enum('DAT_LICH','HE_THONG') DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `thuoc`
--

DROP TABLE IF EXISTS `thuoc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `thuoc` (
  `id_thuoc` int NOT NULL AUTO_INCREMENT,
  `dang_bao_che` varchar(100) DEFAULT NULL,
  `ham_luong` varchar(100) DEFAULT NULL,
  `don_vi_tinh` varchar(255) DEFAULT NULL,
  `mo_ta` varchar(255) DEFAULT NULL,
  `ten_thuoc` varchar(255) NOT NULL,
  PRIMARY KEY (`id_thuoc`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `tien_trinh_buoc`
--

DROP TABLE IF EXISTS `tien_trinh_buoc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tien_trinh_buoc` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_phieu_kham` int NOT NULL,
  `id_buoc` int NOT NULL,
  `thu_tu` int NOT NULL,
  `loai` enum('TIEP_NHAN','SINH_HIEU','XET_NGHIEM','KHAM','KET_LUAN') NOT NULL,
  `ten` varchar(255) NOT NULL,
  `bat_buoc` bit(1) NOT NULL,
  `tien_quyet` varchar(500) DEFAULT NULL,
  `id_nguon_luc_phong` int NOT NULL,
  `id_nguon_luc_nhan_luc` int DEFAULT NULL,
  `trang_thai` enum('CHO','DANG_THUC_HIEN','HOAN_THANH','BO_QUA') NOT NULL,
  `nguoi_thuc_hien` int DEFAULT NULL,
  `bat_dau` datetime(6) DEFAULT NULL,
  `ket_thuc` datetime(6) DEFAULT NULL,
  `ly_do_bo_qua` varchar(500) DEFAULT NULL,
  `id_chi_dinh` int DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tien_trinh_buoc` (`id_phieu_kham`,`id_buoc`),
  UNIQUE KEY `uk_tien_trinh_chi_dinh` (`id_chi_dinh`),
  KEY `idx_tien_trinh_phong` (`id_nguon_luc_phong`,`trang_thai`),
  KEY `idx_tien_trinh_nhan_luc` (`id_nguon_luc_nhan_luc`,`trang_thai`),
  KEY `fk_tien_trinh_buoc` (`id_buoc`),
  KEY `fk_tien_trinh_nguoi` (`nguoi_thuc_hien`),
  CONSTRAINT `fk_tien_trinh_buoc` FOREIGN KEY (`id_buoc`) REFERENCES `buoc_goi` (`id_buoc`),
  CONSTRAINT `fk_tien_trinh_chi_dinh` FOREIGN KEY (`id_chi_dinh`) REFERENCES `chi_dinh_xet_nghiem` (`id_chi_dinh`),
  CONSTRAINT `fk_tien_trinh_nguoi` FOREIGN KEY (`nguoi_thuc_hien`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `fk_tien_trinh_nhan_luc` FOREIGN KEY (`id_nguon_luc_nhan_luc`) REFERENCES `nguon_luc` (`id_nguon_luc`),
  CONSTRAINT `fk_tien_trinh_phieu` FOREIGN KEY (`id_phieu_kham`) REFERENCES `phieu_kham_benh` (`id_phieu_kham`),
  CONSTRAINT `fk_tien_trinh_phong` FOREIGN KEY (`id_nguon_luc_phong`) REFERENCES `nguon_luc` (`id_nguon_luc`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `tin_nhan`
--

DROP TABLE IF EXISTS `tin_nhan`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tin_nhan` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_nguoi_gui` int DEFAULT NULL,
  `id_phong_chat` int NOT NULL,
  `thoi_gian_gui` datetime(6) DEFAULT NULL,
  `noi_dung` varchar(8000) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FK6qots5hs8qprp58ev9snwjfy9` (`id_phong_chat`),
  KEY `FK4shgo6bqs03m6ypc82hhs4uo0` (`id_nguoi_gui`),
  CONSTRAINT `FK4shgo6bqs03m6ypc82hhs4uo0` FOREIGN KEY (`id_nguoi_gui`) REFERENCES `nguoi_dung` (`id_nguoi_dung`),
  CONSTRAINT `FK6qots5hs8qprp58ev9snwjfy9` FOREIGN KEY (`id_phong_chat`) REFERENCES `phong_chat` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `tin_nhan_anh`
--

DROP TABLE IF EXISTS `tin_nhan_anh`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tin_nhan_anh` (
  `id` int NOT NULL AUTO_INCREMENT,
  `id_tin_nhan` int NOT NULL,
  `url` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKqtn16csjfkcmcamwxvhln5i8m` (`id_tin_nhan`),
  CONSTRAINT `FKqtn16csjfkcmcamwxvhln5i8m` FOREIGN KEY (`id_tin_nhan`) REFERENCES `tin_nhan` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-07  9:30:42
