# GitHub Actions - Auto Deploy

Workflow đơn giản để tự động build Docker image và deploy lên VPS mỗi khi push code.

## � Workflow

**File:** `ci.yml`

**Trigger:** Khi push vào branch `main`

**Các bước:**
1. ✅ Build Docker image từ code mới
2. � Đóng gói image thành file `.tar.gz`
3. 🚀 Copy image lên VPS
4. 🔄 Load image và restart container trên VPS

## ⚙️ Cấu hình

### Bước 1: Tạo SSH Key

Trên máy local:

```bash
# Tạo SSH key mới (nếu chưa có)
ssh-keygen -t rsa -b 4096 -f ~/.ssh/github_deploy

# Copy public key lên VPS
ssh-copy-id -i ~/.ssh/github_deploy.pub azureuser@20.89.69.162
```

### Bước 2: Thêm Secrets vào GitHub

Vào **Settings** → **Secrets and variables** → **Actions** → **New repository secret**

Thêm 4 secrets:

| Secret | Giá trị | Ví dụ |
|--------|---------|-------|
| `VPS_HOST` | IP hoặc domain VPS | `192.168.1.100` |
| `VPS_USER` | Username SSH | `ubuntu` |
| `VPS_SSH_KEY` | Private key | Nội dung file `~/.ssh/github_deploy` |
| `VPS_PORT` | SSH port | `22` |

**Lấy private key:**
```bash
cat ~/.ssh/github_deploy
```
Copy toàn bộ nội dung (từ `-----BEGIN` đến `-----END`)

### Bước 3: Chuẩn bị VPS

Đảm bảo VPS đã có:
- Docker và Docker Compose đã cài đặt
- Thư mục project: `~/AI-PageIndex`
- File `docker-compose.yml` và `.env` đã setup

```bash
# Trên VPS
cd ~
git clone https://github.com/damvantu2004/AI-PageIndex.git
cd AI-PageIndex

# Setup .env file
cp .env.example rag-gemini/.env
nano rag-gemini/.env  # Điền API keys

# Test chạy thử
docker compose up -d
```

## 📋 Cách sử dụng

### Tự động (Recommended)

Chỉ cần push code lên GitHub:

```bash
git add .
git commit -m "Update feature"
git push origin main
```

Workflow sẽ tự động:
1. Build image (~20 phút lần đầu)
2. Deploy lên VPS (~2 phút)

### Xem tiến trình

1. Vào GitHub repository
2. Click tab **Actions**
3. Xem workflow đang chạy

## 🐛 Troubleshooting

### Error: Permission denied (SSH)

- Check SSH key đã copy đúng chưa
- Thử SSH thủ công: `ssh -i ~/.ssh/github_deploy user@vps-ip`

### Error: Directory not found

- Đảm bảo thư mục `~/AI-PageIndex` tồn tại trên VPS
- Hoặc sửa path trong workflow

### Build quá lâu

- Bình thường, lần đầu mất ~20 phút
- Các lần sau nhanh hơn

## 📊 Status Badge

Thêm vào README.md:

```markdown
![Deploy](https://github.com/damvantu2004/AI-PageIndex/workflows/Build%20and%20Deploy/badge.svg)
```

## 📞 Support

Nếu có lỗi, check:
- Tab Actions để xem logs
- SSH vào VPS: `docker logs ai-chatbot-rag-gemini`
