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
-- Dumping data for table `anh_xet_nghiem`
--

LOCK TABLES `anh_xet_nghiem` WRITE;
/*!40000 ALTER TABLE `anh_xet_nghiem` DISABLE KEYS */;
/*!40000 ALTER TABLE `anh_xet_nghiem` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `bac_si`
--

LOCK TABLES `bac_si` WRITE;
/*!40000 ALTER TABLE `bac_si` DISABLE KEYS */;
INSERT INTO `bac_si` VALUES (1,1,1,3,NULL,1,_binary '',NULL,NULL,'Bác sĩ',NULL,'Phạm Hoàng Nam',NULL),(2,1,1,5,NULL,1,_binary '',NULL,NULL,'Bác sĩ',NULL,'Đinh Thị Mai Hương',NULL),(3,1,2,6,NULL,1,_binary '',NULL,NULL,'Bác sĩ',NULL,'Võ Anh Tuấn',NULL),(4,2,3,9,'1978-03-09',18,_binary '','0900000111',NULL,'Bác sĩ Chuyên khoa II',NULL,'Trần Văn Sơn','NAM'),(5,3,3,10,'1987-11-22',9,_binary '','0900000112',NULL,'Thạc sĩ, Bác sĩ',NULL,'Nguyễn Sỹ Quang Huy','NU'),(6,3,4,11,'1984-07-30',11,_binary '','0900000113',NULL,'Thạc sĩ, Bác sĩ',NULL,'Nguyễn Bảo Khánh','NAM'),(7,2,4,13,'1972-10-10',10,_binary '','0932326470',NULL,'BSCKII. Dương Quốc Bảo','120 Cầu Giấy, Phường Cấu Giấy, Hà Nội','Dương Quốc Bảo','NAM');
/*!40000 ALTER TABLE `bac_si` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `banner`
--

LOCK TABLES `banner` WRITE;
/*!40000 ALTER TABLE `banner` DISABLE KEYS */;
/*!40000 ALTER TABLE `banner` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `benh_nhan`
--

LOCK TABLES `benh_nhan` WRITE;
/*!40000 ALTER TABLE `benh_nhan` DISABLE KEYS */;
INSERT INTO `benh_nhan` VALUES (48.00,167.00,1,'2026-11-06','2026-10-15 01:39:33.159586','B+','PKLT-BN-0001',NULL,'7wE4/RVOUzjwcZK7SZLSY1/XHN8GhrWpJyx5fg==','zG/deA4cxeVc8/fopeaTTca426nGAgi1Ukx/lg1x9ubZUA==','Zbuq1jHN+RwdBHro7brhkE9VvahZ7ZpluIEl7hAXPXM352b5','atujoat/kFa5bHrZb25uwNC0l7zXuehajtA=',NULL,'NU'),(63.00,170.00,2,'2004-01-06','2026-11-08 18:29:55.448259','B','BN-0001',NULL,'7NV+ilBtYWmrdRJbc2UaWjwFEX4jRANnv13/Pw==','3wTPAyokckuojmkjp9Q9mrgoPjx+fkc6qDyfj2WewYH39gwvbG0v1OxaiJoNBmWMLKrn87bhGZI=','nFBUvklLwUiAC91tqOOoTbErSwD4MGqHEFyLotm9rww=','nm/RRupLcLehY+hRm155ej8/PG8A9pY/W3E=',NULL,'NAM'),(65.00,172.00,3,'2004-03-29','2026-11-15 17:26:55.133533','AB','BN1794738415132',NULL,'jaTzCSILXHI/6OSDC0oC34zaIWNP265W1FrrXA==','KW3Z2pfJ6PF1FHrl2vmoqMcd8oPoXvjXFsDZz2U83ffSosIX67KrSBqMqYUueZoR61cv','Ln5zuXgh6EPy/cl/fZEnC9d4X+QDG5JjO+Ak3acERtTmtrq54Xz2Tw==',NULL,NULL,'NAM');
/*!40000 ALTER TABLE `benh_nhan` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `blog`
--

LOCK TABLES `blog` WRITE;
/*!40000 ALTER TABLE `blog` DISABLE KEYS */;
/*!40000 ALTER TABLE `blog` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=24 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `buoc_goi`
--

LOCK TABLES `buoc_goi` WRITE;
/*!40000 ALTER TABLE `buoc_goi` DISABLE KEYS */;
INSERT INTO `buoc_goi` VALUES (1,2,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',5,NULL,NULL,0,10),(2,2,2,'XET_NGHIEM','Xét nghiệm đường huyết (Glucose)',_binary '',6,9,4,10,10),(3,2,3,'XET_NGHIEM','Xét nghiệm máu tổng quát (CBC)',_binary '',2,11,5,10,10),(4,2,4,'KHAM','Khám Nội tổng quát',_binary '',1,8,NULL,30,30),(5,1,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',5,NULL,NULL,0,10),(6,1,2,'XET_NGHIEM','Xét nghiệm máu tổng quát (CBC)',_binary '',2,11,5,10,10),(7,1,3,'KHAM','Khám tổng quát',_binary '',4,10,NULL,30,30),(8,3,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',5,NULL,NULL,0,10),(9,3,2,'XET_NGHIEM','Xét nghiệm đường huyết (Glucose)',_binary '',6,9,4,10,10),(10,3,3,'KHAM','Tư vấn dinh dưỡng',_binary '',3,9,NULL,30,30),(11,6,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',5,NULL,NULL,0,10),(12,6,2,'XET_NGHIEM','Xét nghiệm đường huyết (Glucose)',_binary '',6,9,4,10,10),(13,6,3,'XET_NGHIEM','Xét nghiệm Creatinin máu',_binary '',15,11,12,10,10),(14,6,4,'KHAM','Khám Nội',_binary '',12,8,NULL,30,30),(15,5,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',5,NULL,NULL,0,10),(16,5,2,'XET_NGHIEM','Xét nghiệm máu tổng quát (CBC)',_binary '',2,11,5,10,10),(17,5,3,'XET_NGHIEM','Xét nghiệm Creatinin máu',_binary '',15,11,12,10,10),(18,5,4,'KHAM','Khám Nội',_binary '',13,19,NULL,30,30),(19,4,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',5,NULL,NULL,0,10),(20,4,2,'XET_NGHIEM','Xét nghiệm đường huyết (Glucose)',_binary '',6,9,4,10,10),(21,4,3,'XET_NGHIEM','Xét nghiệm máu tổng quát (CBC)',_binary '',2,11,5,10,10),(22,4,4,'XET_NGHIEM','Xét nghiệm Creatinin máu',_binary '',15,11,12,10,10),(23,4,5,'KHAM','Khám tổng quát',_binary '',14,10,NULL,30,30);
/*!40000 ALTER TABLE `buoc_goi` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `buoc_goi_tien_quyet`
--

LOCK TABLES `buoc_goi_tien_quyet` WRITE;
/*!40000 ALTER TABLE `buoc_goi_tien_quyet` DISABLE KEYS */;
INSERT INTO `buoc_goi_tien_quyet` VALUES (2,1),(3,1),(4,2),(4,3),(6,5),(7,6),(9,8),(10,9),(12,11),(13,11),(14,12),(14,13),(16,15),(17,15),(18,16),(18,17),(20,19),(21,19),(22,19),(23,20),(23,21),(23,22);
/*!40000 ALTER TABLE `buoc_goi_tien_quyet` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `chat_session`
--

LOCK TABLES `chat_session` WRITE;
/*!40000 ALTER TABLE `chat_session` DISABLE KEYS */;
/*!40000 ALTER TABLE `chat_session` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=18 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `chi_dinh_xet_nghiem`
--

LOCK TABLES `chi_dinh_xet_nghiem` WRITE;
/*!40000 ALTER TABLE `chi_dinh_xet_nghiem` DISABLE KEYS */;
INSERT INTO `chi_dinh_xet_nghiem` VALUES (80000.00,1,2,1,4,1,'2026-10-31 01:44:57.006526','2026-10-31 02:44:57.006526','2026-10-31 01:44:56.383589','PKLT-MW','XN1793385896382','Phòng xét nghiệm khoa thử nghiệm (dữ liệu thử) - PKLT-XN01','HOAN_THANH'),(100000.00,1,1,2,2,2,'2026-10-31 03:08:30.967594','2026-10-31 03:08:30.967062','2026-10-31 03:08:30.967594',NULL,'XN1793390910964','Phòng khám Nội tổng quát (dữ liệu thử) - PKLT-A01','HOAN_THANH'),(80000.00,1,NULL,3,4,3,'2026-10-31 13:32:25.912497',NULL,'2026-10-31 13:32:25.912497','cần thêm xét nghiệm để biết thêm thông tin ','XN1793428345911','Phòng xét nghiệm khoa thử nghiệm (dữ liệu thử) - PKLT-XN01','CHO_THUC_HIEN'),(80000.00,1,NULL,4,4,14,'2026-11-07 16:53:29.185110',NULL,'2026-11-07 16:53:29.185110','Ung ','XN1794045209185','Phòng xét nghiệm khoa thử nghiệm (dữ liệu thử) - PKLT-XN01','CHO_THUC_HIEN'),(0.00,NULL,6,5,5,15,'2026-11-09 02:38:53.623414','2026-11-09 03:38:53.623414','2026-11-09 02:30:57.334280',NULL,'XN1794166257333','Phòng Xét nghiệm - 204A','HOAN_THANH'),(0.00,NULL,1,6,4,15,'2026-11-09 02:55:51.256188','2026-11-09 03:55:51.256188','2026-11-09 02:30:57.341119',NULL,'XN1794166257340','Phòng xét nghiệm đường huyết - PKLT-XN01','HOAN_THANH'),(300000.00,4,4,7,2,16,'2026-11-11 21:05:41.156495','2026-11-11 21:05:41.156496','2026-11-11 21:05:41.156495',NULL,'XN1794405941152','Phòng khám Nội tổng quát - 101A','HOAN_THANH'),(0.00,NULL,1,8,4,20,'2026-11-22 04:17:46.677802','2026-11-22 05:17:46.677802','2026-11-22 04:09:08.217120',NULL,'XND20-2','Phòng xét nghiệm đường huyết - XN01','HOAN_THANH'),(0.00,NULL,7,9,5,20,'2026-11-22 04:13:44.034887','2026-11-22 05:13:44.034887','2026-11-22 04:09:08.224138',NULL,'XND20-3','Phòng xét nghiệm huyết học - 204A','HOAN_THANH'),(0.00,NULL,NULL,10,2,21,'2026-11-22 04:21:56.336736','2026-11-22 04:21:56.336139','2026-11-22 04:21:56.336736',NULL,'XN1795296116336',NULL,'HOAN_THANH'),(80000.00,NULL,1,11,4,21,'2026-11-22 04:35:34.195465','2026-11-22 05:35:34.195465','2026-11-22 04:21:56.342636',NULL,'XN1795296116339','Phòng xét nghiệm đường huyết - XN01','CHO_KET_QUA'),(0.00,NULL,NULL,12,2,22,'2026-11-22 08:57:11.889179','2026-11-22 08:57:11.888074','2026-11-22 08:57:11.889179',NULL,'XN1795312631888',NULL,'HOAN_THANH'),(150000.00,NULL,NULL,13,5,22,'2026-11-22 08:57:11.896717',NULL,'2026-11-22 08:57:11.896717',NULL,'XN1795312631893','Phòng xét nghiệm huyết học - 204A','CHO_THUC_HIEN'),(0.00,NULL,1,14,4,23,'2026-11-22 10:53:44.607270','2026-11-22 11:53:44.607270','2026-11-22 10:13:13.309916',NULL,'XND23-2','Phòng xét nghiệm đường huyết - XN01','HOAN_THANH'),(0.00,NULL,NULL,15,5,23,'2026-11-22 10:13:13.316332',NULL,'2026-11-22 10:13:13.316332',NULL,'XND23-3','Phòng xét nghiệm huyết học - 204A','CHO_THUC_HIEN'),(0.00,NULL,1,16,4,24,'2026-11-22 10:54:43.969184','2026-11-22 11:54:43.969184','2026-11-22 10:53:00.509852',NULL,'XND24-2','Phòng xét nghiệm đường huyết - XN01','CHO_KET_QUA'),(0.00,NULL,NULL,17,5,24,'2026-11-22 10:53:00.517130',NULL,'2026-11-22 10:53:00.517130',NULL,'XND24-3','Phòng xét nghiệm huyết học - 204A','CHO_THUC_HIEN');
/*!40000 ALTER TABLE `chi_dinh_xet_nghiem` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `chi_so_do`
--

LOCK TABLES `chi_so_do` WRITE;
/*!40000 ALTER TABLE `chi_so_do` DISABLE KEYS */;
INSERT INTO `chi_so_do` VALUES (1,'mmol/L','3.9-6.4','Đo quang (phương pháp enzyme)','Glucose máu (đường huyết lúc đói)'),(2,'T/L','3.6-5.4','Đếm tế bào tự động','Hồng cầu (RBC)'),(3,'G/L','4.0-10.0','Đếm tế bào tự động','Bạch cầu (WBC)'),(4,'G/L','150-400','Đếm tế bào tự động','Tiểu cầu (PLT)'),(5,'g/L','120-170','Quang phổ hấp thụ','Huyết sắc tố (Hb)'),(6,'%','36-50','Tính toán tự động','Hematocrit (Hct)'),(7,'µmol/L','53-106','Đo quang (phương pháp Jaffe)','Creatinin máu');
/*!40000 ALTER TABLE `chi_so_do` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `chi_tiet_chi_so_dich_vu`
--

LOCK TABLES `chi_tiet_chi_so_dich_vu` WRITE;
/*!40000 ALTER TABLE `chi_tiet_chi_so_dich_vu` DISABLE KEYS */;
INSERT INTO `chi_tiet_chi_so_dich_vu` VALUES (1,1,4),(2,2,5),(3,3,5),(4,4,5),(5,5,5),(6,6,5),(7,7,12);
/*!40000 ALTER TABLE `chi_tiet_chi_so_dich_vu` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `chi_tiet_dich_vu`
--

LOCK TABLES `chi_tiet_dich_vu` WRITE;
/*!40000 ALTER TABLE `chi_tiet_dich_vu` DISABLE KEYS */;
INSERT INTO `chi_tiet_dich_vu` VALUES (1,6,5),(2,6,4);
/*!40000 ALTER TABLE `chi_tiet_dich_vu` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `chi_tiet_don_thuoc`
--

LOCK TABLES `chi_tiet_don_thuoc` WRITE;
/*!40000 ALTER TABLE `chi_tiet_don_thuoc` DISABLE KEYS */;
INSERT INTO `chi_tiet_don_thuoc` VALUES (1,3,39,1,''),(2,3,16,1,'');
/*!40000 ALTER TABLE `chi_tiet_don_thuoc` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=20 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `chi_tiet_hoa_don`
--

LOCK TABLES `chi_tiet_hoa_don` WRITE;
/*!40000 ALTER TABLE `chi_tiet_hoa_don` DISABLE KEYS */;
INSERT INTO `chi_tiet_hoa_don` VALUES (1,3,1,120000.00,120000.00,'Dịch vụ khám theo khoa (dữ liệu thử)','TIEN_MAT','DA_THANH_TOAN'),(2,4,1,80000.00,0.00,'Xét nghiệm đường huyết (dữ liệu thử)','TIEN_MAT','CHUA_THANH_TOAN'),(3,2,2,100000.00,100000.00,'Phí khám bệnh','TIEN_MAT','DA_THANH_TOAN'),(4,3,3,120000.00,120000.00,'Dịch vụ khám theo khoa (dữ liệu thử)','TIEN_MAT','DA_THANH_TOAN'),(5,4,3,80000.00,80000.00,'Xét nghiệm đường huyết (dữ liệu thử)','TIEN_MAT','DA_THANH_TOAN'),(6,1,4,150000.00,150000.00,'Gói khám sức khỏe tổng quát (dữ liệu thử)','TIEN_MAT','DA_THANH_TOAN'),(7,3,13,120000.00,120000.00,'Dịch vụ khám theo khoa (dữ liệu thử)','TIEN_MAT','DA_THANH_TOAN'),(8,3,14,120000.00,120000.00,'Dịch vụ khám theo khoa (dữ liệu thử)','TIEN_MAT','DA_THANH_TOAN'),(9,4,14,80000.00,80000.00,'Xét nghiệm đường huyết (dữ liệu thử)','TIEN_MAT','DA_THANH_TOAN'),(10,6,15,450000.00,450000.00,'Gói khám sức khỏe cơ bản','TIEN_MAT','DA_THANH_TOAN'),(11,2,16,300000.00,300000.00,'Phí khám bệnh','TIEN_MAT','DA_THANH_TOAN'),(12,8,17,200000.00,200000.00,'Khám tư vấn dinh dưỡng','TIEN_MAT','DA_THANH_TOAN'),(13,15,18,550000.00,550000.00,'Khám sức khỏe tổng quát','TIEN_MAT','DA_THANH_TOAN'),(14,14,19,430000.00,430000.00,'Theo dõi chức năng thận và máu','TIEN_MAT','DA_THANH_TOAN'),(15,6,20,450000.00,450000.00,'Gói khám: Gói khám sức khỏe cơ bản','TIEN_MAT','DA_THANH_TOAN'),(16,4,21,80000.00,80000.00,'Xét nghiệm đường huyết (Glucose)','TIEN_MAT','DA_THANH_TOAN'),(17,5,22,150000.00,150000.00,'Xét nghiệm máu tổng quát (CBC)','TIEN_MAT','DA_THANH_TOAN'),(18,6,23,450000.00,450000.00,'Gói khám: Gói khám sức khỏe cơ bản','TIEN_MAT','DA_THANH_TOAN'),(19,6,24,450000.00,450000.00,'Gói khám: Gói khám sức khỏe cơ bản','TIEN_MAT','DA_THANH_TOAN');
/*!40000 ALTER TABLE `chi_tiet_hoa_don` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `chi_tiet_ket_qua`
--

LOCK TABLES `chi_tiet_ket_qua` WRITE;
/*!40000 ALTER TABLE `chi_tiet_ket_qua` DISABLE KEYS */;
INSERT INTO `chi_tiet_ket_qua` VALUES (1,1,1,'mmol/L','5.2','3.9-6.4','PKLT-MW Glucose (dữ liệu thử)','TRUNG_BINH'),(2,2,2,'T/L','4','3.6-5.4','Hồng cầu (RBC)','TRUNG_BINH'),(3,3,2,'G/L','6.2','4.0-10.0','Bạch cầu (WBC)','TRUNG_BINH'),(4,4,2,'G/L','260','150-400','Tiểu cầu (PLT)','TRUNG_BINH'),(5,5,2,'g/L','120','120-170','Huyết sắc tố (Hb)','TRUNG_BINH'),(6,6,2,'%','50','36-50','Hematocrit (Hct)','TRUNG_BINH'),(7,1,3,'mmol/L','6','3.9-6.4','PKLT-MW Glucose (dữ liệu thử)','TRUNG_BINH'),(8,2,4,'T/L','10','3.6-5.4','Hồng cầu (RBC)','CAO'),(9,3,4,'G/L','10','4.0-10.0','Bạch cầu (WBC)','TRUNG_BINH'),(10,4,4,'G/L','160','150-400','Tiểu cầu (PLT)','TRUNG_BINH'),(11,5,4,'g/L','170','120-170','Huyết sắc tố (Hb)','TRUNG_BINH'),(12,6,4,'%','55','36-50','Hematocrit (Hct)','CAO'),(13,1,5,'mmol/L','6','3.9-6.4','Glucose máu (đường huyết lúc đói)','TRUNG_BINH'),(14,1,6,'mmol/L',NULL,'3.9-6.4','Glucose máu (đường huyết lúc đói)','CHUA_XAC_DINH'),(15,1,7,'mmol/L','6','3.9-6.4','Glucose máu (đường huyết lúc đói)','TRUNG_BINH'),(16,1,8,'mmol/L',NULL,'3.9-6.4','Glucose máu (đường huyết lúc đói)','CHUA_XAC_DINH');
/*!40000 ALTER TABLE `chi_tiet_ket_qua` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `danh_gia`
--

LOCK TABLES `danh_gia` WRITE;
/*!40000 ALTER TABLE `danh_gia` DISABLE KEYS */;
/*!40000 ALTER TABLE `danh_gia` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=30 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `dat_lich_kham`
--

LOCK TABLES `dat_lich_kham` WRITE;
/*!40000 ALTER TABLE `dat_lich_kham` DISABLE KEYS */;
INSERT INTO `dat_lich_kham` VALUES ('07:00:00.000000',1,1,1,NULL,'2026-10-20',NULL,100000.00,'2026-10-19 22:10:15.615096','benhnhan@pk-local.test','','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('09:00:00.000000',NULL,1,2,1,'2026-10-23',NULL,150000.00,'2026-10-21 22:22:19.069817','benhnhan@pk-local.test','PKLT nghiem thu S2 - du lieu thu','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('08:00:00.000000',1,1,3,NULL,'2026-10-26',NULL,100000.00,'2026-10-25 19:46:54.315448','benhnhan@pk-local.test','Hoàng Sơn','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('13:30:00.000000',NULL,1,4,4,'2026-11-01',NULL,80000.00,'2026-10-31 13:39:34.955314','benhnhan@pk-local.test','Bị tiêu chảy','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('08:30:00.000000',1,1,5,NULL,'2026-11-01',NULL,100000.00,'2026-10-31 13:57:07.535848','benhnhan@pk-local.test','fhrdrfrhdftr','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('15:00:00.000000',5,2,6,NULL,'2026-11-10',NULL,240000.00,'2026-11-08 19:30:44.828649','hwangseonit@gmail.com','Bị đau đầu ù tai','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('15:30:00.000000',5,2,7,NULL,'2026-11-10',NULL,240000.00,'2026-11-08 22:30:49.657212','hwangseonit@gmail.com','đau bụng','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('14:30:00.000000',4,2,8,NULL,'2026-11-10',NULL,300000.00,'2026-11-09 02:27:02.366879','hwangseonit@gmail.com','Bị đau đầu','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('13:00:00.000000',4,2,9,NULL,'2026-11-10',NULL,300000.00,'2026-11-09 03:11:55.802886','hwangseonit@gmail.com','ưegergerg','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('12:30:00.000000',4,2,10,NULL,'2026-11-10',NULL,300000.00,'2026-11-09 03:27:22.715879','hwangseonit@gmail.com','jiji','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('12:00:00.000000',5,2,11,NULL,'2026-11-10',NULL,240000.00,'2026-11-09 03:40:34.551797','hwangseonit@gmail.com','ịnninnji','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('11:00:00.000000',1,2,12,NULL,'2026-11-10',NULL,100000.00,'2026-11-09 21:44:06.964919','hwangseonit@gmail.com','Mình bị đau đầu lắm','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('14:30:00.000000',4,2,13,NULL,'2026-11-11',NULL,300000.00,'2026-11-10 03:32:44.165562','hwangseonit@gmail.com','Oke','HOAN_THANH',NULL,NULL,NULL,NULL,NULL),('11:00:00.000000',1,2,14,NULL,'2026-11-12',NULL,100000.00,'2026-11-11 03:12:48.174414','hwangseonit@gmail.com','Đau','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('15:00:00.000000',4,2,15,NULL,'2026-11-12',NULL,300000.00,'2026-11-11 03:13:28.779531','hwangseonit@gmail.com','','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('09:30:00.000000',NULL,2,16,6,'2026-11-12',NULL,450000.00,'2026-11-11 21:03:47.212707','hwangseonit@gmail.com',NULL,'DA_XAC_NHAN',NULL,2,NULL,NULL,NULL),('11:00:00.000000',NULL,2,17,8,'2026-11-14',NULL,200000.00,'2026-11-14 16:40:35.218868','hwangseonit@gmail.com','Mình cần khám về dinh dưỡng','HOAN_THANH',NULL,NULL,NULL,NULL,NULL),('09:00:00.000000',NULL,2,18,10,'2026-11-16',NULL,270000.00,'2026-11-15 16:23:04.325812','hwangseonit@gmail.com','Tôi cần khám ','DA_XAC_NHAN',NULL,3,NULL,NULL,NULL),('13:00:00.000000',NULL,2,19,4,'2026-11-19',NULL,80000.00,'2026-11-18 01:41:09.401419','hwangseonit@gmail.com','Minh can xet nghiem','HUY',NULL,NULL,NULL,12,'2026-11-18 19:44:53.403560'),('10:00:00.000000',3,2,20,NULL,'2026-11-23',NULL,100000.00,'2026-11-22 03:26:26.582315','hwangseonit@gmail.com','đau lưng','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('09:30:00.000000',NULL,3,21,14,'2026-11-23',NULL,430000.00,'2026-11-22 03:35:02.417643','hwangseonit@gmail.com','kokk','HUY',NULL,5,NULL,12,'2026-11-22 03:35:15.248472'),('09:30:00.000000',NULL,2,22,9,'2026-11-23',NULL,350000.00,'2026-11-22 03:38:39.729503','hwangseonit@gmail.com','fggfg','DA_XAC_NHAN',NULL,1,NULL,NULL,NULL),('11:00:00.000000',NULL,2,23,13,'2026-11-23',NULL,360000.00,'2026-11-22 03:39:23.446209','hwangseonit@gmail.com','dsdadad','DA_XAC_NHAN',NULL,6,NULL,NULL,NULL),('10:00:00.000000',NULL,3,24,8,'2026-11-23',NULL,200000.00,'2026-11-22 03:42:40.635782','hwangseonit@gmail.com','kokok','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('07:00:00.000000',NULL,2,25,9,'2026-11-23',NULL,350000.00,'2026-11-22 03:59:42.023122','hwangseonit@gmail.com','kokok','DA_XAC_NHAN',NULL,1,NULL,NULL,NULL),('11:00:00.000000',NULL,2,26,12,'2026-11-24',NULL,80000.00,'2026-11-22 08:55:41.629408','hwangseonit@gmail.com','egbsiuvsbdibusd','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('15:30:00.000000',NULL,2,27,4,'2026-11-23',NULL,80000.00,'2026-11-22 09:23:56.926423','hwangseonit@gmail.com','Minh can xet nghiem duong huyet','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('11:00:00.000000',NULL,2,28,12,'2026-11-25',NULL,80000.00,'2026-11-22 10:12:12.471143','hwangseonit@gmail.com','','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL),('07:00:00.000000',NULL,2,29,12,'2026-11-25',NULL,80000.00,'2026-11-22 10:51:57.097492','hwangseonit@gmail.com','ahefiafs','DA_XAC_NHAN',NULL,NULL,NULL,NULL,NULL);
/*!40000 ALTER TABLE `dat_lich_kham` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `dich_vu_kham`
--

LOCK TABLES `dich_vu_kham` WRITE;
/*!40000 ALTER TABLE `dich_vu_kham` DISABLE KEYS */;
INSERT INTO `dich_vu_kham` VALUES (150000.00,1,NULL,_binary '\0','PKLT-DV-01','Gói khám chưa mở đăng ký. Danh mục dịch vụ đi kèm sẽ được công bố khi gói sẵn sàng.','Gói khám sức khỏe tổng quát','DICH_VU',NULL,NULL,0),(0.00,2,NULL,_binary '\0','KB001','Mục phí nội bộ cho lượt khám theo bác sĩ; phí lấy theo bằng cấp của bác sĩ.','Phí khám bệnh','KHAC',NULL,NULL,0),(120000.00,3,2,_binary '','PKLT-MW-DV01','Bác sĩ Khoa Khám bệnh khám ban đầu, đánh giá triệu chứng, chỉ định xét nghiệm khi cần hoặc hướng dẫn bạn khám chuyên khoa phù hợp.','Khám bệnh ban đầu','DICH_VU',_binary '',NULL,3),(80000.00,4,3,_binary '','PKLT-MW-XN01','Định lượng glucose trong máu. Xét nghiệm được thực hiện theo chỉ định của bác sĩ.','Xét nghiệm đường huyết (Glucose)','XET_NGHIEM',_binary '',NULL,1),(150000.00,5,6,_binary '','XN_MAU_TQ','Công thức máu gồm 5 chỉ số: hồng cầu (RBC), bạch cầu (WBC), tiểu cầu (PLT), huyết sắc tố (Hb), hematocrit (Hct)','Xét nghiệm máu tổng quát (CBC)','XET_NGHIEM',_binary '',NULL,1),(450000.00,6,5,_binary '','GOI_KSK_CB','Gồm một lượt khám Nội tổng quát, xét nghiệm máu tổng quát (CBC) và xét nghiệm đường huyết (Glucose).','Gói khám sức khỏe cơ bản','DICH_VU',_binary '',2,4),(200000.00,8,1,_binary '','KHAM_DINH_DUONG','Buổi khám tư vấn với bác sĩ về chế độ ăn uống và lối sống phù hợp với tình trạng sức khỏe của từng người bệnh.','Khám tư vấn dinh dưỡng','DICH_VU',_binary '',NULL,1),(350000.00,9,4,_binary '','GOI_KHAM_NHANH','Gồm xét nghiệm máu tổng quát (CBC) và một lượt khám tổng quát với bác sĩ.','Khám sức khỏe nhanh','DICH_VU',_binary '',1,4),(270000.00,10,NULL,_binary '','GOI_TU_VAN_DINH_DUONG','Buổi khám tư vấn với bác sĩ về chế độ ăn uống và lối sống phù hợp với tình trạng sức khỏe của từng người bệnh, kèm xét nghiệm đường huyết (Glucose).','Tư vấn dinh dưỡng','DICH_VU',_binary '',3,4),(80000.00,12,10,_binary '','XN_CREATININ','Định lượng creatinin trong máu; kết quả giúp đánh giá chức năng thận và được bác sĩ diễn giải cùng các thông tin khác.','Xét nghiệm Creatinin máu','XET_NGHIEM',_binary '',NULL,1),(360000.00,13,7,_binary '','GOI_TIEU_DUONG','Gồm xét nghiệm đường huyết (Glucose), xét nghiệm Creatinin máu và một lượt khám Nội với bác sĩ. Bác sĩ đánh giá kết quả và chỉ định thêm xét nghiệm nếu cần.','Tầm soát đái tháo đường','DICH_VU',_binary '',6,2),(430000.00,14,8,_binary '','GOI_THAN_HUYET_HOC','Gồm xét nghiệm máu tổng quát (CBC), xét nghiệm Creatinin máu và một lượt khám Nội với bác sĩ.','Theo dõi chức năng thận và máu','DICH_VU',_binary '',5,2),(550000.00,15,9,_binary '','GOI_KSK_TQ','Gồm xét nghiệm đường huyết (Glucose), xét nghiệm máu tổng quát (CBC), xét nghiệm Creatinin máu và một lượt khám tổng quát với bác sĩ.','Khám sức khỏe tổng quát','DICH_VU',_binary '',4,2);
/*!40000 ALTER TABLE `dich_vu_kham` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `dieu_chinh_nguon_luc`
--

LOCK TABLES `dieu_chinh_nguon_luc` WRITE;
/*!40000 ALTER TABLE `dieu_chinh_nguon_luc` DISABLE KEYS */;
/*!40000 ALTER TABLE `dieu_chinh_nguon_luc` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `don_thuoc`
--

LOCK TABLES `don_thuoc` WRITE;
/*!40000 ALTER TABLE `don_thuoc` DISABLE KEYS */;
INSERT INTO `don_thuoc` VALUES (1,3,'2026-10-31 13:32:34.075630','DT1793428354','PKLT Bac si 01',NULL),(2,19,'2026-11-22 03:30:58.368032','DT1795293058','Trần Văn Sơn',NULL),(3,21,'2026-11-22 08:46:07.283933','DT1795311967','Phạm Hoàng Nam',NULL);
/*!40000 ALTER TABLE `don_thuoc` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `giu_cho`
--

LOCK TABLES `giu_cho` WRITE;
/*!40000 ALTER TABLE `giu_cho` DISABLE KEYS */;
/*!40000 ALTER TABLE `giu_cho` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=25 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `hoa_don_thanh_toan`
--

LOCK TABLES `hoa_don_thanh_toan` WRITE;
/*!40000 ALTER TABLE `hoa_don_thanh_toan` DISABLE KEYS */;
INSERT INTO `hoa_don_thanh_toan` VALUES (1,1,1,NULL,120000.00,200000.00,'2026-10-31 01:44:53.816499',NULL,'HD1793385893',NULL,'TIEN_MAT','THANH_TOAN_MOT_PHAN'),(1,2,2,NULL,100000.00,100000.00,'2026-10-31 03:08:30.874570',NULL,'HD1793390910',NULL,'TIEN_MAT','DA_THANH_TOAN'),(1,3,3,NULL,200000.00,200000.00,'2026-10-31 03:08:33.064236',NULL,'HD1793390913',NULL,'TIEN_MAT','DA_THANH_TOAN'),(1,4,4,NULL,150000.00,150000.00,'2026-11-05 01:33:05.737213',NULL,'HD1793817185',NULL,'TIEN_MAT','DA_THANH_TOAN'),(1,13,13,NULL,120000.00,120000.00,'2026-11-07 16:31:51.858465',NULL,'HD1794043911',NULL,'TIEN_MAT','DA_THANH_TOAN'),(1,14,14,NULL,200000.00,200000.00,'2026-11-07 16:46:47.700418',NULL,'HD1794044807',NULL,'TIEN_MAT','DA_THANH_TOAN'),(2,15,15,NULL,450000.00,450000.00,'2026-11-09 02:30:57.317403',NULL,'HD1794166257',NULL,'TIEN_MAT','DA_THANH_TOAN'),(2,16,16,8,300000.00,300000.00,'2026-11-11 21:05:41.135290',NULL,'HDL13',NULL,'TIEN_MAT','DA_THANH_TOAN'),(2,17,17,8,200000.00,200000.00,'2026-11-14 19:08:53.961911',NULL,'HDL17',NULL,'TIEN_MAT','DA_THANH_TOAN'),(2,18,18,NULL,550000.00,550000.00,'2026-11-18 21:12:58.829174',NULL,'HD1795011178',NULL,'TIEN_MAT','DA_THANH_TOAN'),(2,19,19,NULL,430000.00,430000.00,'2026-11-22 03:27:38.055624',NULL,'HD1795292858',NULL,'TIEN_MAT','DA_THANH_TOAN'),(2,20,20,8,450000.00,450000.00,'2026-11-22 04:09:08.115389',NULL,'HDD20',NULL,'TIEN_MAT','DA_THANH_TOAN'),(2,21,21,NULL,80000.00,80000.00,'2026-11-22 04:21:56.325766',NULL,'HD1795296116',NULL,'TIEN_MAT','DA_THANH_TOAN'),(3,22,22,NULL,150000.00,150000.00,'2026-11-22 08:57:11.867999',NULL,'HD1795312631',NULL,'TIEN_MAT','DA_THANH_TOAN'),(3,23,23,8,450000.00,450000.00,'2026-11-22 10:13:13.283603',NULL,'HDD23',NULL,'TIEN_MAT','DA_THANH_TOAN'),(3,24,24,8,450000.00,450000.00,'2026-11-22 10:53:00.491275',NULL,'HDD24',NULL,'TIEN_MAT','DA_THANH_TOAN');
/*!40000 ALTER TABLE `hoa_don_thanh_toan` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `ket_qua_xet_nghiem`
--

LOCK TABLES `ket_qua_xet_nghiem` WRITE;
/*!40000 ALTER TABLE `ket_qua_xet_nghiem` DISABLE KEYS */;
INSERT INTO `ket_qua_xet_nghiem` VALUES (1,1,'2026-10-31 03:08:28.417227',NULL,'','','PKLT-MW','','HOAN_THANH'),(5,2,'2026-11-09 02:53:34.379720',NULL,'',NULL,'Không cần ','Mọi thứ đều bình thường ','HOAN_THANH'),(6,3,'2026-11-09 02:55:53.678296',NULL,'rthrhrh',NULL,'etrherthet','srgerherh','HOAN_THANH'),(9,4,'2026-11-22 04:13:50.118427',NULL,'Bình thường ','Cần chú ý ','Bình thường','Bình thường ','HOAN_THANH'),(8,5,'2026-11-22 04:17:50.660251',NULL,'fdgdfg','dfgdfgf','hbdfhdf','fdfd','HOAN_THANH'),(11,6,'2026-11-22 04:35:39.873211',NULL,NULL,NULL,NULL,NULL,'HOAN_THANH'),(14,7,'2026-11-22 10:53:48.871763',NULL,'sdvdsvd','sdvsdvds','sdvsvsdv','ssds','HOAN_THANH'),(16,8,'2026-11-22 10:54:45.627231',NULL,NULL,NULL,NULL,NULL,'HOAN_THANH');
/*!40000 ALTER TABLE `ket_qua_xet_nghiem` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `khoa_bac_si`
--

LOCK TABLES `khoa_bac_si` WRITE;
/*!40000 ALTER TABLE `khoa_bac_si` DISABLE KEYS */;
INSERT INTO `khoa_bac_si` VALUES (1,_binary '','0900000000','Tiếp nhận, hướng dẫn và khám ban đầu. Bác sĩ chỉ định xét nghiệm hoặc hướng dẫn khám chuyên khoa khi cần.','Khoa Khám bệnh'),(2,_binary '','0900000009','Khám tổng quát, đánh giá triệu chứng và hướng dẫn người bệnh theo dõi hoặc khám chuyên khoa khi cần.','Khoa Khám tổng quát'),(3,_binary '','02873001001','Khám và điều trị các bệnh lý nội khoa như tiểu đường, tăng huyết áp, bệnh gan, bệnh thận, bệnh tiêu hóa','Khoa Nội tổng quát'),(4,_binary '','02873001002','Thực hiện các xét nghiệm máu, sinh hóa, vi sinh, huyết học, miễn dịch, hormone','Khoa Xét nghiệm');
/*!40000 ALTER TABLE `khoa_bac_si` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=66 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `lich_lam_viec_bac_si`
--

LOCK TABLES `lich_lam_viec_bac_si` WRITE;
/*!40000 ALTER TABLE `lich_lam_viec_bac_si` DISABLE KEYS */;
INSERT INTO `lich_lam_viec_bac_si` VALUES (1,1,1,'07:00:00.000000','11:30:00.000000','SANG','MONDAY'),(2,1,1,'07:00:00.000000','11:30:00.000000','SANG','TUESDAY'),(3,1,1,'07:00:00.000000','11:30:00.000000','SANG','WEDNESDAY'),(4,1,1,'07:00:00.000000','11:30:00.000000','SANG','THURSDAY'),(5,1,1,'07:00:00.000000','11:30:00.000000','SANG','FRIDAY'),(6,1,1,'07:00:00.000000','11:30:00.000000','SANG','SATURDAY'),(7,1,1,'07:00:00.000000','11:30:00.000000','SANG','SUNDAY'),(8,4,3,'12:00:00.000000','17:00:00.000000','CHIEU','MONDAY'),(9,4,3,'12:00:00.000000','17:00:00.000000','CHIEU','TUESDAY'),(10,4,3,'12:00:00.000000','17:00:00.000000','CHIEU','WEDNESDAY'),(11,4,3,'12:00:00.000000','17:00:00.000000','CHIEU','THURSDAY'),(12,4,3,'12:00:00.000000','17:00:00.000000','CHIEU','FRIDAY'),(13,4,3,'12:00:00.000000','17:00:00.000000','CHIEU','SATURDAY'),(14,5,3,'12:00:00.000000','17:00:00.000000','CHIEU','TUESDAY'),(15,5,3,'12:00:00.000000','17:00:00.000000','CHIEU','WEDNESDAY'),(16,5,3,'12:00:00.000000','17:00:00.000000','CHIEU','THURSDAY'),(17,5,3,'12:00:00.000000','17:00:00.000000','CHIEU','FRIDAY'),(18,5,3,'12:00:00.000000','17:00:00.000000','CHIEU','SATURDAY'),(19,5,3,'12:00:00.000000','17:00:00.000000','CHIEU','SUNDAY'),(20,2,1,'13:30:00.000000','17:00:00.000000','CHIEU','FRIDAY'),(21,2,1,'08:00:00.000000','11:30:00.000000','SANG','FRIDAY'),(22,2,1,'13:30:00.000000','17:00:00.000000','CHIEU','MONDAY'),(23,2,1,'08:00:00.000000','11:30:00.000000','SANG','MONDAY'),(24,2,1,'13:30:00.000000','17:00:00.000000','CHIEU','SATURDAY'),(25,2,1,'08:00:00.000000','11:30:00.000000','SANG','SATURDAY'),(26,2,1,'13:30:00.000000','17:00:00.000000','CHIEU','THURSDAY'),(27,2,1,'08:00:00.000000','11:30:00.000000','SANG','THURSDAY'),(28,2,1,'13:30:00.000000','17:00:00.000000','CHIEU','TUESDAY'),(29,2,1,'08:00:00.000000','11:30:00.000000','SANG','TUESDAY'),(30,2,1,'13:30:00.000000','17:00:00.000000','CHIEU','WEDNESDAY'),(31,2,1,'08:00:00.000000','11:30:00.000000','SANG','WEDNESDAY'),(32,3,2,'13:30:00.000000','17:00:00.000000','CHIEU','FRIDAY'),(33,3,2,'08:00:00.000000','11:30:00.000000','SANG','FRIDAY'),(34,3,2,'13:30:00.000000','17:00:00.000000','CHIEU','MONDAY'),(35,3,2,'08:00:00.000000','11:30:00.000000','SANG','MONDAY'),(36,3,2,'13:30:00.000000','17:00:00.000000','CHIEU','SATURDAY'),(37,3,2,'08:00:00.000000','11:30:00.000000','SANG','SATURDAY'),(38,3,2,'13:30:00.000000','17:00:00.000000','CHIEU','THURSDAY'),(39,3,2,'08:00:00.000000','11:30:00.000000','SANG','THURSDAY'),(40,3,2,'13:30:00.000000','17:00:00.000000','CHIEU','TUESDAY'),(41,3,2,'08:00:00.000000','11:30:00.000000','SANG','TUESDAY'),(42,3,2,'13:30:00.000000','17:00:00.000000','CHIEU','WEDNESDAY'),(43,3,2,'08:00:00.000000','11:30:00.000000','SANG','WEDNESDAY'),(44,6,4,'13:30:00.000000','17:00:00.000000','CHIEU','FRIDAY'),(45,6,4,'08:00:00.000000','11:30:00.000000','SANG','FRIDAY'),(46,6,4,'13:30:00.000000','17:00:00.000000','CHIEU','MONDAY'),(47,6,4,'08:00:00.000000','11:30:00.000000','SANG','MONDAY'),(48,6,4,'13:30:00.000000','17:00:00.000000','CHIEU','SATURDAY'),(49,6,4,'08:00:00.000000','11:30:00.000000','SANG','SATURDAY'),(50,6,4,'13:30:00.000000','17:00:00.000000','CHIEU','THURSDAY'),(51,6,4,'08:00:00.000000','11:30:00.000000','SANG','THURSDAY'),(52,6,4,'13:30:00.000000','17:00:00.000000','CHIEU','TUESDAY'),(53,6,4,'08:00:00.000000','11:30:00.000000','SANG','TUESDAY'),(54,6,4,'13:30:00.000000','17:00:00.000000','CHIEU','WEDNESDAY'),(55,6,4,'08:00:00.000000','11:30:00.000000','SANG','WEDNESDAY'),(56,5,3,'13:00:00.000000','14:00:00.000000','CHIEU','MONDAY'),(57,2,1,'11:00:00.000000','12:00:00.000000','SANG','SUNDAY'),(58,2,1,'17:00:00.000000','18:00:00.000000','CHIEU','MONDAY'),(59,2,1,'16:00:00.000000','17:00:00.000000','CHIEU','SUNDAY'),(60,4,3,'08:00:00.000000','09:00:00.000000','SANG','SUNDAY'),(61,4,3,'09:00:00.000000','10:00:00.000000','SANG','MONDAY'),(62,4,3,'10:00:00.000000','11:00:00.000000','SANG','MONDAY'),(63,4,3,'07:00:00.000000','08:00:00.000000','SANG','SUNDAY'),(64,4,3,'16:00:00.000000','17:00:00.000000','CHIEU','SUNDAY'),(65,1,1,'17:00:00.000000','18:00:00.000000','CHIEU','SATURDAY');
/*!40000 ALTER TABLE `lich_lam_viec_bac_si` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `lien_ket_benh_nhan`
--

LOCK TABLES `lien_ket_benh_nhan` WRITE;
/*!40000 ALTER TABLE `lien_ket_benh_nhan` DISABLE KEYS */;
INSERT INTO `lien_ket_benh_nhan` VALUES (_binary '',1,1,4,'BAN_THAN'),(_binary '',2,2,12,'BAN_THAN'),(_binary '',3,3,12,'EM_TRAI');
/*!40000 ALTER TABLE `lien_ket_benh_nhan` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `loai_bang_cap`
--

LOCK TABLES `loai_bang_cap` WRITE;
/*!40000 ALTER TABLE `loai_bang_cap` DISABLE KEYS */;
INSERT INTO `loai_bang_cap` VALUES (1,100000,'PKLT-BC-01','Bác sĩ'),(2,300000,'BSCKII','Bác sĩ Chuyên khoa II'),(3,240000,'ThS','Thạc sĩ Y học');
/*!40000 ALTER TABLE `loai_bang_cap` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `nghi_phep`
--

LOCK TABLES `nghi_phep` WRITE;
/*!40000 ALTER TABLE `nghi_phep` DISABLE KEYS */;
INSERT INTO `nghi_phep` VALUES ('12:00:00.000000',1,1,'17:00:00.000000','2026-10-31','2026-11-05',NULL,'Mình bị ốm','DA_DUYET',_binary '\0',NULL,NULL,NULL,NULL),('18:00:00.000000',2,4,'23:00:00.000000','2026-11-22','2026-12-05',1,'đi đám cưới','DA_DUYET',_binary '\0',NULL,NULL,NULL,'2026-11-22 03:50:42.600227'),('12:00:00.000000',3,4,'18:00:00.000000','2026-11-22','2026-12-05',1,'buồn','DA_DUYET',_binary '\0',NULL,NULL,NULL,'2026-11-22 03:52:26.592460'),('12:00:00.000000',4,1,'18:00:00.000000','2026-11-22','2026-11-27',1,'svsdvsv','DA_DUYET',_binary '\0',NULL,NULL,NULL,'2026-11-22 10:57:08.910364'),('07:00:00.000000',5,1,'12:00:00.000000','2026-11-22','2026-11-27',1,'sdvsdvs','DA_DUYET',_binary '\0',NULL,NULL,NULL,'2026-11-22 10:58:45.316126');
/*!40000 ALTER TABLE `nghi_phep` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `nguoi_dung`
--

LOCK TABLES `nguoi_dung` WRITE;
/*!40000 ALTER TABLE `nguoi_dung` DISABLE KEYS */;
INSERT INTO `nguoi_dung` VALUES (1,_binary '','2026-10-15 01:39:32.695822','admin@gmail.com','$2a$10$chER39dt7ORwe3NFdeU2QeF.Ii8kUuL4GBqQHnbnsuVSHchH5JcAi','Admin',NULL,'ADMIN'),(2,_binary '','2026-10-15 01:39:32.830844','letanquynhdiep@gmail.com','$2a$10$lXK8eVJ8dfgTSbEadTInL.8GD68ZtIBUh9sMvaWZqZ1SDJWkshcie','Nguyễn Trần Quỳnh Diệp ',NULL,'LE_TAN'),(3,_binary '','2026-10-15 01:39:32.986150','bacsihoangnam@gmail.com','$2a$10$1v3mAOv44/XDRlAX3gZYB.Dq8hnkR.QkieZ/XqnBqoJCmy8xSgQre','Phạm Hoàng Nam',NULL,'BAC_SI'),(4,_binary '','2026-10-15 01:39:33.137154','benhnhanthuynga@gmail.com','$2a$10$RSdIyEouyVzoL0E3HikOI.sZYHRSNoY4qspH.vglJnrO2UHSshPqu','Đặng Thuý Nga ','0832343510','BENH_NHAN'),(5,_binary '','2026-10-31 01:44:03.375784','bacsimaihuong@gmail.com','$2a$10$rUccz7Wt.zGcywRQ/Wtm0uNbltCsxlH42TwsORZmB5wvRRKLwzso2','Đinh Thị Mai Hương',NULL,'BAC_SI'),(6,_binary '','2026-10-31 01:44:03.438268','bacsianhtuan@gmail.com','$2a$10$tVnwJKADfXD64zO4cCgAAuSHDI21vhgJN1r5Bqc9sRivSUmduo.h6','Võ Anh Tuấn',NULL,'BAC_SI'),(7,_binary '','2026-10-31 01:44:03.497500','benhnhanquanghuy@gmail.com','$2a$10$aslZHL4nbehz1JhVjfyoOencf5qpbK26T3qOu.w2fpOFa73X.pg3m','Nguyễn Sỹ Quang Huy','0900000005','BENH_NHAN'),(8,_binary '','2026-11-08 18:29:54.865069','letannguyenthikimoanh@gmail.com','$2a$10$hjkcU/B.5mHR0z9y8x8CkOESExtMk4ougShanv/5spQfzUMx7Pdze','Nguyễn Thị Kim Oanh',NULL,'LE_TAN'),(9,_binary '','2026-11-08 18:29:54.972071','bacsitranvanson@gmail.com','$2a$10$A5lHqToC5oBtBKCMnUQ.w.mYEG2XKrtddcTZkzGJGUEs8Ma2MXb6u','Trần Văn Sơn',NULL,'BAC_SI'),(10,_binary '','2026-11-08 18:29:55.083422','bacsinguyensyquanghuy@gmail.com','$2a$10$AmvGxUaQNUHZ1y5GAD73TO5dh.w4Qo2217VD/HoJ1meETGz9B/28q','Nguyễn Sỹ Quang Huy',NULL,'BAC_SI'),(11,_binary '','2026-11-08 18:29:55.197009','bacsinguyenbaokhanh@gmail.com','$2a$10$fPkvxxkHcuI/L5yNPQ6NdOz5GuCXJ4.uwoqyzCA2Dt3MzN50AJ5PW','Nguyễn Bảo Khánh',NULL,'BAC_SI'),(12,_binary '','2026-11-08 18:29:55.322476','hwangseonit@gmail.com','$2a$10$V/v1YHF/vaYKVfppPpV3medkd15KW81q7/iCm1gYoKUdoanFPdmYW','Trần Văn Sơn','0900000121','BENH_NHAN'),(13,_binary '','2026-11-18 20:33:51.051942','duongquocbao@gmail.com','$2a$10$IJu0VWn7N0goMosZJfboAe7Z9FruzQDgTB1tU8elqPsZUrmm6KgW.','Dương Quốc Bảo','0932326470','BAC_SI');
/*!40000 ALTER TABLE `nguoi_dung` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=20 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `nguon_luc`
--

LOCK TABLES `nguon_luc` WRITE;
/*!40000 ALTER TABLE `nguon_luc` DISABLE KEYS */;
INSERT INTO `nguon_luc` VALUES (1,'PHONG',5,NULL,'Phòng 101A',_binary '',0),(2,'PHONG',6,NULL,'Phòng 204A',_binary '',0),(3,'PHONG',1,NULL,'Phòng A01',_binary '',0),(4,'PHONG',4,NULL,'Phòng A02',_binary '',0),(5,'PHONG',2,NULL,'Phòng TN02',_binary '',0),(6,'PHONG',3,NULL,'Phòng XN01',_binary '',0),(8,'NHAN_LUC',NULL,3,'D8-PKG nhóm bác sĩ HUY (Nội)',_binary '',0),(9,'NHAN_LUC',NULL,1,'D8-PKG nhóm bác sĩ NH (Khám bệnh)',_binary '',0),(10,'NHAN_LUC',NULL,2,'D8-PKG nhóm bác sĩ TUAN (Khám tổng quát)',_binary '',0),(11,'NHAN_LUC',NULL,4,'D8-PKG nhóm bác sĩ XN_KHANH (Xét nghiệm)',_binary '',0),(12,'PHONG',7,NULL,'Phòng 102B',_binary '',0),(13,'PHONG',8,NULL,'Phòng 103B',_binary '',0),(14,'PHONG',9,NULL,'Phòng 201B',_binary '',0),(15,'PHONG',10,NULL,'Phòng 204B',_binary '',0),(19,'NHAN_LUC',NULL,3,'D8-PKG nhóm bác sĩ SON (Nội)',_binary '',0);
/*!40000 ALTER TABLE `nguon_luc` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `phan_bo_bac_si`
--

LOCK TABLES `phan_bo_bac_si` WRITE;
/*!40000 ALTER TABLE `phan_bo_bac_si` DISABLE KEYS */;
/*!40000 ALTER TABLE `phan_bo_bac_si` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `phien_ban_goi`
--

LOCK TABLES `phien_ban_goi` WRITE;
/*!40000 ALTER TABLE `phien_ban_goi` DISABLE KEYS */;
INSERT INTO `phien_ban_goi` VALUES (1,9,1,350000.00,'2026-11-10 19:29:01.259264',NULL),(2,6,1,450000.00,'2026-11-10 19:29:01.259264',NULL),(3,10,1,270000.00,'2026-11-10 19:29:01.259264',NULL),(4,15,1,550000.00,'2026-11-14 13:10:00.241142',NULL),(5,14,1,430000.00,'2026-11-14 13:10:00.241142',NULL),(6,13,1,360000.00,'2026-11-14 13:10:00.241142',NULL);
/*!40000 ALTER TABLE `phien_ban_goi` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=25 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `phieu_kham_benh`
--

LOCK TABLES `phieu_kham_benh` WRITE;
/*!40000 ALTER TABLE `phieu_kham_benh` DISABLE KEYS */;
INSERT INTO `phieu_kham_benh` VALUES (1,1,3,1,0.00,0.00,'2026-10-31 01:44:53.760804','PK1793385893','btzhRohhOToTjMbJt7TUkvr9otX0tcdpglWgwpyVnD5u','5e2MtRY+jTCsga6k6hQTUA==','nauYVsvvG2ex8ZTMn7/IQ5eZHAOsOTQ3jRizv/ql9dQ=','+1frY7VwgYZMVamQfdPx2LFre3c1K2sFAG/SGQ==','tqVT8hELWK2SeHyt1P73L0SEFB2xk1LJFlg=','HOAN_THANH',NULL),(2,1,2,2,100000.00,0.00,'2026-10-31 03:08:30.868163','PK1793390910','G49YnwFAb34MK3INj2ww5SdCg2Didms=','l6G98/enAtO+AmecfyFkzioro35fKbHbKg0=','ksBtqsDBbLNSQnzqCQl6NHcuuTMf','H2UAM2aHKkWrrGmKf3oZUWFIYTdFNRQC','43Kgw/Y6RYG3z1kvW4zPzyTfDgxCTQNDhNw=','HOAN_THANH',NULL),(1,1,3,3,0.00,0.00,'2026-10-31 03:08:33.062652','PK1793390913',NULL,NULL,NULL,NULL,'67V1Whrv2oE6RcvAliExetuiXQSO61ubzZT4','CHO_XET_NGHIEM',NULL),(NULL,1,1,4,0.00,0.00,'2026-11-05 01:33:05.674146','PK1793817185',NULL,NULL,NULL,NULL,'5e2MtRY+jTCsga6k6hQTUA==','CHO_KHAM',NULL),(1,1,3,13,0.00,0.00,'2026-11-07 16:31:51.818182','PK1794043911',NULL,NULL,NULL,NULL,'5e2MtRY+jTCsga6k6hQTUA==','DANG_KHAM',NULL),(1,1,3,14,0.00,0.00,'2026-11-07 16:46:47.697330','PK1794044807',NULL,NULL,NULL,NULL,'5e2MtRY+jTCsga6k6hQTUA==','DANG_KHAM',NULL),(5,2,6,15,0.00,0.00,'2026-11-09 02:30:57.311664','PK1794166257','pxyynNRTEe7PG1ZPZ8k/JfZEIBFk1UbFIAs=','sXddFuzsPwJZpo3YZCipdY3k68GoYpXjh3A=','xUtAMhk0rYzqO0Re5Om7FdCsOh1ZHOw=','boiSiQJ0vSQ5ZBlIWmZlPV12kkfQXGWTNqk=','rh1y9LeJUyblZhpIMrABAQ3p4P9gFWkAl8Y=','HOAN_THANH',NULL),(4,2,2,16,300000.00,300000.00,'2026-11-11 21:05:41.122983','PKL13',NULL,NULL,NULL,NULL,'quW9L2QzQCfbur/k/6tHAiS+Qg==','CHO_KHAM',13),(1,2,8,17,200000.00,200000.00,'2026-11-14 19:08:53.950501','PKL17','PotNRMIsyXocgLOPFWVb5hWAXhNomi10','a6vUAtRefl9I1deKh5pYFNPBS5lqCJbv','NdfQXSek2oBHyDfXclXJVZc7bQKs5Q==','n4/dv0lxsfvRRMEMJsZ+xvy3oEyUyA==','DrG3+d5xjE1FMnY0SjkEVTgT1Tp2yXc/wxK/OPKY+tkqXuTJQtt40bKJUVhNPj9LfOBK4w==','HOAN_THANH',17),(3,2,15,18,0.00,0.00,'2026-11-18 21:12:58.776277','PK1795011178',NULL,NULL,NULL,NULL,'5e2MtRY+jTCsga6k6hQTUA==','DANG_KHAM',NULL),(4,2,14,19,0.00,0.00,'2026-11-22 03:27:38.049655','PK1795292858','+40P5t4BB1vIF+rU/vAvnT89kgOHZg==','pnTzen1Eu18OXB403hKbTPvZjrbxW9I=','+40P5t4BB1vIF+rU/vAvnT89kgOHZg==','+40P5t4BB1vIF+rU/vAvnT89kgOHZg==','hlmEJE+NUmb9PajG0mcnpoalFzu1','HOAN_THANH',NULL),(4,2,6,20,450000.00,450000.00,'2026-11-22 04:09:08.101947','PKDea82893c72094d79','20PLVkwPBFGe6NX3XkZcuht7Cb1vlQ==','c60htoQcSwQ2hQsSrgZ2NleH3DEAiENohQ==','Z1YWdWPfFYH3Ok3xUcen1q9Ok8s+VhM=','kxPVWGO+BqxOzfevyzXOnOdfdUxP5g==','1G6NkFI9wsZgyIgngQnzSlDDP3I=','HOAN_THANH',NULL),(1,2,4,21,0.00,0.00,'2026-11-22 04:21:56.321773','PK1795296116',NULL,NULL,NULL,NULL,'5e2MtRY+jTCsga6k6hQTUA==','CHO_XET_NGHIEM',NULL),(NULL,3,5,22,0.00,0.00,'2026-11-22 08:57:11.858176','PK1795312631',NULL,NULL,NULL,NULL,'5e2MtRY+jTCsga6k6hQTUA==','CHO_KHAM',NULL),(NULL,3,6,23,450000.00,450000.00,'2026-11-22 10:13:13.280267','PKDfb18387b967b45ef',NULL,NULL,NULL,NULL,'5e2MtRY+jTCsga6k6hQTUA==','CHO_KHAM',NULL),(NULL,3,6,24,450000.00,450000.00,'2026-11-22 10:53:00.484984','PKD409d1fa230094234',NULL,NULL,NULL,NULL,'5e2MtRY+jTCsga6k6hQTUA==','CHO_KHAM',NULL);
/*!40000 ALTER TABLE `phieu_kham_benh` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=15 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `phong_chat`
--

LOCK TABLES `phong_chat` WRITE;
/*!40000 ALTER TABLE `phong_chat` DISABLE KEYS */;
INSERT INTO `phong_chat` (`id`, `id_benh_nhan`, `last_message`, `last_read_ad`, `last_read_patient`, `nguoi_phan_hoi`, `ten_phong`) VALUES (1,4,4,4,4,'LE_TAN','PKLT Benh nhan 01 - 0900000004'),(2,12,53,53,52,'LE_TAN','Nguyễn Văn Hải - 0900000121'),(3,12,10,0,11,'AI','Chào bạn tôi bị đau bụng phải làm sao'),(4,12,16,0,16,'AI','tôi bị đau bụng phải làm sao'),(5,12,18,0,18,'AI','Ngày mai có những bác sĩ nào làm viềc'),(6,12,22,0,22,'AI','lam sao de dat lich tai phong kham'),(7,12,26,0,26,'AI','Đặt lịch khám bệnh'),(8,12,28,0,28,'AI','Ngày mai có những bác sĩ nào làm , tôi cần khám...'),(9,12,30,0,30,'AI','Giá dịch vụ khám'),(10,12,32,0,32,'AI','Tư vấn triệu chứng'),(11,12,34,0,34,'AI','ngay mai co bac si nao lam tai khoa'),(12,12,44,0,44,'AI','Mình bị đau bụng bây giờ phải làm gì khấn cấp đây'),(13,12,50,0,50,'AI','Bị đau bụng thì vào làm sao và ngày hôm nay buổi...'),(14,12,54,0,54,'AI','bị đau bụng quá phải làm sao và chiều mai có bác...');
/*!40000 ALTER TABLE `phong_chat` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `phong_kham`
--

LOCK TABLES `phong_kham` WRITE;
/*!40000 ALTER TABLE `phong_kham` DISABLE KEYS */;
INSERT INTO `phong_kham` VALUES (1,1,'A01','Phòng khám tổng quát 01'),(1,2,'TN02','Quầy tiếp nhận và hướng dẫn khám'),(1,3,'XN01','Phòng xét nghiệm đường huyết'),(2,4,'A02','Phòng khám tổng quát 02'),(3,5,'101A','Phòng khám Nội tổng quát'),(4,6,'204A','Phòng xét nghiệm huyết học'),(3,7,'102B','Phòng khám Nội 102B'),(3,8,'103B','Phòng khám Nội 103B'),(2,9,'201B','Phòng khám tổng quát 201B'),(4,10,'204B','Phòng xét nghiệm sinh hóa'),(4,11,'105B','Phòng Xét Nghiệm Nước Tiểu ');
/*!40000 ALTER TABLE `phong_kham` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `suat_goi_kham`
--

LOCK TABLES `suat_goi_kham` WRITE;
/*!40000 ALTER TABLE `suat_goi_kham` DISABLE KEYS */;
INSERT INTO `suat_goi_kham` VALUES (1,6,'2026-11-12','08:00:00',3,'OPEN',0),(2,6,'2026-11-12','09:00:00',3,'OPEN',0);
/*!40000 ALTER TABLE `suat_goi_kham` ENABLE KEYS */;
UNLOCK TABLES;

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
-- Dumping data for table `suc_chua_nguon_luc`
--

LOCK TABLES `suc_chua_nguon_luc` WRITE;
/*!40000 ALTER TABLE `suc_chua_nguon_luc` DISABLE KEYS */;
INSERT INTO `suc_chua_nguon_luc` VALUES (1,'07:00:00',1),(1,'07:30:00',1),(1,'08:00:00',1),(1,'08:30:00',1),(1,'09:00:00',1),(1,'09:30:00',1),(1,'10:00:00',1),(1,'10:30:00',1),(1,'11:00:00',1),(1,'11:30:00',1),(1,'12:00:00',1),(1,'12:30:00',1),(1,'13:00:00',1),(1,'13:30:00',1),(1,'14:00:00',1),(1,'14:30:00',1),(1,'15:00:00',1),(1,'15:30:00',1),(1,'16:00:00',1),(1,'16:30:00',1),(2,'07:00:00',1),(2,'07:30:00',1),(2,'08:00:00',1),(2,'08:30:00',1),(2,'09:00:00',1),(2,'09:30:00',1),(2,'10:00:00',1),(2,'10:30:00',1),(2,'11:00:00',1),(2,'11:30:00',1),(2,'12:00:00',1),(2,'12:30:00',1),(2,'13:00:00',1),(2,'13:30:00',1),(2,'14:00:00',1),(2,'14:30:00',1),(2,'15:00:00',1),(2,'15:30:00',1),(2,'16:00:00',1),(2,'16:30:00',1),(3,'07:00:00',1),(3,'07:30:00',1),(3,'08:00:00',1),(3,'08:30:00',1),(3,'09:00:00',1),(3,'09:30:00',1),(3,'10:00:00',1),(3,'10:30:00',1),(3,'11:00:00',1),(3,'11:30:00',1),(3,'12:00:00',1),(3,'12:30:00',1),(3,'13:00:00',1),(3,'13:30:00',1),(3,'14:00:00',1),(3,'14:30:00',1),(3,'15:00:00',1),(3,'15:30:00',1),(3,'16:00:00',1),(3,'16:30:00',1),(4,'07:00:00',1),(4,'07:30:00',1),(4,'08:00:00',1),(4,'08:30:00',1),(4,'09:00:00',1),(4,'09:30:00',1),(4,'10:00:00',1),(4,'10:30:00',1),(4,'11:00:00',1),(4,'11:30:00',1),(4,'12:00:00',1),(4,'12:30:00',1),(4,'13:00:00',1),(4,'13:30:00',1),(4,'14:00:00',1),(4,'14:30:00',1),(4,'15:00:00',1),(4,'15:30:00',1),(4,'16:00:00',1),(4,'16:30:00',1),(5,'07:00:00',2),(5,'07:30:00',2),(5,'08:00:00',2),(5,'08:30:00',2),(5,'09:00:00',2),(5,'09:30:00',2),(5,'10:00:00',2),(5,'10:30:00',2),(5,'11:00:00',2),(5,'11:30:00',2),(5,'12:00:00',2),(5,'12:30:00',2),(5,'13:00:00',2),(5,'13:30:00',2),(5,'14:00:00',2),(5,'14:30:00',2),(5,'15:00:00',2),(5,'15:30:00',2),(5,'16:00:00',2),(5,'16:30:00',2),(6,'07:00:00',2),(6,'07:30:00',2),(6,'08:00:00',2),(6,'08:30:00',2),(6,'09:00:00',2),(6,'09:30:00',2),(6,'10:00:00',2),(6,'10:30:00',2),(6,'11:00:00',2),(6,'11:30:00',2),(6,'12:00:00',2),(6,'12:30:00',2),(6,'13:00:00',2),(6,'13:30:00',2),(6,'14:00:00',2),(6,'14:30:00',2),(6,'15:00:00',2),(6,'15:30:00',2),(6,'16:00:00',2),(6,'16:30:00',2),(12,'07:00:00',1),(12,'07:30:00',1),(12,'08:00:00',1),(12,'08:30:00',1),(12,'09:00:00',1),(12,'09:30:00',1),(12,'10:00:00',1),(12,'10:30:00',1),(12,'11:00:00',1),(12,'11:30:00',1),(12,'12:00:00',1),(12,'12:30:00',1),(12,'13:00:00',1),(12,'13:30:00',1),(12,'14:00:00',1),(12,'14:30:00',1),(12,'15:00:00',1),(12,'15:30:00',1),(12,'16:00:00',1),(12,'16:30:00',1),(13,'07:00:00',1),(13,'07:30:00',1),(13,'08:00:00',1),(13,'08:30:00',1),(13,'09:00:00',1),(13,'09:30:00',1),(13,'10:00:00',1),(13,'10:30:00',1),(13,'11:00:00',1),(13,'11:30:00',1),(13,'12:00:00',1),(13,'12:30:00',1),(13,'13:00:00',1),(13,'13:30:00',1),(13,'14:00:00',1),(13,'14:30:00',1),(13,'15:00:00',1),(13,'15:30:00',1),(13,'16:00:00',1),(13,'16:30:00',1),(14,'07:00:00',1),(14,'07:30:00',1),(14,'08:00:00',1),(14,'08:30:00',1),(14,'09:00:00',1),(14,'09:30:00',1),(14,'10:00:00',1),(14,'10:30:00',1),(14,'11:00:00',1),(14,'11:30:00',1),(14,'12:00:00',1),(14,'12:30:00',1),(14,'13:00:00',1),(14,'13:30:00',1),(14,'14:00:00',1),(14,'14:30:00',1),(14,'15:00:00',1),(14,'15:30:00',1),(14,'16:00:00',1),(14,'16:30:00',1),(15,'07:00:00',1),(15,'07:30:00',1),(15,'08:00:00',1),(15,'08:30:00',1),(15,'09:00:00',1),(15,'09:30:00',1),(15,'10:00:00',1),(15,'10:30:00',1),(15,'11:00:00',1),(15,'11:30:00',1),(15,'12:00:00',1),(15,'12:30:00',1),(15,'13:00:00',1),(15,'13:30:00',1),(15,'14:00:00',1),(15,'14:30:00',1),(15,'15:00:00',1),(15,'15:30:00',1),(15,'16:00:00',1),(15,'16:30:00',1);
/*!40000 ALTER TABLE `suc_chua_nguon_luc` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=30 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `thong_bao`
--

LOCK TABLES `thong_bao` WRITE;
/*!40000 ALTER TABLE `thong_bao` DISABLE KEYS */;
INSERT INTO `thong_bao` VALUES (1,_binary '',_binary '',1,4,'2026-10-19 22:10:15.648464',NULL,NULL,'Bệnh nhân PKLT Benh nhan 01 đã đặt lịch khám ','DAT_LICH'),(2,_binary '',_binary '',2,4,'2026-10-21 22:22:19.105629',NULL,NULL,'Bệnh nhân PKLT Benh nhan 01 đã đặt lịch khám ','DAT_LICH'),(3,_binary '',_binary '',3,4,'2026-10-25 19:46:54.371723',NULL,NULL,'Bệnh nhân PKLT Benh nhan 01 đã đặt lịch khám ','DAT_LICH'),(4,_binary '',_binary '',4,4,'2026-10-31 13:39:34.972306',NULL,NULL,'Bệnh nhân PKLT Benh nhan 01 đã đặt lịch khám ','DAT_LICH'),(5,_binary '',_binary '',5,4,'2026-10-31 13:57:07.551879',NULL,NULL,'Bệnh nhân PKLT Benh nhan 01 đã đặt lịch khám ','DAT_LICH'),(6,_binary '',_binary '',6,12,'2026-11-08 19:30:44.850021',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(7,_binary '',_binary '',7,12,'2026-11-08 22:30:49.753903',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(8,_binary '',_binary '',8,12,'2026-11-09 02:27:02.422598',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(9,_binary '',_binary '',9,12,'2026-11-09 03:11:55.818446',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(10,_binary '',_binary '',10,12,'2026-11-09 03:27:22.732603',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(11,_binary '',_binary '',11,12,'2026-11-09 03:40:34.567118',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(12,_binary '',_binary '',12,12,'2026-11-09 21:44:07.050667',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(13,_binary '',_binary '',13,12,'2026-11-10 03:32:44.224334',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(14,_binary '',_binary '',14,12,'2026-11-11 03:12:48.226262',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(15,_binary '',_binary '',15,12,'2026-11-11 03:13:28.793506',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(16,_binary '',_binary '',16,12,'2026-11-11 21:03:47.331314',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(17,_binary '',_binary '',17,12,'2026-11-14 16:40:35.307697',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(18,_binary '',_binary '',18,12,'2026-11-15 16:23:04.415520',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(19,_binary '',_binary '',19,12,'2026-11-18 01:41:09.449569',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(20,_binary '',_binary '',20,12,'2026-11-22 03:26:26.668957',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(21,_binary '',_binary '',21,12,'2026-11-22 03:35:02.441143',NULL,NULL,'Bệnh nhân Nguyễn Sỹ Quang Huy  đã đặt lịch khám ','DAT_LICH'),(22,_binary '',_binary '',22,12,'2026-11-22 03:38:39.743723',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(23,_binary '',_binary '',23,12,'2026-11-22 03:39:23.459323',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(24,_binary '',_binary '',24,12,'2026-11-22 03:42:40.647689',NULL,NULL,'Bệnh nhân Nguyễn Sỹ Quang Huy  đã đặt lịch khám ','DAT_LICH'),(25,_binary '',_binary '',25,12,'2026-11-22 03:59:42.036527',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(26,_binary '',_binary '',26,12,'2026-11-22 08:55:41.667381',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(27,_binary '',_binary '',27,12,'2026-11-22 09:23:56.939819',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(28,_binary '',_binary '\0',28,12,'2026-11-22 10:12:12.485324',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH'),(29,_binary '',_binary '\0',29,12,'2026-11-22 10:51:57.118173',NULL,NULL,'Bệnh nhân Trần Văn Sơn đã đặt lịch khám ','DAT_LICH');
/*!40000 ALTER TABLE `thong_bao` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=410 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `thuoc`
--

LOCK TABLES `thuoc` WRITE;
/*!40000 ALTER TABLE `thuoc` DISABLE KEYS */;
INSERT INTO `thuoc` VALUES (1,'Siro','10 mg/10 ml','Chai','[Chống dị ứng] Hoạt chất: Cetirizin. Nguồn: CSDL mở Tây Ninh, SĐK VD-33630-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cetirizin'),(2,'Siro khô','10 mg','Gói','[Chống dị ứng] Hoạt chất: Cetirizin. Nguồn: CSDL mở Tây Ninh, SĐK VD-34081-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cetirizin'),(3,'Viên','10 mg','Viên','[Chống dị ứng] Hoạt chất: Cetirizin. Nguồn: CSDL mở Tây Ninh, SĐK VD-34963-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cetirizin'),(4,'Viên nén','10 mg','Viên','[Chống dị ứng] Hoạt chất: Cetirizin (tên muối: Cetirizin dihydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-19387-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cetirizin dihydroclorid'),(5,'Viên nén','4 mg','Viên','[Chống dị ứng] Hoạt chất: Clorpheniramin (tên muối: Clorpheniramin maleat). Nguồn: CSDL mở Tây Ninh, SĐK VD-32848-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clorpheniramin maleat'),(6,'Dung dịch uống','0,5 mg/ml','Chai','[Chống dị ứng] Hoạt chất: Desloratadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-32323-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Desloratadin'),(7,'Siro','0,5 mg/ml','Chai','[Chống dị ứng] Hoạt chất: Desloratadin. Nguồn: CSDL mở Tây Ninh, SĐK 893100211323 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Desloratadin'),(8,'Siro','30 mg/60 ml','Lọ','[Chống dị ứng] Hoạt chất: Desloratadin. Nguồn: CSDL mở Tây Ninh, SĐK VN-20422-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Desloratadin'),(9,'Siro thuốc','2,5 mg/5 ml','Ống','[Chống dị ứng] Hoạt chất: Desloratadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-29679-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Desloratadin'),(10,'Viên','5 mg','Viên','[Chống dị ứng] Hoạt chất: Desloratadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-26406-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Desloratadin'),(11,'Viên nén bao phim','5 mg','Viên','[Chống dị ứng] Hoạt chất: Desloratadin. Nguồn: CSDL mở Tây Ninh, SĐK VN-22562-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Desloratadin'),(12,'Viên nén phân tán trong miệng','5 mg','Viên','[Chống dị ứng] Hoạt chất: Desloratadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-35516-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Desloratadin'),(13,'Viên nang mềm','60 mg','Viên','[Chống dị ứng] Hoạt chất: Fexofenadin (tên muối: Fexofenadin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-29568-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fexofenadin hydroclorid'),(14,'Viên nén bao phim','60 mg','Viên','[Chống dị ứng] Hoạt chất: Fexofenadin (tên muối: Fexofenadin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-26604-17, VD-24082-16, VD-26174-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fexofenadin hydroclorid'),(15,'Viên nén bao phim','120 mg','Viên','[Chống dị ứng] Hoạt chất: Fexofenadin (tên muối: Fexofenadin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-26009-16, VD-22476-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fexofenadin hydroclorid'),(16,'Viên nén bao phim','180 mg','Viên','[Chống dị ứng] Hoạt chất: Fexofenadin (tên muối: Fexofenadin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-25504-16, VD-20324-13, VD-32849-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fexofenadin hydroclorid'),(17,'Viên nén phân tán','60 mg','Viên','[Chống dị ứng] Hoạt chất: Fexofenadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-35359-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fexofenadin'),(18,'Viên nén phân tán trong miệng','30 mg','Viên','[Chống dị ứng] Hoạt chất: Fexofenadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-25404-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fexofenadin'),(19,'Dung dịch uống','2,5 mg/5 ml','Ống','[Chống dị ứng] Hoạt chất: Levocetirizin. Nguồn: CSDL mở Tây Ninh, SĐK VD-27797-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levocetirizin'),(20,'Dung dịch uống','2,5 mg/10 ml','Ống','[Chống dị ứng] Hoạt chất: Levocetirizin (tên muối: Levocetirizin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-27484-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levocetirizin hydroclorid'),(21,'Dung dịch uống','5 mg/10 ml','Ống','[Chống dị ứng] Hoạt chất: Levocetirizin. Nguồn: CSDL mở Tây Ninh, SĐK VD-27797-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levocetirizin'),(22,'Viên nén bao phim','5 mg','Viên','[Chống dị ứng] Hoạt chất: Levocetirizin (tên muối: Levocetirizin dihydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-28923-18, VD-28970-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levocetirizin dihydroclorid'),(23,'Viên nén bao phim','10 mg','Viên','[Chống dị ứng] Hoạt chất: Levocetirizin. Nguồn: CSDL mở Tây Ninh, SĐK VD-28899-18, VD-26180-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levocetirizin'),(24,'Dung dịch uống','5 mg/5 ml','Ống','[Chống dị ứng] Hoạt chất: Loratadin. Nguồn: CSDL mở Tây Ninh, SĐK 893100149623 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Loratadin'),(25,'Sirô thuốc','5 mg/5 ml','Chai','[Chống dị ứng] Hoạt chất: Loratadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-30647-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Loratadin'),(26,'Viên nén','10 mg','Viên','[Chống dị ứng] Hoạt chất: Loratadin. Nguồn: CSDL mở Tây Ninh, SĐK VN-15187-12, VD-20550-14, VD-23354-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Loratadin'),(27,'Viên nén bao phim','10 mg','Viên','[Chống dị ứng] Hoạt chất: Loratadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-23115-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Loratadin'),(28,'Viên nén phân tán','10 mg','Viên','[Chống dị ứng] Hoạt chất: Loratadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-35145-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Loratadin'),(29,'Viên nén tan rã nhanh trong miệng','5 mg','Viên','[Chống dị ứng] Hoạt chất: Loratadin. Nguồn: CSDL mở Tây Ninh, SĐK VD-19609-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Loratadin'),(30,'Viên nang cứng','75 mg','Viên','[Chống kết tập tiểu cầu] Hoạt chất: Clopidogrel. Nguồn: CSDL mở Tây Ninh, SĐK VD-20441-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clopidogrel'),(31,'Viên nén bao phim','75 mg','Viên','[Chống kết tập tiểu cầu] Hoạt chất: Clopidogrel (dưới dạng Clopidogrel bisulfat). Nguồn: CSDL mở Tây Ninh, SĐK VD-27922-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clopidogrel'),(32,'Viên nén bao phim','200 mg','Viên','[Chống ký sinh trùng] Hoạt chất: Albendazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-24850-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Albendazol'),(33,'Viên nén bao phim','400 mg','Viên','[Chống ký sinh trùng] Hoạt chất: Albendazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-27052-17, VD-18522-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Albendazol'),(34,'Viên nén nhai','500 mg','Viên','[Chống ký sinh trùng] Hoạt chất: Mebendazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-20552-14, VD-31283-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Mebendazol'),(35,'Viên nén','4 mg','Viên','[Corticoid] Hoạt chất: Methylprednisolon. Nguồn: CSDL mở Tây Ninh, SĐK VD-21783-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Methylprednisolon'),(36,'Viên nén','16 mg','Viên','[Corticoid] Hoạt chất: Methylprednisolon. Nguồn: CSDL mở Tây Ninh, SĐK VD-24620-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Methylprednisolon'),(37,'Viên nén','100 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Allopurinol. Nguồn: CSDL mở Tây Ninh, SĐK VN-20971-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Allopurinol'),(38,'Viên nén','300 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Allopurinol. Nguồn: CSDL mở Tây Ninh, SĐK VN-21853-19, VD-25704-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Allopurinol'),(39,'Viên nén','1 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Colchicin. Nguồn: CSDL mở Tây Ninh, SĐK VD-19169-13, VD-22172-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Colchicin'),(40,'Viên nén bao phim','50 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Eperison (tên muối: Eperison hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-27451-17, 893110216023 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Eperison hydroclorid'),(41,'Thuốc bột','1000 mg','Gói','[Cơ xương khớp - gút] Hoạt chất: Glucosamin. Nguồn: CSDL mở Tây Ninh, SĐK VD-20178-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Glucosamin'),(42,'Viên nang cứng','500 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Glucosamin. Nguồn: CSDL mở Tây Ninh, SĐK VD-29202-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Glucosamin'),(43,'Viên sủi','500 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Glucosamin. Nguồn: CSDL mở Tây Ninh, SĐK VD-20051-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Glucosamin'),(44,'Viên sủi','1000 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Glucosamin. Nguồn: CSDL mở Tây Ninh, SĐK VD-20050-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Glucosamin'),(45,'Viên nén bao phim','50 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Tolperison (tên muối: Tolperison hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK 893110107523 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Tolperison hydroclorid'),(46,'Viên nén bao phim','100 mg','Viên','[Cơ xương khớp - gút] Hoạt chất: Tolperison (tên muối: Tolperison hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-26725-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Tolperison hydroclorid'),(47,'Kem','2%','Tuýp','[Da liễu dùng ngoài] Hoạt chất: Acid fusidic. Nguồn: CSDL mở Tây Ninh, SĐK VN-14209-11 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acid fusidic'),(48,'Gel bôi da','0,064%/30 g','Tuýp','[Da liễu dùng ngoài] Hoạt chất: Betamethason. Nguồn: CSDL mở Tây Ninh, SĐK VD-28278-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Betamethason'),(49,'Kem bôi da','12,8 mg/20 g','Tuýp','[Da liễu dùng ngoài] Hoạt chất: Betamethason (tên muối: Betamethason dipropionat). Nguồn: CSDL mở Tây Ninh, SĐK VD-28796-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Betamethason dipropionat'),(50,'Kem bôi da','1%','Tuýp','[Da liễu dùng ngoài] Hoạt chất: Clotrimazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-23196-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clotrimazol'),(51,'Thuốc kem','1%','Tuýp','[Da liễu dùng ngoài] Hoạt chất: Clotrimazol. Nguồn: CSDL mở Tây Ninh, SĐK VN-21797-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clotrimazol'),(52,'Viên nén đặt âm đạo','100 mg','Viên','[Da liễu dùng ngoài] Hoạt chất: Clotrimazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-26517-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clotrimazol'),(53,'Viên nén đặt âm đạo','200 mg','Viên','[Da liễu dùng ngoài] Hoạt chất: Clotrimazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-33535-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clotrimazol'),(54,'Viên nén đặt âm đạo','500 mg','Viên','[Da liễu dùng ngoài] Hoạt chất: Clotrimazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-30049-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clotrimazol'),(55,'Viên nén','10 mg','Viên','[Da liễu dùng ngoài] Hoạt chất: Hydrocortison. Nguồn: CSDL mở Tây Ninh, SĐK VD-34893-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Hydrocortison'),(56,'Kem bôi da','2%','Tuýp','[Da liễu dùng ngoài] Hoạt chất: Ketoconazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-23197-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ketoconazol'),(57,'Kem bôi da','100 mg/5 g','Tuýp','[Da liễu dùng ngoài] Hoạt chất: Mupirocin. Nguồn: CSDL mở Tây Ninh, SĐK VD-33402-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Mupirocin'),(58,'Thuốc dùng ngoài','2%','Tuýp','[Da liễu dùng ngoài] Hoạt chất: Mupirocin. Nguồn: CSDL mở Tây Ninh, SĐK VD-33402-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Mupirocin'),(59,'Viên nén','50 mg','Viên','[Đái tháo đường] Hoạt chất: Acarbose. Nguồn: CSDL mở Tây Ninh, SĐK VD-31568-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acarbose'),(60,'Viên nén','100 mg','Viên','[Đái tháo đường] Hoạt chất: Acarbose. Nguồn: CSDL mở Tây Ninh, SĐK VN-20393-17, VD-27512-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acarbose'),(61,'Viên nén bao phim','25 mg','Viên','[Đái tháo đường] Hoạt chất: Acarbose. Nguồn: CSDL mở Tây Ninh, SĐK VD-28030-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acarbose'),(62,'Viên nén bao phim','100 mg','Viên','[Đái tháo đường] Hoạt chất: Acarbose. Nguồn: CSDL mở Tây Ninh, SĐK VD-24268-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acarbose'),(63,'Viên nén bao phim','10 mg','Viên','[Đái tháo đường] Hoạt chất: Dapagliflozin (dưới dạng Dapagliflozin propanediol monohydrat). Nguồn: CSDL mở Tây Ninh, SĐK VN3-37-18, 893110208223 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Dapagliflozin'),(64,'Viên nén bao phim','10 mg','Viên','[Đái tháo đường] Hoạt chất: Empagliflozin. Nguồn: CSDL mở Tây Ninh, SĐK VN2-605-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Empagliflozin'),(65,'Viên nén bao phim','25 mg','Viên','[Đái tháo đường] Hoạt chất: Empagliflozin. Nguồn: CSDL mở Tây Ninh, SĐK VN2-606-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Empagliflozin'),(66,'Viên nén','80 mg','Viên','[Đái tháo đường] Hoạt chất: Gliclazid. Nguồn: CSDL mở Tây Ninh, SĐK VD-35321-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gliclazid'),(67,'Viên nén giải phóng có biến đổi','30 mg','Viên','[Đái tháo đường] Hoạt chất: Gliclazid. Nguồn: CSDL mở Tây Ninh, SĐK VD-26466-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gliclazid'),(68,'Viên nén giải phóng có biến đổi','60 mg','Viên','[Đái tháo đường] Hoạt chất: Gliclazid. Nguồn: CSDL mở Tây Ninh, SĐK VD-26467-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gliclazid'),(69,'Viên nén giải phóng có kiểm soát','30 mg','Viên','[Đái tháo đường] Hoạt chất: Gliclazid. Nguồn: CSDL mở Tây Ninh, SĐK VD-25040-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gliclazid'),(70,'Viên nén phóng thích kéo dài','60 mg','Viên','[Đái tháo đường] Hoạt chất: Gliclazid. Nguồn: CSDL mở Tây Ninh, SĐK VN-21430-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gliclazid'),(71,'Viên nén','1 mg','Viên','[Đái tháo đường] Hoạt chất: Glimepirid. Nguồn: CSDL mở Tây Ninh, SĐK VN-22287-19, VD-31028-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Glimepirid'),(72,'Viên nén','2 mg','Viên','[Đái tháo đường] Hoạt chất: Glimepirid. Nguồn: CSDL mở Tây Ninh, SĐK VD-25124-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Glimepirid'),(73,'Viên nén','3 mg','Viên','[Đái tháo đường] Hoạt chất: Glimepirid. Nguồn: CSDL mở Tây Ninh, SĐK VN-22288-19, 893110119123 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Glimepirid'),(74,'Viên nén','4 mg','Viên','[Đái tháo đường] Hoạt chất: Glimepirid. Nguồn: CSDL mở Tây Ninh, SĐK 890110069523 (VN-19024-15) (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Glimepirid'),(75,'Viên bao phim','1000 mg','Viên','[Đái tháo đường] Hoạt chất: Metformin. Nguồn: CSDL mở Tây Ninh, SĐK VD-31992-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metformin'),(76,'Viên nén bao phim','500 mg','Viên','[Đái tháo đường] Hoạt chất: Metformin. Nguồn: CSDL mở Tây Ninh, SĐK VD-33619-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metformin'),(77,'Viên nén bao phim','850 mg','Viên','[Đái tháo đường] Hoạt chất: Metformin (tên muối: Metformin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-27564-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metformin hydroclorid'),(78,'Viên nén bao phim phóng thích có kiểm soát','500 mg','Viên','[Đái tháo đường] Hoạt chất: Metformin (tên muối: Metformin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-30178-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metformin hydroclorid'),(79,'Viên nén giải phóng kéo dài','750 mg','Viên','[Đái tháo đường] Hoạt chất: Metformin (tên muối: Metformin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VN-21911-19, VD-35539-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metformin hydroclorid'),(80,'Viên nén phóng thích kéo dài','1000 mg','Viên','[Đái tháo đường] Hoạt chất: Metformin (tên muối: Metformin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VN-21910-19, VD-27507-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metformin hydroclorid'),(81,'Viên nén bao phim','25 mg','Viên','[Đái tháo đường] Hoạt chất: Sitagliptin (dưới dạng Sitagliptin phosphat monohydrat). Nguồn: CSDL mở Tây Ninh, SĐK 893110133723, VD-35886-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Sitagliptin'),(82,'Viên nén bao phim','50 mg','Viên','[Đái tháo đường] Hoạt chất: Sitagliptin (dưới dạng Sitagliptin phosphat monohydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-21484-14, VD-33762-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Sitagliptin'),(83,'Viên nén bao phim','100 mg','Viên','[Đái tháo đường] Hoạt chất: Sitagliptin (dưới dạng Sitagliptin phosphat monohydrat). Nguồn: CSDL mở Tây Ninh, SĐK VN-20316-17, 893110237423 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Sitagliptin'),(84,'Viên nang','400 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Celecoxib. Nguồn: CSDL mở Tây Ninh, SĐK VD-23255-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Celecoxib'),(85,'Viên nang cứng','100 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Celecoxib. Nguồn: CSDL mở Tây Ninh, SĐK VD-29651-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Celecoxib'),(86,'Viên nang cứng','200 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Celecoxib. Nguồn: CSDL mở Tây Ninh, SĐK VN-20945-18, VD-33101-19, VD-33466-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Celecoxib'),(87,'Viên nang cứng','400 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Celecoxib. Nguồn: CSDL mở Tây Ninh, SĐK VN-19967-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Celecoxib'),(88,'Gel bôi ngoài da','1 g/100 g','Tuýp','[Giảm đau - chống viêm] Hoạt chất: Diclofenac (tên muối: Diclofenac natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-26693-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Diclofenac natri'),(89,'Viên đạn','100 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Diclofenac. Nguồn: CSDL mở Tây Ninh, SĐK VD-29382-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Diclofenac'),(90,'Viên đạn đặt trực tràng','100 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Diclofenac. Nguồn: CSDL mở Tây Ninh, SĐK VN-20017-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Diclofenac'),(91,'Viên nén bao phim tan trong ruột','50 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Diclofenac (tên muối: Diclofenac natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-20551-14, VD-35068-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Diclofenac natri'),(92,'Viên nén bao phim tan trong ruột','75 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Diclofenac (tên muối: Diclofenac natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-25338-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Diclofenac natri'),(93,'Viên nén không tan trong dạ dày','50 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Diclofenac (tên muối: Diclofenac natri). Nguồn: CSDL mở Tây Ninh, SĐK VN-13293-11 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Diclofenac natri'),(94,'Viên nang cứng','60 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Etoricoxib. Nguồn: CSDL mở Tây Ninh, SĐK VD-30187-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Etoricoxib'),(95,'Viên nén bao phim','30 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Etoricoxib. Nguồn: CSDL mở Tây Ninh, SĐK VN-21716-19, VD-25268-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Etoricoxib'),(96,'Viên nén bao phim','60 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Etoricoxib. Nguồn: CSDL mở Tây Ninh, SĐK VN-21717-19, VD-27915-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Etoricoxib'),(97,'Viên nén bao phim','90 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Etoricoxib. Nguồn: CSDL mở Tây Ninh, SĐK VD-25403-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Etoricoxib'),(98,'Viên nang cứng','7,5 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Meloxicam. Nguồn: CSDL mở Tây Ninh, SĐK 893110065123 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Meloxicam'),(99,'Viên nén','7,5 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Meloxicam. Nguồn: CSDL mở Tây Ninh, SĐK VD-31741-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Meloxicam'),(100,'Viên nén','15 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Meloxicam. Nguồn: CSDL mở Tây Ninh, SĐK VN-19040-15, VD-34282-20, VD-34802-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Meloxicam'),(101,'Viên nén phân tán tại miệng','7,5 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Meloxicam. Nguồn: CSDL mở Tây Ninh, SĐK VN-20105-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Meloxicam'),(102,'Viên nén phân tán tại miệng','15 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Meloxicam. Nguồn: CSDL mở Tây Ninh, SĐK VN-20104-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Meloxicam'),(103,'Viên nén phân tán trong miệng','15 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Meloxicam. Nguồn: CSDL mở Tây Ninh, SĐK 893110058523 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Meloxicam'),(104,'Viên sủi','7,5 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Meloxicam. Nguồn: CSDL mở Tây Ninh, SĐK VD-25901-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Meloxicam'),(105,'Viên nén','250 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Naproxen. Nguồn: CSDL mở Tây Ninh, SĐK VD-29129-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Naproxen'),(106,'Viên nén','500 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Naproxen. Nguồn: CSDL mở Tây Ninh, SĐK 529110023623, VD-29130-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Naproxen'),(107,'Viên nén bao phim','200 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Naproxen (dưới dạng Naproxen natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-27965-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Naproxen'),(108,'Viên nén bao phim','500 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Naproxen (dưới dạng Naproxen natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-25741-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Naproxen'),(109,'Viên nén bao phim tan trong ruột','250 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Naproxen. Nguồn: CSDL mở Tây Ninh, SĐK VD-35848-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Naproxen'),(110,'Viên hòa tan nhanh','20 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Piroxicam. Nguồn: CSDL mở Tây Ninh, SĐK VD-35065-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piroxicam'),(111,'Viên nang cứng','20 mg','Viên','[Giảm đau - chống viêm] Hoạt chất: Piroxicam. Nguồn: CSDL mở Tây Ninh, SĐK VN-19810-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piroxicam'),(112,'Dung dịch uống','120 mg/5 ml','Chai','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-34659-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(113,'Dung dịch uống','250 mg/5 ml','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-34660-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(114,'Dung dịch uống','325 mg/5 ml','Ống','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-29080-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(115,'Dung dịch uống','650 mg/10 ml','Ống','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-29082-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(116,'Hỗn dịch uống','80 mg/2,5 ml','Chai','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-30332-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(117,'Hỗn dịch uống','150 mg/5 ml','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-22446-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol micronized'),(118,'Hỗn dịch uống','160 mg/5 ml','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-30333-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(119,'Siro','120 mg/5 ml','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-21255-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(120,'Thuốc bột sủi bọt','150 mg','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-21137-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(121,'Thuốc bột sủi bọt','250 mg/gói','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-24815-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(122,'Thuốc bột sủi bọt','325 mg/gói','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-31143-18, VD-24935-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(123,'Thuốc cốm','150 mg','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-28201-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(124,'Thuốc cốm','250 mg','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-28202-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(125,'Thuốc cốm uống','500 mg/gói','Gói','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-24413-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(126,'Thuốc đạn','150 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VN-21850-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(127,'Viên đạn','80 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VN-20952-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(128,'Viên đạn','300 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VN-21217-18, VD-27027-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(129,'Viên đặt trực tràng','150 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-30482-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(130,'Viên nén','500 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-23978-15, VD-32051-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(131,'Viên nén','650 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VN-22886-21, VD-20765-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(132,'Viên nén dài','325 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-19389-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(133,'Viên nén phân tán','250 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-34361-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(134,'Viên nén phân tán','500 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-30535-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(135,'Viên nén sủi bọt','500 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-31850-19, VD-35467-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(136,'Viên nén sủi bọt','650 mg','Viên','[Giảm đau - hạ sốt] Hoạt chất: Paracetamol. Nguồn: CSDL mở Tây Ninh, SĐK VD-22825-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Paracetamol'),(137,'Hỗn dịch uống','100 mg/5 ml','Chai','[Giảm đau - hạ sốt - chống viêm] Hoạt chất: Ibuprofen. Nguồn: CSDL mở Tây Ninh, SĐK VN-21846-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ibuprofen'),(138,'Hỗn dịch uống','100 mg/5 ml','Ống','[Giảm đau - hạ sốt - chống viêm] Hoạt chất: Ibuprofen. Nguồn: CSDL mở Tây Ninh, SĐK VD-29630-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ibuprofen'),(139,'Thuốc cốm sủi bọt','100 mg','Gói','[Giảm đau - hạ sốt - chống viêm] Hoạt chất: Ibuprofen. Nguồn: CSDL mở Tây Ninh, SĐK VD-32561-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ibuprofen'),(140,'Viên nang mềm','200 mg','Viên','[Giảm đau - hạ sốt - chống viêm] Hoạt chất: Ibuprofen. Nguồn: CSDL mở Tây Ninh, SĐK VD-28588-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ibuprofen'),(141,'Viên nén bao phim','200 mg','Viên','[Giảm đau - hạ sốt - chống viêm] Hoạt chất: Ibuprofen. Nguồn: CSDL mở Tây Ninh, SĐK VN-22073-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ibuprofen'),(142,'Viên nén bao phim','400 mg','Viên','[Giảm đau - hạ sốt - chống viêm] Hoạt chất: Ibuprofen. Nguồn: CSDL mở Tây Ninh, SĐK VN-20987-18, VD-20553-14, VD-31233-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ibuprofen'),(143,'Viên sủi bọt','200 mg','Viên','[Giảm đau - hạ sốt - chống viêm] Hoạt chất: Ibuprofen. Nguồn: CSDL mở Tây Ninh, SĐK VD-32564-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ibuprofen'),(144,'Thuốc bột uống','100 mg','Gói','[Hô hấp] Hoạt chất: Acetylcystein. Nguồn: CSDL mở Tây Ninh, SĐK VD-35587-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acetylcystein'),(145,'Viên nang cứng','200 mg','Viên','[Hô hấp] Hoạt chất: Acetylcystein. Nguồn: CSDL mở Tây Ninh, SĐK VD-22667-15, VD-33456-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acetylcystein'),(146,'Dung dịch','30 mg/10 ml','Ống','[Hô hấp] Hoạt chất: Ambroxol (tên muối: Ambroxol hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK 893100063823 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ambroxol hydroclorid'),(147,'Dung dịch uống','300 mg/80 ml','Chai','[Hô hấp] Hoạt chất: Ambroxol. Nguồn: CSDL mở Tây Ninh, SĐK VD-32180-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ambroxol'),(148,'Si rô','30 mg/5 ml','Chai','[Hô hấp] Hoạt chất: Ambroxol (tên muối: Ambroxol hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-30742-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ambroxol hydroclorid'),(149,'Siro','30 mg/5 ml','Chai','[Hô hấp] Hoạt chất: Ambroxol (tên muối: Ambroxol hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VN-22154-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ambroxol hydroclorid'),(150,'Viên nén','30 mg','Viên','[Hô hấp] Hoạt chất: Ambroxol (tên muối: Ambroxol hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VN-16748-13, 893100064023, VD-31730-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ambroxol hydroclorid'),(151,'Viên nén phân tán trong nước','30 mg','Viên','[Hô hấp] Hoạt chất: Ambroxol. Nguồn: CSDL mở Tây Ninh, SĐK VD-34035-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ambroxol'),(152,'Dung dịch','4 mg/5 ml','Chai','[Hô hấp] Hoạt chất: Bromhexin (tên muối: Bromhexin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-27220-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bromhexin hydroclorid'),(153,'Dung dịch uống','4 mg/5 ml','Chai','[Hô hấp] Hoạt chất: Bromhexin (tên muối: Bromhexin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-19310-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bromhexin hydroclorid'),(154,'Dung dịch uống','8 mg/5 ml','Ống','[Hô hấp] Hoạt chất: Bromhexin (tên muối: Bromhexin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK 893100244023 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bromhexin hydroclorid'),(155,'Siro uống','4 mg/5 ml','Gói','[Hô hấp] Hoạt chất: Bromhexin (tên muối: Bromhexin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-27220-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bromhexin hydroclorid'),(156,'Viên nang cứng','16 mg','Viên','[Hô hấp] Hoạt chất: Bromhexin (tên muối: Bromhexin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-30270-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bromhexin hydroclorid'),(157,'Viên nén','8 mg','Viên','[Hô hấp] Hoạt chất: Bromhexin (tên muối: Bromhexin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VN-19552-16, VD-31731-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bromhexin hydroclorid'),(158,'Hỗn dịch dùng cho khí dung','0,5 mg/2 ml','Lọ','[Hô hấp] Hoạt chất: Budesonid. Nguồn: CSDL mở Tây Ninh, SĐK VD-27835-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Budesonid'),(159,'Hỗn dịch khí dung dùng để hít','0,5 mg/ml','Ống','[Hô hấp] Hoạt chất: Budesonid. Nguồn: CSDL mở Tây Ninh, SĐK VN-21666-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Budesonid'),(160,'Bột pha hỗn dịch uống','250 mg','Gói','[Hô hấp] Hoạt chất: Carbocistein. Nguồn: CSDL mở Tây Ninh, SĐK VD-34273-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Carbocistein'),(161,'Dung dịch uống','500 mg/10 ml','Ống','[Hô hấp] Hoạt chất: Carbocistein. Nguồn: CSDL mở Tây Ninh, SĐK VD-29690-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Carbocistein'),(162,'Thuốc cốm','200 mg','Gói','[Hô hấp] Hoạt chất: Carbocistein. Nguồn: CSDL mở Tây Ninh, SĐK VD-32087-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Carbocistein'),(163,'Viên nang cứng','250 mg','Viên','[Hô hấp] Hoạt chất: Carbocistein. Nguồn: CSDL mở Tây Ninh, SĐK VD-22142-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Carbocistein'),(164,'Viên nang cứng','375 mg','Viên','[Hô hấp] Hoạt chất: Carbocistein. Nguồn: CSDL mở Tây Ninh, SĐK VD-35070-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Carbocistein'),(165,'Viên nang cứng','500 mg','Viên','[Hô hấp] Hoạt chất: Carbocistein. Nguồn: CSDL mở Tây Ninh, SĐK VD-22730-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Carbocistein'),(166,'Viên nén bao phim','750 mg','Viên','[Hô hấp] Hoạt chất: Carbocistein. Nguồn: CSDL mở Tây Ninh, SĐK VD-31668-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Carbocistein'),(167,'Viên nén','15 mg','Viên','[Hô hấp] Hoạt chất: Dextromethorphan (tên muối: Dextromethorphan hydrobromid). Nguồn: CSDL mở Tây Ninh, SĐK VD-25851-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Dextromethorphan hydrobromid'),(168,'Viên nén','30 mg','Viên','[Hô hấp] Hoạt chất: Dextromethorphan (tên muối: Dextromethorphan hydrobromid). Nguồn: CSDL mở Tây Ninh, SĐK VD-24219-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Dextromethorphan hydrobromid'),(169,'Viên nén bao phim','10 mg','Viên','[Hô hấp] Hoạt chất: Montelukast (dưới dạng montelukast natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-22319-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Montelukast'),(170,'Viên nén nhai','4 mg','Viên','[Hô hấp] Hoạt chất: Montelukast (dưới dạng Montelukast natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-26556-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Montelukast'),(171,'Viên nhai','5 mg','Viên','[Hô hấp] Hoạt chất: Montelukast (dưới dạng Montelukast natri 5,2mg). Nguồn: CSDL mở Tây Ninh, SĐK VN-22772-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Montelukast'),(172,'Dung dịch dùng cho khí dung','2,5 mg/2,5 ml','Ống','[Hô hấp] Hoạt chất: Salbutamol (dưới dạng Salbutamol sulfat). Nguồn: CSDL mở Tây Ninh, SĐK VD-21553-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Salbutamol'),(173,'Dung dịch khí dung','5 mg/2,5 ml','Ống','[Hô hấp] Hoạt chất: Salbutamol (dưới dạng salbutamol sulfat). Nguồn: CSDL mở Tây Ninh, SĐK VD-30605-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Salbutamol'),(174,'Dung dịch uống','2 mg/5 ml','Ống','[Hô hấp] Hoạt chất: Salbutamol (tên muối: Salbutamol sulfat). Nguồn: CSDL mở Tây Ninh, SĐK VD-34495-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Salbutamol sulfat'),(175,'Khí dung đã chia liều','100 mcg/liều','Bình','[Hô hấp] Hoạt chất: Salbutamol (dưới dạng Salbutamol Sulfate). Nguồn: CSDL mở Tây Ninh, SĐK VN-16442-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Salbutamol'),(176,'Viên nang','150 mg','Viên','[Kháng nấm] Hoạt chất: Fluconazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-19118-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fluconazol'),(177,'Viên nang cứng','150 mg','Viên','[Kháng nấm] Hoạt chất: Fluconazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-28483-17, VD-20723-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fluconazol'),(178,'Viên nang cứng','200 mg','Viên','[Kháng nấm] Hoạt chất: Fluconazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-32757-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fluconazol'),(179,'Viên nang cứng','100 mg','Viên','[Kháng nấm] Hoạt chất: Itraconazol. Nguồn: CSDL mở Tây Ninh, SĐK VN-19599-16, VD-22671-15, VD-33904-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Itraconazol'),(180,'Bột pha hỗn dịch uống','250 mg','Gói','[Kháng sinh] Hoạt chất: Amoxicilin. Nguồn: CSDL mở Tây Ninh, SĐK VD-31725-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Amoxicilin'),(181,'Viên nang cứng','500 mg','Viên','[Kháng sinh] Hoạt chất: Amoxicilin. Nguồn: CSDL mở Tây Ninh, SĐK VN-20228-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Amoxicilin'),(182,'Viên nén bao phim','1 g','Viên','[Kháng sinh] Hoạt chất: Amoxicilin. Nguồn: CSDL mở Tây Ninh, SĐK VD-21867-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Amoxicilin'),(183,'Viên nén bao phim','500 mg','Viên','[Kháng sinh] Hoạt chất: Amoxicilin (dưới dạng Amoxicilin Trihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-21361-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Amoxicilin'),(184,'Viên nén bao phim','875 mg','Viên','[Kháng sinh] Hoạt chất: Amoxicilin. Nguồn: CSDL mở Tây Ninh, SĐK VD-31665-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Amoxicilin'),(185,'Thuốc bột uống','250 mg/1,5 g','Gói','[Kháng sinh] Hoạt chất: Azithromycin (dưới dạng Azithromycin dihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-19693-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Azithromycin'),(186,'Viên','500 mg','Viên','[Kháng sinh] Hoạt chất: Azithromycin. Nguồn: CSDL mở Tây Ninh, SĐK VN-19590-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Azithromycin'),(187,'Viên nang cứng','250 mg','Viên','[Kháng sinh] Hoạt chất: Azithromycin (dưới dạng Azithromycin dihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-20541-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Azithromycin'),(188,'Viên nén bao phim','500 mg','Viên','[Kháng sinh] Hoạt chất: Azithromycin (dưới dạng Azithromycin dihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-26006-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Azithromycin'),(189,'Cốm pha hổn dịch uống','250 mg','Gói','[Kháng sinh] Hoạt chất: Cefadroxil. Nguồn: CSDL mở Tây Ninh, SĐK VD-21305-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefadroxil'),(190,'Viên nang cứng','500 mg','Viên','[Kháng sinh] Hoạt chất: Cefadroxil. Nguồn: CSDL mở Tây Ninh, SĐK VD-20202-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefadroxil'),(191,'Viên nén bao phim','1000 mg','Viên','[Kháng sinh] Hoạt chất: Cefadroxil. Nguồn: CSDL mở Tây Ninh, SĐK VD-34199-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefadroxil'),(192,'Thuốc bột pha hỗn dịch uống','250 mg','Gói','[Kháng sinh] Hoạt chất: Cefalexin. Nguồn: CSDL mở Tây Ninh, SĐK VD-18250-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefalexin'),(193,'Viên nang','500 mg','Viên','[Kháng sinh] Hoạt chất: Cefalexin. Nguồn: CSDL mở Tây Ninh, SĐK VD-30400-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefalexin'),(194,'Thuốc bột pha hỗn dịch uống','50 mg','Gói','[Kháng sinh] Hoạt chất: Cefixim. Nguồn: CSDL mở Tây Ninh, SĐK VD-31116-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefixim'),(195,'Thuốc bột pha hỗn dịch uống','100 mg','Gói','[Kháng sinh] Hoạt chất: Cefixim. Nguồn: CSDL mở Tây Ninh, SĐK VD-30398-18, VD-24308-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefixim'),(196,'Thuốc cốm pha hỗn dịch','50 mg','Gói','[Kháng sinh] Hoạt chất: Cefixim. Nguồn: CSDL mở Tây Ninh, SĐK VD-32525-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefixim'),(197,'Viên','200 mg','Viên','[Kháng sinh] Hoạt chất: Cefixim. Nguồn: CSDL mở Tây Ninh, SĐK VD-35939-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefixim'),(198,'Viên nang cứng','200 mg','Viên','[Kháng sinh] Hoạt chất: Cefixim. Nguồn: CSDL mở Tây Ninh, SĐK VD-30399-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefixim'),(199,'Cốm pha hỗn dịch uống','50 mg/1,5 g','Gói','[Kháng sinh] Hoạt chất: Cefpodoxim (dưới dạng Cefpodoxim proxetil). Nguồn: CSDL mở Tây Ninh, SĐK VD-28340-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefpodoxim'),(200,'Thuốc bột pha hỗn dịch uống','100 mg','Gói','[Kháng sinh] Hoạt chất: Cefpodoxim. Nguồn: CSDL mở Tây Ninh, SĐK VD-34009-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefpodoxim'),(201,'Thuốc bột pha hỗn dịch uống','480 mg/60 ml','Lọ','[Kháng sinh] Hoạt chất: Cefpodoxim. Nguồn: CSDL mở Tây Ninh, SĐK VD-31221-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefpodoxim'),(202,'Thuốc cốm pha hỗn dịch uống','100 mg','Gói','[Kháng sinh] Hoạt chất: Cefpodoxim. Nguồn: CSDL mở Tây Ninh, SĐK VD-32835-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefpodoxim'),(203,'Viên','200 mg','Viên','[Kháng sinh] Hoạt chất: Cefpodoxim. Nguồn: CSDL mở Tây Ninh, SĐK VD-27891-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefpodoxim'),(204,'Viên nang cứng','200 mg','Viên','[Kháng sinh] Hoạt chất: Cefpodoxim. Nguồn: CSDL mở Tây Ninh, SĐK VD-27892-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefpodoxim'),(205,'Viên nén bao phim','100 mg','Viên','[Kháng sinh] Hoạt chất: Cefpodoxim. Nguồn: CSDL mở Tây Ninh, SĐK VN-19874-16, VD-31674-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefpodoxim'),(206,'Viên nén bao phim','200 mg','Viên','[Kháng sinh] Hoạt chất: Cefpodoxim. Nguồn: CSDL mở Tây Ninh, SĐK VD-20481-14, VD-20866-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefpodoxim'),(207,'Bột pha hỗn dịch','125 mg','Gói','[Kháng sinh] Hoạt chất: Cefuroxim. Nguồn: CSDL mở Tây Ninh, SĐK VD-23598-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefuroxim'),(208,'Bột pha hỗn dịch uống','250 mg','Gói','[Kháng sinh] Hoạt chất: Cefuroxim. Nguồn: CSDL mở Tây Ninh, SĐK VD-23430-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefuroxim'),(209,'Viên nén bao phim','250 mg','Viên','[Kháng sinh] Hoạt chất: Cefuroxim (dưới dạng Cefuroxim axetil). Nguồn: CSDL mở Tây Ninh, SĐK VD-26779-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefuroxim'),(210,'Viên nén bao phim','500 mg','Viên','[Kháng sinh] Hoạt chất: Cefuroxim (dưới dạng Cefuroxim axetil). Nguồn: CSDL mở Tây Ninh, SĐK VD-27836-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Cefuroxim'),(211,'Dung dịch nhỏ mắt','0,3%/5 ml','Lọ','[Kháng sinh] Hoạt chất: Ciprofloxacin. Nguồn: CSDL mở Tây Ninh, SĐK VD-22941-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ciprofloxacin'),(212,'Dung dịch nhỏ mắt','3 mg/ml','Lọ','[Kháng sinh] Hoạt chất: Ciprofloxacin (dưới dạng Ciprofloxacin hydroclorid monohydrat). Nguồn: CSDL mở Tây Ninh, SĐK VN-21094-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ciprofloxacin'),(213,'Viên nén bao phim','500 mg','Viên','[Kháng sinh] Hoạt chất: Ciprofloxacin (dưới dạng Ciprofloxacin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-20549-14, VD-30407-18, VD-32956-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ciprofloxacin'),(214,'Viên nén bao phim','250 mg','Viên','[Kháng sinh] Hoạt chất: Clarithromycin. Nguồn: CSDL mở Tây Ninh, SĐK VD-27560-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clarithromycin'),(215,'Viên nén bao phim','500 mg','Viên','[Kháng sinh] Hoạt chất: Clarithromycin. Nguồn: CSDL mở Tây Ninh, SĐK VN-23174-22, VD-33368-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clarithromycin'),(216,'Viên nang cứng','150 mg','Viên','[Kháng sinh] Hoạt chất: Clindamycin (dưới dạng Clindamycin HCl). Nguồn: CSDL mở Tây Ninh, SĐK VD-24560-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clindamycin'),(217,'Viên nang cứng','300 mg','Viên','[Kháng sinh] Hoạt chất: Clindamycin. Nguồn: CSDL mở Tây Ninh, SĐK VD-35793-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Clindamycin'),(218,'Viên nang cứng','100 mg','Viên','[Kháng sinh] Hoạt chất: Doxycyclin (dưới dạng Doxycyclin hyclat). Nguồn: CSDL mở Tây Ninh, SĐK VD-28382-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Doxycyclin'),(219,'Viên nén dài bao phim','500 mg','Viên','[Kháng sinh] Hoạt chất: Erythromycin. Nguồn: CSDL mở Tây Ninh, SĐK VD-18220-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Erythromycin'),(220,'Dung dịch nhỏ mắt','5 mg/ml','Lọ','[Kháng sinh] Hoạt chất: Levofloxacin. Nguồn: CSDL mở Tây Ninh, SĐK VN-22750-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levofloxacin'),(221,'Dung dịch nhỏ mắt','75 mg/5 ml','Lọ','[Kháng sinh] Hoạt chất: Levofloxacin (tên muối: Levofloxacin hydrat). Nguồn: CSDL mở Tây Ninh, SĐK VN-20214-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levofloxacin hydrat'),(222,'Viên nén bao phim','250 mg','Viên','[Kháng sinh] Hoạt chất: Levofloxacin (dưới dạng Levofloxacin hemihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-29290-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levofloxacin'),(223,'Viên nén bao phim','500 mg','Viên','[Kháng sinh] Hoạt chất: Levofloxacin (dưới dạng Levofloxacin hemihydrat 512,46mg). Nguồn: CSDL mở Tây Ninh, SĐK VD-33460-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Levofloxacin'),(224,'Gel bôi da','1%/15 g','Tuýp','[Kháng sinh] Hoạt chất: Metronidazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-28279-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metronidazol'),(225,'Viên nén','250 mg','Viên','[Kháng sinh] Hoạt chất: Metronidazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-22175-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metronidazol'),(226,'Viên nén','400 mg','Viên','[Kháng sinh] Hoạt chất: Metronidazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-31777-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metronidazol'),(227,'Dung dịch nhỏ mắt','15 mg/5 ml','Lọ','[Kháng sinh] Hoạt chất: Ofloxacin. Nguồn: CSDL mở Tây Ninh, SĐK VD-23602-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ofloxacin'),(228,'Viên nén bao phim','200 mg','Viên','[Kháng sinh] Hoạt chất: Ofloxacin. Nguồn: CSDL mở Tây Ninh, SĐK VD-24706-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ofloxacin'),(229,'Viên nén bao phim','300 mg','Viên','[Kháng sinh] Hoạt chất: Ofloxacin. Nguồn: CSDL mở Tây Ninh, SĐK VD-33117-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ofloxacin'),(230,'Kem bôi da','5%','Tuýp','[Kháng virus] Hoạt chất: Aciclovir. Nguồn: CSDL mở Tây Ninh, SĐK VD-24956-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Aciclovir'),(231,'Thuốc tra mắt','3%','Tuýp','[Kháng virus] Hoạt chất: Aciclovir. Nguồn: CSDL mở Tây Ninh, SĐK VD-27017-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Aciclovir'),(232,'Viên nang cứng','800 mg','Viên','[Kháng virus] Hoạt chất: Aciclovir. Nguồn: CSDL mở Tây Ninh, SĐK VD-30030-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Aciclovir'),(233,'Viên nén','200 mg','Viên','[Kháng virus] Hoạt chất: Aciclovir. Nguồn: CSDL mở Tây Ninh, SĐK VD-22934-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Aciclovir'),(234,'Viên nén','400 mg','Viên','[Kháng virus] Hoạt chất: Aciclovir. Nguồn: CSDL mở Tây Ninh, SĐK VD-33369-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Aciclovir'),(235,'Viên nén','800 mg','Viên','[Kháng virus] Hoạt chất: Aciclovir. Nguồn: CSDL mở Tây Ninh, SĐK VD-35015-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Aciclovir'),(236,'Hỗn dịch xịt mũi','27,5 mcg/liều xịt','Bình','[Mắt - tai - mũi - họng] Hoạt chất: Fluticason (tên muối: Fluticason furoat). Nguồn: CSDL mở Tây Ninh, SĐK VN-21418-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fluticason furoat'),(237,'Dung dịch thuốc nhỏ mắt, mũi','0,9%/10 ml','Lọ','[Mắt - tai - mũi - họng] Hoạt chất: Natri clorid. Nguồn: CSDL mở Tây Ninh, SĐK VD-29295-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Natri clorid'),(238,'Dung dịch xịt mũi','0,45 g/50 ml','Lọ','[Mắt - tai - mũi - họng] Hoạt chất: Natri clorid. Nguồn: CSDL mở Tây Ninh, SĐK 893100093123 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Natri clorid'),(239,'Dung dịch nhỏ mắt','0,3%','Lọ','[Mắt - tai - mũi - họng] Hoạt chất: Tobramycin. Nguồn: CSDL mở Tây Ninh, SĐK VN-21787-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Tobramycin'),(240,'Dung dịch nhỏ mắt','15 mg/5 ml','Lọ','[Mắt - tai - mũi - họng] Hoạt chất: Tobramycin. Nguồn: CSDL mở Tây Ninh, SĐK VN-19519-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Tobramycin'),(241,'Thuốc nhỏ mắt','15 mg/5 ml','Lọ','[Mắt - tai - mũi - họng] Hoạt chất: Tobramycin (dưới dạng Tobramycin sulfat). Nguồn: CSDL mở Tây Ninh, SĐK VD-27954-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Tobramycin'),(242,'Dung dịch nhỏ mũi','0,1%','Lọ','[Mắt - tai - mũi - họng] Hoạt chất: Xylometazolin. Nguồn: CSDL mở Tây Ninh, SĐK VN-19370-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Xylometazolin'),(243,'Viên nang mềm','10 mg','Viên','[Mỡ máu] Hoạt chất: Atorvastatin. Nguồn: CSDL mở Tây Ninh, SĐK VD-21743-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atorvastatin'),(244,'Viên nén','10 mg','Viên','[Mỡ máu] Hoạt chất: Atorvastatin (dưới dạng Atorvastatin calcium). Nguồn: CSDL mở Tây Ninh, SĐK VD-21312-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atorvastatin'),(245,'Viên nén','20 mg','Viên','[Mỡ máu] Hoạt chất: Atorvastatin (dưới dạng Atorvastatin calcium). Nguồn: CSDL mở Tây Ninh, SĐK VD-29524-18, VD-21313-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atorvastatin'),(246,'Viên nén bao phim','10 mg','Viên','[Mỡ máu] Hoạt chất: Atorvastatin. Nguồn: CSDL mở Tây Ninh, SĐK VD-35559-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atorvastatin'),(247,'Viên nén bao phim','20 mg','Viên','[Mỡ máu] Hoạt chất: Atorvastatin. Nguồn: CSDL mở Tây Ninh, SĐK VD-24004-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atorvastatin'),(248,'Viên nén bao phim','30 mg','Viên','[Mỡ máu] Hoạt chất: Atorvastatin. Nguồn: CSDL mở Tây Ninh, SĐK VD3-40-20H (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atorvastatin'),(249,'Viên nén bao phim','40 mg','Viên','[Mỡ máu] Hoạt chất: Atorvastatin (dưới dạng Atorvastatin calci). Nguồn: CSDL mở Tây Ninh, SĐK VN-20475-17, VD-28487-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atorvastatin'),(250,'Viên nang','300 mg','Viên','[Mỡ máu] Hoạt chất: Fenofibrat. Nguồn: CSDL mở Tây Ninh, SĐK VD-13319-10 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fenofibrat'),(251,'Viên nang cứng','100 mg','Viên','[Mỡ máu] Hoạt chất: Fenofibrat. Nguồn: CSDL mở Tây Ninh, SĐK VD-35392-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fenofibrat'),(252,'Viên nang cứng','200 mg','Viên','[Mỡ máu] Hoạt chất: Fenofibrat. Nguồn: CSDL mở Tây Ninh, SĐK VD-29839-18, VD-19502-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fenofibrat'),(253,'Viên nang cứng','300 mg','Viên','[Mỡ máu] Hoạt chất: Fenofibrat. Nguồn: CSDL mở Tây Ninh, SĐK VD-23652-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fenofibrat'),(254,'Viên nén bao phim','145 mg','Viên','[Mỡ máu] Hoạt chất: Fenofibrat. Nguồn: CSDL mở Tây Ninh, SĐK VD-34478-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fenofibrat'),(255,'Viên nén bao phim','160 mg','Viên','[Mỡ máu] Hoạt chất: Fenofibrat. Nguồn: CSDL mở Tây Ninh, SĐK VD-29662-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Fenofibrat'),(256,'Viên nén bao phim','5 mg','Viên','[Mỡ máu] Hoạt chất: Rosuvastatin (dưới dạng Rosuvastatin calcium). Nguồn: CSDL mở Tây Ninh, SĐK VN-21692-19, VD-35417-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Rosuvastatin'),(257,'Viên nén bao phim','10 mg','Viên','[Mỡ máu] Hoạt chất: Rosuvastatin. Nguồn: CSDL mở Tây Ninh, SĐK VD-35415-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Rosuvastatin'),(258,'Viên nén bao phim','20 mg','Viên','[Mỡ máu] Hoạt chất: Rosuvastatin (dưới dạng Rosuvastatin calci). Nguồn: CSDL mở Tây Ninh, SĐK VD-33287-19, VD-35416-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Rosuvastatin'),(259,'Viên nén bao phim','10 mg','Viên','[Mỡ máu] Hoạt chất: Simvastatin. Nguồn: CSDL mở Tây Ninh, SĐK VD-21317-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Simvastatin'),(260,'Viên nén bao phim','20 mg','Viên','[Mỡ máu] Hoạt chất: Simvastatin. Nguồn: CSDL mở Tây Ninh, SĐK VD-25275-16, VD-35654-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Simvastatin'),(261,'Viên nén bao phim','40 mg','Viên','[Mỡ máu] Hoạt chất: Simvastatin. Nguồn: CSDL mở Tây Ninh, SĐK VN-21877-19, VD-35519-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Simvastatin'),(262,'Thuốc cốm dùng ngoài','25.000 UI','Gói','[Phụ khoa] Hoạt chất: Nystatin. Nguồn: CSDL mở Tây Ninh, SĐK VD-25258-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Nystatin'),(263,'Viên bao đường','500.000 IU','Viên','[Phụ khoa] Hoạt chất: Nystatin. Nguồn: CSDL mở Tây Ninh, SĐK VD-24878-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Nystatin'),(264,'Viên nang cứng','24 mg','Viên','[Thần kinh] Hoạt chất: Betahistin. Nguồn: CSDL mở Tây Ninh, SĐK VD-32774-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Betahistin'),(265,'Viên nén','8 mg','Viên','[Thần kinh] Hoạt chất: Betahistin (tên muối: Betahistin dihydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-29119-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Betahistin dihydroclorid'),(266,'Viên nén','24 mg','Viên','[Thần kinh] Hoạt chất: Betahistin (tên muối: Betahistin dihydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VN-21651-19, VD-30339-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Betahistin dihydroclorid'),(267,'Viên nang cứng','5 mg','Viên','[Thần kinh] Hoạt chất: Flunarizin (dưới dạng flunarizin dihydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-25479-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Flunarizin'),(268,'Viên nén','5 mg','Viên','[Thần kinh] Hoạt chất: Flunarizin. Nguồn: CSDL mở Tây Ninh, SĐK VD-28991-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Flunarizin'),(269,'Viên nén','10 mg','Viên','[Thần kinh] Hoạt chất: Flunarizin. Nguồn: CSDL mở Tây Ninh, SĐK VD-24224-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Flunarizin'),(270,'Hỗn dịch uống','300 mg/6 ml','Ống','[Thần kinh] Hoạt chất: Gabapentin. Nguồn: CSDL mở Tây Ninh, SĐK VD-31489-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gabapentin'),(271,'Viên nang','100 mg','Viên','[Thần kinh] Hoạt chất: Gabapentin. Nguồn: CSDL mở Tây Ninh, SĐK VN-9825-10 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gabapentin'),(272,'Viên nang','400 mg','Viên','[Thần kinh] Hoạt chất: Gabapentin. Nguồn: CSDL mở Tây Ninh, SĐK VD-14150-11 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gabapentin'),(273,'Viên nang cứng','300 mg','Viên','[Thần kinh] Hoạt chất: Gabapentin. Nguồn: CSDL mở Tây Ninh, SĐK VN-17714-14, VD-23441-15, VD-26056-17, VD-22908-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gabapentin'),(274,'Viên nén bao phim','400 mg','Viên','[Thần kinh] Hoạt chất: Gabapentin. Nguồn: CSDL mở Tây Ninh, SĐK VD-24848-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gabapentin'),(275,'Viên nén bao phim','600 mg','Viên','[Thần kinh] Hoạt chất: Gabapentin. Nguồn: CSDL mở Tây Ninh, SĐK VD-25003-16, VD-27886-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Gabapentin'),(276,'Dung dịch uống','400 mg/8 ml','Ống','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VD-25760-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(277,'Dung dịch uống','400 mg/10 ml','Gói','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VD-25626-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(278,'Siro','1200 mg/5 ml','Ống','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VD-34327-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(279,'Viên hòa tan nhanh','800 mg','Viên','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VD-33595-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(280,'Viên nang','400 mg','Viên','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VD-16393-12 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(281,'Viên nang cứng','400 mg','Viên','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VN-15827-12, VD-25094-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(282,'Viên nang cứng','800 mg','Viên','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VD-20985-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(283,'Viên nén bao phim','400 mg','Viên','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VD-30533-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(284,'Viên nén bao phim','800 mg','Viên','[Thần kinh] Hoạt chất: Piracetam. Nguồn: CSDL mở Tây Ninh, SĐK VD-34693-20, VD-25115-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Piracetam'),(285,'Viên nang','150 mg','Viên','[Thần kinh] Hoạt chất: Pregabalin. Nguồn: CSDL mở Tây Ninh, SĐK VD-30107-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Pregabalin'),(286,'Viên nang cứng','75 mg','Viên','[Thần kinh] Hoạt chất: Pregabalin. Nguồn: CSDL mở Tây Ninh, SĐK VD-25975-16, VD-34763-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Pregabalin'),(287,'Viên nang cứng','100 mg','Viên','[Thần kinh] Hoạt chất: Pregabalin. Nguồn: CSDL mở Tây Ninh, SĐK VN-22828-21, VN-19975-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Pregabalin'),(288,'Viên nang cứng','150 mg','Viên','[Thần kinh] Hoạt chất: Pregabalin. Nguồn: CSDL mở Tây Ninh, SĐK VN-22829-21, VD-19655-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Pregabalin'),(289,'Viên nang cứng','300 mg','Viên','[Thần kinh] Hoạt chất: Pregabalin. Nguồn: CSDL mở Tây Ninh, SĐK VD-35679-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Pregabalin'),(290,'Viên nang cứng (xanh -xanh)','120 mg','Viên','[Tiêu hóa] Hoạt chất: Alverin (tên muối: Alverin citrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-30390-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Alverin citrat'),(291,'Viên nén','40 mg','Viên','[Tiêu hóa] Hoạt chất: Alverin (tên muối: Alverin citrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-17379-12 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Alverin citrat'),(292,'Viên nén bao phim','60 mg','Viên','[Tiêu hóa] Hoạt chất: Alverin (tên muối: Alverin citrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-31063-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Alverin citrat'),(293,'Viên nén phân tán','60 mg','Viên','[Tiêu hóa] Hoạt chất: Alverin (tên muối: Alverin citrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-32188-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Alverin citrat'),(294,'Viên nén bao phim tan trong ruột','5 mg','Viên','[Tiêu hóa] Hoạt chất: Bisacodyl. Nguồn: CSDL mở Tây Ninh, SĐK VD-21129-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bisacodyl'),(295,'Hỗn dịch uống','5 mg/5 ml','Chai','[Tiêu hóa] Hoạt chất: Domperidon. Nguồn: CSDL mở Tây Ninh, SĐK VD-26743-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Domperidon'),(296,'Hỗn dịch uống','10 mg/10 ml','Gói','[Tiêu hóa] Hoạt chất: Domperidon. Nguồn: CSDL mở Tây Ninh, SĐK VD-30933-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Domperidon'),(297,'Viên nang cứng','20 mg','Viên','[Tiêu hóa] Hoạt chất: Domperidon (dưới dạng Domperidon maleat). Nguồn: CSDL mở Tây Ninh, SĐK VD-32978-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Domperidon'),(298,'Viên nén','10 mg','Viên','[Tiêu hóa] Hoạt chất: Domperidon (dưới dạng Domperidon maleate). Nguồn: CSDL mở Tây Ninh, SĐK 560110011423, VD-28972-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Domperidon'),(299,'Viên nang cứng','80 mg','Viên','[Tiêu hóa] Hoạt chất: Drotaverin (tên muối: Drotaverin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-24189-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Drotaverin hydroclorid'),(300,'Viên nén','40 mg','Viên','[Tiêu hóa] Hoạt chất: Drotaverin (tên muối: Drotaverin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-29354-18, VD-25706-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Drotaverin hydroclorid'),(301,'Viên nén','80 mg','Viên','[Tiêu hóa] Hoạt chất: Drotaverin (tên muối: Drotaverin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VN-18876-15, VD-24789-16, VD-25169-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Drotaverin hydroclorid'),(302,'Viên nén bao phim','40 mg','Viên','[Tiêu hóa] Hoạt chất: Drotaverin (tên muối: Drotaverin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-25771-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Drotaverin hydroclorid'),(303,'Viên bao phim tan trong ruột','40 mg','Viên','[Tiêu hóa] Hoạt chất: Esomeprazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-34283-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Esomeprazol'),(304,'Viên nang cứng','20 mg','Viên','[Tiêu hóa] Hoạt chất: Esomeprazol (dưới dạng Esomeprazol (magnesi dihydrat) vi hạt 22%). Nguồn: CSDL mở Tây Ninh, SĐK VD-22345-15, VD-21927-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Esomeprazol'),(305,'Viên nang cứng','40 mg','Viên','[Tiêu hóa] Hoạt chất: Esomeprazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-22670-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Esomeprazol'),(306,'Viên nang kháng acid dạ dày','40 mg','Viên','[Tiêu hóa] Hoạt chất: Esomeprazol. Nguồn: CSDL mở Tây Ninh, SĐK VN-21711-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Esomeprazol'),(307,'Cốm pha hỗn dịch','20 mg','Gói','[Tiêu hóa] Hoạt chất: Famotidin. Nguồn: CSDL mở Tây Ninh, SĐK VD-34126-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Famotidin'),(308,'Hổn dịch uống','40 mg/5 ml','Gói','[Tiêu hóa] Hoạt chất: Famotidin. Nguồn: CSDL mở Tây Ninh, SĐK VD-35535-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Famotidin'),(309,'Viên nén bao phim','40 mg','Viên','[Tiêu hóa] Hoạt chất: Famotidin. Nguồn: CSDL mở Tây Ninh, SĐK VN-20054-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Famotidin'),(310,'Dung dịch uống','10 g/15 ml','Gói','[Tiêu hóa] Hoạt chất: Lactulose. Nguồn: CSDL mở Tây Ninh, SĐK VN-20896-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Lactulose'),(311,'Viên nang','15 mg','Viên','[Tiêu hóa] Hoạt chất: Lansoprazol. Nguồn: CSDL mở Tây Ninh, SĐK 893110244323 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Lansoprazol'),(312,'Viên nang bao tan trong ruột','15 mg','Viên','[Tiêu hóa] Hoạt chất: Lansoprazol. Nguồn: CSDL mở Tây Ninh, SĐK VN-21360-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Lansoprazol'),(313,'Viên nang cứng','30 mg','Viên','[Tiêu hóa] Hoạt chất: Lansoprazol. Nguồn: CSDL mở Tây Ninh, SĐK VN-18275-14, VD-21532-14, VD-21314-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Lansoprazol'),(314,'Viên nén phân tán','2 mg','Viên','[Tiêu hóa] Hoạt chất: Loperamid. Nguồn: CSDL mở Tây Ninh, SĐK VD-31065-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Loperamid'),(315,'Viên nang cứng giải phóng kéo dài','200 mg','Viên','[Tiêu hóa] Hoạt chất: Mebeverin (tên muối: Mebeverin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VN-21652-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Mebeverin hydroclorid'),(316,'Viên nén bao phim','135 mg','Viên','[Tiêu hóa] Hoạt chất: Mebeverin (tên muối: Mebeverin hydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-21678-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Mebeverin hydroclorid'),(317,'Viên nang cứng chứa vi hạt bao tan trong ruột','40 mg','Viên','[Tiêu hóa] Hoạt chất: Omeprazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-30641-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Omeprazol'),(318,'Dung dịch uống','4 mg/5 ml','Ống','[Tiêu hóa] Hoạt chất: Ondansetron (dưới dạng Ondansetron hydrochlorid dihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-27828-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ondansetron'),(319,'Viên nén bao phim','8 mg','Viên','[Tiêu hóa] Hoạt chất: Ondansetron. Nguồn: CSDL mở Tây Ninh, SĐK VN-17006-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Ondansetron'),(320,'Viên nang cứng chứa pellet bao tan trong ruột','20 mg','Viên','[Tiêu hóa] Hoạt chất: Pantoprazol. Nguồn: CSDL mở Tây Ninh, SĐK VD-13226-10 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Pantoprazol'),(321,'Viên nén bao phim tan trong ruột','20 mg','Viên','[Tiêu hóa] Hoạt chất: Pantoprazol (dạng natri sesquihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-18534-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Pantoprazol'),(322,'Viên nén bao phim tan trong ruột','40 mg','Viên','[Tiêu hóa] Hoạt chất: Pantoprazol (dưới dạng Pantoprazol natri sesquihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-20248-13, VD-24710-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Pantoprazol'),(323,'Viên bao tan trong ruột','10 mg','Viên','[Tiêu hóa] Hoạt chất: Rabeprazol (tên muối: Rabeprazol natri). Nguồn: CSDL mở Tây Ninh, SĐK 893110231223 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Rabeprazol natri'),(324,'Viên nén bao phim tan trong ruột','20 mg','Viên','[Tiêu hóa] Hoạt chất: Rabeprazol (tên muối: Rabeprazol natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-35672-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Rabeprazol natri'),(325,'Viên nén bao tan trong ruột','20 mg','Viên','[Tiêu hóa] Hoạt chất: Rabeprazol (tên muối: Rabeprazol natri). Nguồn: CSDL mở Tây Ninh, SĐK VD-28574-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Rabeprazol natri'),(326,'Viên nén bao tan trong ruột','40 mg','Viên','[Tiêu hóa] Hoạt chất: Rabeprazol. Nguồn: CSDL mở Tây Ninh, SĐK VN-19733-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Rabeprazol'),(327,'Viên nén kháng dịch vị','20 mg','Viên','[Tiêu hóa] Hoạt chất: Rabeprazol (tên muối: Rabeprazol natri). Nguồn: CSDL mở Tây Ninh, SĐK VN-21085-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Rabeprazol natri'),(328,'Bột uống','30 mg','Gói','[Tiêu hóa] Hoạt chất: Racecadotril. Nguồn: CSDL mở Tây Ninh, SĐK VN-21165-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Racecadotril'),(329,'Thuốc bột uống','10 mg','Gói','[Tiêu hóa] Hoạt chất: Racecadotril. Nguồn: CSDL mở Tây Ninh, SĐK VN-21164-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Racecadotril'),(330,'Viên nén phân tán','10 mg','Viên','[Tiêu hóa] Hoạt chất: Racecadotril. Nguồn: CSDL mở Tây Ninh, SĐK VD-27715-1 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Racecadotril'),(331,'Viên nén phân tán','30 mg','Viên','[Tiêu hóa] Hoạt chất: Racecadotril. Nguồn: CSDL mở Tây Ninh, SĐK VD-27717-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Racecadotril'),(332,'Hỗn dịch uống','20 mg/0,3 ml','Chai','[Tiêu hóa] Hoạt chất: Simethicon. Nguồn: CSDL mở Tây Ninh, SĐK VD-27681-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Simethicon'),(333,'Nhũ dịch uống','40 mg/ml','Lọ','[Tiêu hóa] Hoạt chất: Simethicon. Nguồn: CSDL mở Tây Ninh, SĐK VN-22001-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Simethicon'),(334,'Viên nén nhai','80 mg','Viên','[Tiêu hóa] Hoạt chất: Simethicon. Nguồn: CSDL mở Tây Ninh, SĐK VD-27921-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Simethicon'),(335,'Hỗn dịch uống','1 g','Gói','[Tiêu hóa] Hoạt chất: Sucralfat. Nguồn: CSDL mở Tây Ninh, SĐK VN-22473-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Sucralfat'),(336,'Hỗn dịch uống','1 g/15 ml','Gói','[Tiêu hóa] Hoạt chất: Sucralfat. Nguồn: CSDL mở Tây Ninh, SĐK VD-34129-20 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Sucralfat'),(337,'Hỗn dịch uống','1500 mg','Gói','[Tiêu hóa] Hoạt chất: Sucralfat. Nguồn: CSDL mở Tây Ninh, SĐK VD-23645-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Sucralfat'),(338,'Hỗn dịch uống','2000 mg','Gói','[Tiêu hóa] Hoạt chất: Sucralfat. Nguồn: CSDL mở Tây Ninh, SĐK VD-30103-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Sucralfat'),(339,'Viên nén','1 g','Viên','[Tiêu hóa] Hoạt chất: Sucralfat. Nguồn: CSDL mở Tây Ninh, SĐK VD-29187-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Sucralfat'),(340,'Bột pha hỗn dịch uống','24 mg','Gói','[Tiêu hóa] Hoạt chất: Trimebutin (tên muối: Trimebutin maleat). Nguồn: CSDL mở Tây Ninh, SĐK VD-19304-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Trimebutin maleat'),(341,'Viên nén','100 mg','Viên','[Tiêu hóa] Hoạt chất: Trimebutin (tên muối: Trimebutin maleat). Nguồn: CSDL mở Tây Ninh, SĐK VD-31062-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Trimebutin maleat'),(342,'Viên nén bao phim','200 mg','Viên','[Tiêu hóa] Hoạt chất: Trimebutin (tên muối: Trimebutin maleat). Nguồn: CSDL mở Tây Ninh, SĐK VD-13753-11 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Trimebutin maleat'),(343,'Viên nang cứng','5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Amlodipin (dưới dạng Amlodipin besilat). Nguồn: CSDL mở Tây Ninh, SĐK VD-35557-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Amlodipin'),(344,'Viên nang cứng','10 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Amlodipin (dưới dạng Amlodipin besilat). Nguồn: CSDL mở Tây Ninh, SĐK VD-35986-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Amlodipin'),(345,'Viên nén','5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Amlodipin (dưới dạng Amlodipin besylat). Nguồn: CSDL mở Tây Ninh, SĐK VD-20761-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Amlodipin'),(346,'Viên','50 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Atenolol. Nguồn: CSDL mở Tây Ninh, SĐK VD-23232-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atenolol'),(347,'Viên nén','50 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Atenolol. Nguồn: CSDL mở Tây Ninh, SĐK VD-24704-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atenolol'),(348,'Viên nén','100 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Atenolol. Nguồn: CSDL mở Tây Ninh, SĐK VD-23231-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atenolol'),(349,'Viên nén bao phim','50 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Atenolol. Nguồn: CSDL mở Tây Ninh, SĐK VD-24622-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Atenolol'),(350,'Viên nén','2,5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Bisoprolol (tên muối: Bisoprolol fumarat). Nguồn: CSDL mở Tây Ninh, SĐK VN-18126-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bisoprolol fumarat'),(351,'Viên nén bao phim','2,5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Bisoprolol (tên muối: Bisoprolol fumarat). Nguồn: CSDL mở Tây Ninh, SĐK VD-35788-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bisoprolol fumarat'),(352,'Viên nén bao phim','5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Bisoprolol (tên muối: Bisoprolol fumarat). Nguồn: CSDL mở Tây Ninh, SĐK VN-22178-19, VD-22474-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bisoprolol fumarat'),(353,'Viên nén tròn bao phim','2,5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Bisoprolol. Nguồn: CSDL mở Tây Ninh, SĐK 893110103223 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Bisoprolol'),(354,'Viên nén','25 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Captopril. Nguồn: CSDL mở Tây Ninh, SĐK VN-15828-12, VD-24114-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Captopril'),(355,'Viên nén','50 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Captopril. Nguồn: CSDL mở Tây Ninh, SĐK VD-35031-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Captopril'),(356,'Viên nang cứng','5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Enalapril (tên muối: Enalapril maleat). Nguồn: CSDL mở Tây Ninh, SĐK VD-29565-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Enalapril maleat'),(357,'Viên nang cứng','10 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Enalapril. Nguồn: CSDL mở Tây Ninh, SĐK VD-21852-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Enalapril'),(358,'Viên nén','5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Enalapril (tên muối: Enalapril maleat). Nguồn: CSDL mở Tây Ninh, SĐK VD-31563-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Enalapril maleat'),(359,'Viên nén','10 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Enalapril. Nguồn: CSDL mở Tây Ninh, SĐK VN-23184-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Enalapril'),(360,'Viên nén','40 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Furosemid. Nguồn: CSDL mở Tây Ninh, SĐK VD-27744-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Furosemid'),(361,'Viên nén','25 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Hydroclorothiazid. Nguồn: CSDL mở Tây Ninh, SĐK VD-31647-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Hydroclorothiazid'),(362,'Viên nén','150 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Irbesartan. Nguồn: CSDL mở Tây Ninh, SĐK VD-24671-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Irbesartan'),(363,'Viên nén bao phim','75 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Irbesartan. Nguồn: CSDL mở Tây Ninh, SĐK VD-28034-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Irbesartan'),(364,'Viên nén bao phim','150 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Irbesartan. Nguồn: CSDL mở Tây Ninh, SĐK VD-23489-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Irbesartan'),(365,'Viên nén bao phim','300 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Irbesartan. Nguồn: CSDL mở Tây Ninh, SĐK VN-22391-19, VD-18533-13, VD-25125-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Irbesartan'),(366,'Viên nén phân tán','100 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Irbesartan. Nguồn: CSDL mở Tây Ninh, SĐK VD-35223-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Irbesartan'),(367,'Viên nén tác dụng kéo dài','150 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Irbesartan. Nguồn: CSDL mở Tây Ninh, SĐK VD-7792-09 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Irbesartan'),(368,'Viên','20 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Lisinopril. Nguồn: CSDL mở Tây Ninh, SĐK VN-21369-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Lisinopril'),(369,'Viên nén','5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Lisinopril. Nguồn: CSDL mở Tây Ninh, SĐK VN-21215-18, VD-22672-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Lisinopril'),(370,'Viên nén','10 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Lisinopril (dưới dạng lisinopril dihydrat). Nguồn: CSDL mở Tây Ninh, SĐK VD-21533-14, VD-29121-18, VD-26417-17, VD-26721-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Lisinopril'),(371,'Viên nén bao phim','12,5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Losartan (tên muối: Losartan kali). Nguồn: CSDL mở Tây Ninh, SĐK VD-27745-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Losartan kali'),(372,'Viên nén bao phim','25 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Losartan (tên muối: Losartan kali). Nguồn: CSDL mở Tây Ninh, SĐK VD-35372-21, 893110216123 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Losartan kali'),(373,'Viên nén bao phim','50 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Losartan (tên muối: Losartan kali). Nguồn: CSDL mở Tây Ninh, SĐK VD-22912-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Losartan kali'),(374,'Viên nén bao phim','100 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Losartan (tên muối: Losartan kali). Nguồn: CSDL mở Tây Ninh, SĐK VD-23973-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Losartan kali'),(375,'Viên nén','25 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Metoprolol (tên muối: Metoprolol tartrat). Nguồn: CSDL mở Tây Ninh, SĐK VN-21529-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metoprolol tartrat'),(376,'Viên nén','50 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Metoprolol (tên muối: Metoprolol tartrat). Nguồn: CSDL mở Tây Ninh, SĐK VN-21530-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Metoprolol tartrat'),(377,'Viên nén bao phim','10 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Nifedipin. Nguồn: CSDL mở Tây Ninh, SĐK VD-22524-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Nifedipin'),(378,'Viên nén bao phim tác dụng kéo dài','20 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Nifedipin. Nguồn: CSDL mở Tây Ninh, SĐK VD-24568-16, VD-32593-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Nifedipin'),(379,'Viên nén bao phim tác dụng kéo dài','30 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Nifedipin. Nguồn: CSDL mở Tây Ninh, SĐK VN-19669-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Nifedipin'),(380,'Viên nén','4 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Perindopril (tên muối: Perindopril erbumin). Nguồn: CSDL mở Tây Ninh, SĐK VD-18905-13, VD-27754-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Perindopril erbumin'),(381,'Viên nén','5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Perindopril (tên muối: Perindopril arginin). Nguồn: CSDL mở Tây Ninh, SĐK VD-25237-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Perindopril arginin'),(382,'Viên nén','8 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Perindopril. Nguồn: CSDL mở Tây Ninh, SĐK VD-35413-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Perindopril'),(383,'Viên nén bao phim','5 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Perindopril (tên muối: Perindopril arginin). Nguồn: CSDL mở Tây Ninh, SĐK VD-33529-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Perindopril arginin'),(384,'Viên nén bao phim','8 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Perindopril (tên muối: Perindopril erbumin). Nguồn: CSDL mở Tây Ninh, SĐK VD-24274-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Perindopril erbumin'),(385,'Viên nén','50 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Spironolacton. Nguồn: CSDL mở Tây Ninh, SĐK 893110058823 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Spironolacton'),(386,'Viên nén bao phim','25 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Spironolacton. Nguồn: CSDL mở Tây Ninh, SĐK VD-25261-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Spironolacton'),(387,'Viên nén bao phim','50 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Spironolacton. Nguồn: CSDL mở Tây Ninh, SĐK VD-25262-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Spironolacton'),(388,'Viên nén','40 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Telmisartan. Nguồn: CSDL mở Tây Ninh, SĐK VD-35197-21 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Telmisartan'),(389,'Viên nén','80 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Telmisartan. Nguồn: CSDL mở Tây Ninh, SĐK VN-20617-17, 890110069823 (VN-19024-15), VD-20874-14 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Telmisartan'),(390,'Viên nén bao phim','40 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Telmisartan. Nguồn: CSDL mở Tây Ninh, SĐK VD-23008-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Telmisartan'),(391,'Viên','20 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Trimetazidin. Nguồn: CSDL mở Tây Ninh, SĐK VN-21630-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Trimetazidin'),(392,'Viên nang cứng giải phóng kéo dài','80 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Trimetazidin. Nguồn: CSDL mở Tây Ninh, SĐK VN3-389-22 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Trimetazidin'),(393,'Viên nén bao phim','20 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Trimetazidin. Nguồn: CSDL mở Tây Ninh, SĐK VD-25935-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Trimetazidin'),(394,'Viên nén bao phim giải phóng biến đổi','35 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Trimetazidin (tên muối: Trimetazidin dihydroclorid). Nguồn: CSDL mở Tây Ninh, SĐK VD-27571-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Trimetazidin dihydroclorid'),(395,'Viên nén giải phóng chậm','35 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Trimetazidin. Nguồn: CSDL mở Tây Ninh, SĐK 590110080523 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Trimetazidin'),(396,'Viên nén bao phim','80 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Valsartan. Nguồn: CSDL mở Tây Ninh, SĐK 893110063123 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Valsartan'),(397,'Viên nén bao phim','160 mg','Viên','[Tim mạch - huyết áp] Hoạt chất: Valsartan. Nguồn: CSDL mở Tây Ninh, SĐK VN-17144-13, VD-23417-15, VD-23494-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Valsartan'),(398,'Viên nén bao phim','250 mg','Viên','[Vitamin - khoáng chất] Hoạt chất: Acid ascorbic. Nguồn: CSDL mở Tây Ninh, SĐK VD-24374-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acid ascorbic'),(399,'Viên nang cứng','5 mg','Viên','[Vitamin - khoáng chất] Hoạt chất: Acid folic. Nguồn: CSDL mở Tây Ninh, SĐK VD-25119-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Acid folic'),(400,'Viên nén nhai','625 mg','Viên','[Vitamin - khoáng chất] Hoạt chất: Calci carbonat. Nguồn: CSDL mở Tây Ninh, SĐK VD-27984-17 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Calci carbonat'),(401,'Dung dịch uống','70 mg/5 ml','Ống','[Vitamin - khoáng chất] Hoạt chất: Kẽm gluconat. Nguồn: CSDL mở Tây Ninh, SĐK VD-25649-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Kẽm gluconat'),(402,'Siro','1,12 g/80 ml','Lọ','[Vitamin - khoáng chất] Hoạt chất: Kẽm gluconat. Nguồn: CSDL mở Tây Ninh, SĐK VD-22887-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Kẽm gluconat'),(403,'Siro','70 mg/5 ml','Lọ','[Vitamin - khoáng chất] Hoạt chất: Kẽm gluconat. Nguồn: CSDL mở Tây Ninh, SĐK VD-22887-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Kẽm gluconat'),(404,'Thuốc cốm pha hỗn dịch uống','70 mg/1 g','Gói','[Vitamin - khoáng chất] Hoạt chất: Kẽm gluconat. Nguồn: CSDL mở Tây Ninh, SĐK VD-30383-18 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Kẽm gluconat'),(405,'Thuốc cốm uống','70 mg/3 g','Gói','[Vitamin - khoáng chất] Hoạt chất: Kẽm gluconat. Nguồn: CSDL mở Tây Ninh, SĐK VD-18674-13 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Kẽm gluconat'),(406,'Viên nén','70 mg','Viên','[Vitamin - khoáng chất] Hoạt chất: Kẽm gluconat. Nguồn: CSDL mở Tây Ninh, SĐK VD-22801-15 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Kẽm gluconat'),(407,'Viên nang mềm','1500 mcg','Viên','[Vitamin - khoáng chất] Hoạt chất: Mecobalamin. Nguồn: CSDL mở Tây Ninh, SĐK VN-22120-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Mecobalamin'),(408,'Viên nén bao phim','500 mcg','Viên','[Vitamin - khoáng chất] Hoạt chất: Mecobalamin. Nguồn: CSDL mở Tây Ninh, SĐK VD-32680-19 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Mecobalamin'),(409,'Viên nén bao phim','1500 mcg','Viên','[Vitamin - khoáng chất] Hoạt chất: Mecobalamin. Nguồn: CSDL mở Tây Ninh, SĐK VN-20019-16 (chưa đối chiếu hiệu lực); nhóm chờ rà chuyên môn','Mecobalamin');
/*!40000 ALTER TABLE `thuoc` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `tien_trinh_buoc`
--

LOCK TABLES `tien_trinh_buoc` WRITE;
/*!40000 ALTER TABLE `tien_trinh_buoc` DISABLE KEYS */;
INSERT INTO `tien_trinh_buoc` VALUES (1,20,1,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',NULL,5,NULL,'HOAN_THANH',8,'2026-11-22 04:09:08.194142','2026-11-22 04:09:08.194142',NULL,NULL,0),(2,20,2,2,'XET_NGHIEM','Xét nghiệm đường huyết (Glucose)',_binary '','1',6,9,'HOAN_THANH',3,'2026-11-22 04:17:46.678884','2026-11-22 04:18:04.925769',NULL,8,2),(3,20,3,3,'XET_NGHIEM','Xét nghiệm máu tổng quát (CBC)',_binary '','1',2,11,'HOAN_THANH',13,'2026-11-22 04:13:44.037441','2026-11-22 04:14:46.348202',NULL,9,2),(4,20,4,4,'KHAM','Khám Nội tổng quát',_binary '','2,3',1,8,'HOAN_THANH',9,'2026-11-22 04:18:46.909791','2026-11-22 04:19:03.954838',NULL,NULL,2),(5,23,1,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',NULL,5,NULL,'HOAN_THANH',8,'2026-11-22 10:13:13.292142','2026-11-22 10:13:13.292142',NULL,NULL,0),(6,23,2,2,'XET_NGHIEM','Xét nghiệm đường huyết (Glucose)',_binary '','1',6,9,'HOAN_THANH',3,'2026-11-22 10:53:44.613145','2026-11-22 10:54:03.302063',NULL,14,2),(7,23,3,3,'XET_NGHIEM','Xét nghiệm máu tổng quát (CBC)',_binary '','1',2,11,'CHO',NULL,NULL,NULL,NULL,15,0),(8,23,4,4,'KHAM','Khám Nội tổng quát',_binary '','2,3',1,8,'CHO',NULL,NULL,NULL,NULL,NULL,0),(9,24,1,1,'TIEP_NHAN','Tiếp nhận, thu tiền',_binary '',NULL,5,NULL,'HOAN_THANH',8,'2026-11-22 10:53:00.502679','2026-11-22 10:53:00.502679',NULL,NULL,0),(10,24,2,2,'XET_NGHIEM','Xét nghiệm đường huyết (Glucose)',_binary '','1',6,9,'DANG_THUC_HIEN',3,'2026-11-22 10:54:43.970855',NULL,NULL,16,1),(11,24,3,3,'XET_NGHIEM','Xét nghiệm máu tổng quát (CBC)',_binary '','1',2,11,'CHO',NULL,NULL,NULL,NULL,17,0),(12,24,4,4,'KHAM','Khám Nội tổng quát',_binary '','2,3',1,8,'CHO',NULL,NULL,NULL,NULL,NULL,0);
/*!40000 ALTER TABLE `tien_trinh_buoc` ENABLE KEYS */;
UNLOCK TABLES;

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
) ENGINE=InnoDB AUTO_INCREMENT=56 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `tin_nhan`
--

LOCK TABLES `tin_nhan` WRITE;
/*!40000 ALTER TABLE `tin_nhan` DISABLE KEYS */;
INSERT INTO `tin_nhan` VALUES (1,4,1,'2026-10-15 20:17:08.878040','Xin chào bạn '),(2,2,1,'2026-10-15 20:19:29.345421','Xin chào bạn cần công ty hỗ trợ bạn vấn đề gì vậy ạ'),(3,4,1,'2026-10-31 13:27:20.093410','chào bạn'),(4,2,1,'2026-10-31 13:34:11.846736','mình vui lòng chờ ở sảnh nhé'),(5,12,2,'2026-11-09 14:54:58.979649','Xin chào hệ thống'),(6,12,2,'2026-11-10 03:33:00.392904','hic'),(7,8,2,'2026-11-10 03:34:18.133091','Sao vậy ạ mình cần em hỗ trợ vấn đề gì vậy ạ'),(8,12,3,'2026-11-17 13:13:58.557865','Chào bạn tôi bị đau bụng phải làm sao'),(9,NULL,3,'2026-11-17 13:14:01.382016','Xin lỗi, tôi gặp sự cố khi xử lý câu hỏi. Vui lòng thử lại sau.'),(10,12,3,'2026-11-17 13:14:27.852756','Mình bị cảm lạnh phải làm sao'),(11,NULL,3,'2026-11-17 13:14:30.270052','Xin lỗi, tôi gặp sự cố khi xử lý câu hỏi. Vui lòng thử lại sau.'),(12,12,4,'2026-11-17 13:26:10.094664','tôi bị đau bụng phải làm sao'),(13,NULL,4,'2026-11-17 13:26:17.382397','Đau bụng là một triệu chứng rất thường gặp với nhiều nguyên nhân khác nhau, từ những vấn đề đơn giản, lành tính cho đến các bệnh lý nặng đe dọa tính mạng [S3]. \n\nĐể tôi có thể hỗ trợ bạn tốt hơn và đưa ra lời khuyên chính xác, bạn có thể chia sẻ thêm cho tôi biết cụ thể hơn không: cơn đau của bạn xuất hiện ở vị trí nào (như vùng trên rốn hay nặng bụng dưới), tính chất cơn đau ra sao (âm ỉ hay đau dữ dội), và bạn có đang kèm theo triệu chứng gì khác không nhé?\n\nĐặc biệt, nếu bạn cảm thấy **đau bụng dữ dội**, đây là dấu hiệu cần hết sức lưu ý. Bạn **tuyệt đối không được tự ý tiêm bất cứ loại thuốc giảm đau nào** và cần được chuyển ngay đến cơ sở y tế hoặc phòng khám gần nhất để được bác sĩ kiểm tra và xử lý kịp thời [S1]. \n\nNếu bạn muốn kiểm tra sức khỏe tổng quát hoặc khám sơ bộ để tìm nguyên nhân, tại Phòng khám Đa khoa Thái Hà chúng tôi đang có dịch vụ **Khám bệnh ban đầu** (giá dự kiến 120,000 VNĐ) hoặc **Gói khám sức khỏe cơ bản** (giá dự kiến 450,000 VNĐ) để hỗ trợ bạn đánh giá tình trạng sức khỏe một cách nhanh chóng và chính xác. \n\nBạn hãy chia sẻ thêm triệu chứng để tôi tư vấn cụ thể hơn cho bạn nhé!'),(14,12,4,'2026-11-17 13:26:59.568042','Gói khám sức khỏe cơ bản giá bao nhiêu?'),(15,NULL,4,'2026-11-17 13:27:04.271538','**Gói khám sức khỏe cơ bản** có giá dự kiến là 450,000 VNĐ. Gói này bao gồm một lượt khám Nội tổng quát, xét nghiệm máu tổng quát (CBC) và xét nghiệm đường huyết (Glucose), rất phù hợp để giúp bạn kiểm tra và đánh giá tình trạng sức khỏe tổng quát lúc này.\n\nBên cạnh đó, phòng khám cũng có các lựa chọn khác như Khám sức khỏe nhanh (giá dự kiến 350,000 VNĐ) hay Khám sức khỏe tổng quát (giá dự kiến 550,000 VNĐ) để bạn dễ dàng cân nhắc theo nhu cầu.\n\nBạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" để chọn giờ và đặt nhé!'),(16,12,4,'2026-11-17 13:29:26.093040','Bị cảm cúm thì có loại thuốc nào uống vào giảm bệnh không'),(17,NULL,4,'2026-11-17 13:29:30.352484','Đối với bệnh cảm cúm, việc điều trị chủ yếu là tập trung vào việc giảm các triệu chứng như hạ sốt và giảm đau [S1]. \n\nBên cạnh đó, bác sĩ có thể chỉ định sử dụng thuốc kháng virus như oseltamivir cho các trường hợp nhiễm cúm có biến chứng hoặc thuộc nhóm nguy cơ cao [S3]. Liều dùng thông thường cho người lớn là oseltamivir 75 mg x 2 lần/ngày trong thời gian 5 ngày [S3], và nên được bắt đầu sớm trong vòng 3 ngày từ khi khởi phát triệu chứng để đạt hiệu quả tốt nhất [S4].\n\nBạn có thể mô tả chi tiết hơn về các triệu chứng hiện tại của mình không? Nếu bạn muốn kiểm tra sức khỏe hoặc cần bác sĩ đánh giá tình trạng kỹ hơn, tại Phòng khám Đa khoa Thái Hà chúng tôi có dịch vụ **Khám bệnh ban đầu** với giá dự kiến 120,000 VNĐ, hoặc các gói như **Gói khám sức khỏe cơ bản** (giá dự kiến 450,000 VNĐ), **Khám sức khỏe nhanh** (giá dự kiến 350,000 VNĐ) và **Khám sức khỏe tổng quát** (giá dự kiến 550,000 VNĐ). \n\nBạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" để chọn giờ và đặt nhé!'),(18,12,5,'2026-11-17 22:45:01.114966','Ngày mai có những bác sĩ nào làm viềc'),(19,NULL,5,'2026-11-17 22:45:21.388245','Ngày mai tại phòng khám chúng ta có các bác sĩ đang có lịch làm việc để hỗ trợ bạn: Bác sĩ chuyên khoa Khám tổng quát (phí khám 100,000 VNĐ), Thạc sĩ, Bác sĩ chuyên khoa Nội tổng quát (phí khám 240,000 VNĐ), và Bác sĩ Chuyên khoa II chuyên khoa Nội tổng quát (phí khám 300,000 VNĐ). \n\nBạn có thể chọn bác sĩ bên phải để đặt lịch nhé!'),(20,12,2,'2026-11-18 01:39:35.911509','Minh khong tim thay dương vao phong kham'),(21,8,2,'2026-11-18 01:39:56.324981','oke ạ'),(22,12,6,'2026-11-18 01:44:32.446277','lam sao de dat lich tai phong kham'),(23,NULL,6,'2026-11-18 01:44:38.284960','Để đặt lịch khám tại phòng khám, bạn có thể dễ dàng đăng ký trực tuyến với các bác sĩ chuyên khoa của chúng tôi (phí khám dự kiến là 100,000 VNĐ). \n\nBạn có thể chọn bác sĩ bên phải để đặt lịch nhé!'),(24,12,7,'2026-11-18 12:30:25.115241','Đặt lịch khám bệnh'),(25,NULL,7,'2026-11-18 12:30:41.878577','Để đặt lịch khám bệnh, bạn có thể lựa chọn gặp Bác sĩ chuyên khoa Khám bệnh hoặc Bác sĩ chuyên khoa Khám tổng quát của phòng khám chúng tôi [S1]. Bạn có thể chọn bác sĩ bên phải để đặt lịch nhé!'),(26,12,7,'2026-11-18 12:32:04.633062','toi bi dau bung can kham khoa nao va uong loai thuoc nao de giam dau'),(27,NULL,7,'2026-11-18 12:32:18.461142','Hiện tại, hệ thống chưa tìm thấy thông tin chi tiết trong tài liệu tham khảo của phòng khám về triệu chứng đau bụng và loại thuốc giảm đau cụ thể cho trường hợp của bạn. Vì triệu chứng đau bụng có thể do nhiều nguyên nhân khác nhau, bạn nên thăm khám trực tiếp để bác sĩ đánh giá chính xác và không nên tự ý mua thuốc uống. \n\nĐể được tư vấn và chẩn đoán tốt nhất, bạn có thể cân nhắc thăm khám với các bác sĩ chuyên khoa Nội tổng quát hoặc bác sĩ chuyên khoa Khám bệnh của chúng tôi. Bạn có thể chọn bác sĩ bên phải để đặt lịch nhé!'),(28,12,8,'2026-11-18 12:33:37.171417','Ngày mai có những bác sĩ nào làm , tôi cần khám tổng quát thì làm như thế nào'),(29,NULL,8,'2026-11-18 12:33:40.977907','Để chuẩn bị cho việc khám tổng quát tại phòng khám, các bác sĩ của chúng tôi luôn sẵn sàng hỗ trợ bạn theo đúng quy trình thăm khám hệ thống từ đầu đến chân và các hệ thống cơ quan [S2]. \n\nĐể bắt đầu, tôi gợi ý bạn lựa chọn **Khám sức khỏe tổng quát (Gói khám sức khỏe)** với giá dự kiến là 550,000 VNĐ, bao gồm xét nghiệm đường huyết (Glucose), xét nghiệm máu tổng quát (CBC), xét nghiệm Creatinin máu và một lượt khám tổng quát với bác sĩ. Ngoài ra, bạn cũng có thể chọn riêng **Xét nghiệm máu tổng quát (CBC)** với giá dự kiến là 150,000 VNĐ để kiểm tra nhanh các chỉ số cơ bản như hồng cầu, bạch cầu hay tiểu cầu.\n\nBạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" để chọn giờ và đặt nhé!'),(30,12,9,'2026-11-18 12:40:48.201791','Giá dịch vụ khám'),(31,NULL,9,'2026-11-18 12:40:57.830317','Dạ, tại Phòng khám Đa khoa Thái Hà hiện có các dịch vụ và gói khám đang nhận đặt trực tuyến với mức giá dự kiến như sau:\n\n- **Khám bệnh ban đầu:** Giá dự kiến 120,000 VNĐ (Bác sĩ Khoa Khám bệnh khám và đánh giá triệu chứng).\n- **Khám tư vấn dinh dưỡng:** Giá dự kiến 200,000 VNĐ.\n- **Gói khám sức khỏe cơ bản:** Giá dự kiến 450,000 VNĐ (Gồm một lượt khám Nội tổng quát, xét nghiệm máu tổng quát...).\n- **Khám sức khỏe nhanh:** Giá dự kiến 350,000 VNĐ.\n- **Tầm soát đái tháo đường:** Giá dự kiến 360,000 VNĐ.\n- **Theo dõi chức năng thận và máu:** Giá dự kiến 430,000 VNĐ.\n\nNgoài ra, phòng khám cũng có các dịch vụ xét nghiệm lẻ như Xét nghiệm máu tổng quát (CBC) với giá dự kiến 150,000 VNĐ, hay Xét nghiệm đường huyết (Glucose) và Creatinin máu đều có giá dự kiến 80,000 VNĐ. \n\nBạn có muốn đặt lịch hoặc cần tư vấn chi tiết hơn về gói khám nào không?'),(32,12,10,'2026-11-18 12:41:23.358336','Tư vấn triệu chứng'),(33,NULL,10,'2026-11-18 12:41:38.434346','Để tôi có thể hỗ trợ bạn tốt hơn, bạn có thể chia sẻ cụ thể hơn về những triệu chứng mình đang gặp phải không? Ví dụ như bạn đang bị đau ở đâu, có kèm theo sốt, khó thở, hay các dấu hiệu bất thường nào khác không nhé [S2]? \n\nNếu bạn cần kiểm tra sức khỏe tổng quát để an tâm hơn, tại Phòng khám Đa khoa Thái Hà chúng tôi đang có dịch vụ **Khám bệnh ban đầu** với giá dự kiến 120,000 VNĐ hoặc **Gói khám sức khỏe cơ bản** có giá dự kiến 450,000 VNĐ (đã bao gồm khám Nội tổng quát và xét nghiệm máu). \n\nBạn hãy chia sẻ thêm để tôi tư vấn cụ thể hơn cho bạn nhé!'),(34,12,11,'2026-11-18 12:46:08.218718','ngay mai co bac si nao lam tai khoa'),(35,NULL,11,'2026-11-18 12:46:26.841013','Ngày mai tại phòng khám chúng ta có các bác sĩ thuộc chuyên khoa Khám tổng quát và Nội tổng quát luôn sẵn sàng lịch làm việc để thăm khám cho bạn. Cụ thể, bạn có thể lựa chọn thăm khám với Bác sĩ chuyên khoa Khám tổng quát (phí khám 100,000 VNĐ), Thạc sĩ, Bác sĩ chuyên khoa Nội tổng quát (phí khám 240,000 VNĐ), hoặc Bác sĩ Chuyên khoa II Nội tổng quát (phí khám 300,000 VNĐ). \n\nBạn có thể chọn bác sĩ bên phải để đặt lịch nhé!'),(36,12,12,'2026-11-18 19:19:33.161327','Mình bị đau bụng bây giờ phải làm gì khấn cấp đây'),(37,NULL,12,'2026-11-18 19:19:52.655222','Tình trạng đau bụng dữ dội là một triệu chứng cấp tính cần được can thiệp y tế ngay lập tức và tuyệt đối không được tự ý tiêm hay uống thuốc giảm đau khi chưa có chỉ định của bác sĩ [S1]. \n\nĐể đảm bảo an toàn, bạn nên được thăm khám trực tiếp bởi các chuyên gia của chúng tôi. Tôi xin gợi ý bạn có thể đặt lịch hẹn với Thạc sĩ, Bác sĩ (Chuyên khoa Nội tổng quát), Bác sĩ Chuyên khoa II (Chuyên khoa Nội tổng quát), hoặc Bác sĩ (Chuyên khoa Khám tổng quát).\n\nBạn có thể chọn bác sĩ bên phải để đặt lịch nhé!'),(38,12,12,'2026-11-18 19:20:57.771602','Phòng khám có những gói khám tổng quát nào?'),(39,NULL,12,'2026-11-18 19:21:09.582345','Về các gói khám tổng quát tại phòng khám để giúp bạn kiểm tra sức khỏe, hiện tại chúng tôi có **Khám sức khỏe tổng quát** với giá dự kiến 550,000 VNĐ, bao gồm xét nghiệm đường huyết (Glucose), xét nghiệm máu tổng quát (CBC), xét nghiệm Creatinin máu và một lượt khám tổng quát với bác sĩ. \n\nBên cạnh đó, nếu bạn muốn kiểm tra nhanh các chỉ số cơ bản, chúng tôi cũng có dịch vụ **Xét nghiệm máu tổng quát (CBC)** với giá dự kiến 150,000 VNĐ.\n\nBạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" để chọn giờ và đặt nhé!'),(40,12,12,'2026-11-18 19:23:13.912473','bị đau bụng nên uống thuốc gì'),(41,NULL,12,'2026-11-18 19:23:23.978304','Như tôi đã chia sẻ từ đầu, khi bị đau bụng – đặc biệt là các trường hợp đau nặng hoặc chưa rõ nguyên nhân – bạn tuyệt đối không được tự ý tiêm hay uống thuốc giảm đau khi chưa có chỉ định của bác sĩ [S1], [S5], vì điều này có thể làm che mờ các triệu chứng nguy hiểm như viêm ruột thừa, thai ngoài tử cung hoặc các vấn đề ngoại khoa cần cấp cứu [S1], [S4].\n\nĐể tôi có thể tư vấn chính xác hơn về việc bạn đang băn khoăn, bạn có thể cho tôi biết thêm:\n- Vị trí cụ thể bạn đang đau ở đâu (bụng trên, bụng dưới, hai bên hay quanh rốn)?\n- Tính chất cơn đau thế nào (âm ỉ, đau buốt hay quặn từng cơn)?\n- Bạn có đang gặp triệu chứng nào đi kèm không (như buồn nôn, tiêu chảy, táo bón hay sốt)?\n\nNếu bạn muốn kiểm tra sức khỏe tổng quát hoặc làm các xét nghiệm cần thiết để tìm nguyên nhân, bạn có thể tham khảo **Khám sức khỏe tổng quát** với giá dự kiến 550,000 VNĐ (bao gồm xét nghiệm đường huyết, xét nghiệm máu tổng quát CBC, Creatinin máu và khám tổng quát) hoặc làm riêng **Xét nghiệm máu tổng quát (CBC)** với giá dự kiến 150,000 VNĐ [S1][S5]. \n\nBạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" để chọn giờ và đặt nhé!'),(42,12,12,'2026-11-18 19:26:53.405339','Phòng khám của các bạn có những loại thuốc cơ bản trị đau bụng không'),(43,NULL,12,'2026-11-18 19:27:29.885888','Phòng khám chúng tôi có các loại thuốc giảm đau thông thường như paracetamol hoặc ibuprofen... Tuy nhiên, như tôi đã chia sẻ, đối với triệu chứng đau bụng, bạn tuyệt đối không được tự ý mua hay uống thuốc giảm đau khi chưa có chỉ định của bác sĩ [S1], [S2]. Việc dùng thuốc khi chưa rõ nguyên nhân có thể làm che mờ các triệu chứng nguy hiểm hoặc các vấn đề ngoại khoa cần cấp cứu [S1], [S4].\n\nĐể tôi có thể tư vấn chính xác hơn, bạn có thể chia sẻ thêm cho tôi biết cơn đau đang ở vị trí nào, tính chất ra sao và có kèm theo triệu chứng gì không nhé! Nếu bạn vẫn còn băn khoăn hoặc cơn đau không thuyên giảm, việc đến gặp trực tiếp các chuyên gia của chúng tôi để được thăm khám là điều rất cần thiết. \n\nBạn có thể tham khảo dịch vụ **Khám bệnh ban đầu** với giá dự kiến 120,000 VNĐ để được bác sĩ kiểm tra và đánh giá cụ thể [S5]. Bạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" để chọn giờ và đặt lịch hẹn nhé!'),(44,12,12,'2026-11-18 19:28:03.363446','mình bị đau bụng bên trái rốn '),(45,NULL,12,'2026-11-18 19:30:50.002083','Triệu chứng đau bụng ở bên trái quanh rốn có thể liên quan đến các vấn đề ở đại tràng như rối loạn tiêu hóa, táo bón [S4], hoặc các nguyên nhân khác cần được thăm khám kỹ hơn. \n\nĐể tôi có thể hiểu rõ hơn về tình trạng của bạn, cơn đau này có tính chất thế nào (âm ỉ hay quặn từng cơn) và bạn có đang gặp triệu chứng nào đi kèm như tiêu chảy, táo bón hay sốt không? \n\nNếu bạn muốn kiểm tra kỹ hơn nguyên nhân gây đau, bạn có thể tham khảo dịch vụ **Khám bệnh ban đầu** với giá dự kiến 120,000 VNĐ để được bác sĩ kiểm tra trực tiếp. \n\nBạn có thể xem giờ còn trống bên dưới và bấm \"Mở màn đặt lịch\" để chọn giờ và đặt lịch hẹn nhé!'),(46,12,2,'2026-11-22 04:33:32.188322','hi'),(47,12,2,'2026-11-22 10:07:35.317338','Mình cần tìm phòng 203'),(48,12,2,'2026-11-22 10:07:44.736662','Mình cần tìm phòng bác sĩ '),(49,8,2,'2026-11-22 10:08:02.552333','dạ em chờ mình từ vấn nhé'),(50,12,13,'2026-11-22 10:10:44.879845','Bị đau bụng thì vào làm sao và ngày hôm nay buổi chiều thì có bác sĩ nào khám và giờ còn trống'),(51,NULL,13,'2026-11-22 10:10:49.244213','Triệu chứng đau bụng có thể do nhiều nguyên nhân khác nhau, và nếu các triệu chứng không giảm sau 3 ngày điều trị hoặc nghi ngờ có nguyên nhân ngoại khoa, bạn cần đi khám ngay [S1]. Đặc biệt, nếu có kèm theo các dấu hiệu như chậm kinh, chảy máu âm đạo hoặc bất thường sau sinh, bạn tuyệt đối không nên chủ quan [S1].\n\nĐể được chẩn đoán chính xác, tôi gợi ý bạn gặp Thạc sĩ, Bác sĩ (chuyên khoa Nội tổng quát, phí khám dự kiến 240,000 VNĐ), Bác sĩ Chuyên khoa II (chuyên khoa Nội tổng quát, phí khám dự kiến 300,000 VNĐ) hoặc Bác sĩ chuyên khoa Khám tổng quát (phí khám dự kiến 100,000 VNĐ) trong chiều nay. Bạn có thể chọn bác sĩ bên phải để đặt lịch nhé!'),(52,12,2,'2026-11-22 10:48:48.930267','Tôi không biết phòng xét nghiệm máu ở đâu'),(53,8,2,'2026-11-22 10:49:05.043417','jsdosdnsdiojvnosdniojiijijidsfsdf'),(54,12,14,'2026-11-22 10:49:50.973228','bị đau bụng quá phải làm sao và chiều mai có bác sĩ nào làm và còn giờ trống không'),(55,NULL,14,'2026-11-22 10:50:07.820494','Triệu chứng đau bụng dữ dội có thể là dấu hiệu cảnh báo các vấn đề ngoại khoa hoặc phụ khoa cần được loại trừ sớm, đặc biệt bạn tuyệt đối không được tự ý tiêm thuốc giảm đau [S2][S3]. Để đảm bảo an toàn và chẩn đoán chính xác nguyên nhân, bạn nên đi khám bác sĩ ngay chiều mai nhé.\n\nPhòng khám chúng tôi có các bác sĩ sẵn sàng lịch trống vào chiều mai để hỗ trợ bạn:\n- Thạc sĩ, Bác sĩ (Chuyên khoa Nội tổng quát) - Phí khám: 240,000 VNĐ\n- Bác sĩ Chuyên khoa II (Chuyên khoa Nội tổng quát) - Phí khám: 300,000 VNĐ\n- Bác sĩ (Chuyên khoa Khám tổng quát) - Phí khám: 100,000 VNĐ\n\nBạn có thể chọn bác sĩ bên phải để đặt lịch nhé!');
/*!40000 ALTER TABLE `tin_nhan` ENABLE KEYS */;
UNLOCK TABLES;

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

--
-- Dumping data for table `tin_nhan_anh`
--

LOCK TABLES `tin_nhan_anh` WRITE;
/*!40000 ALTER TABLE `tin_nhan_anh` DISABLE KEYS */;
/*!40000 ALTER TABLE `tin_nhan_anh` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-07  9:30:42
