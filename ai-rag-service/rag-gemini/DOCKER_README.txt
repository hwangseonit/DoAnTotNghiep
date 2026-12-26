# Docker Setup

## Files
- `Dockerfile` - Image definition
- `docker-compose.yml` - Container config
- `.env.example` - Environment template

## Quick Start

```bash
# Setup
cp .env.example .env
nano .env  # Add GOOGLE_API_KEY

# Run
docker-compose up -d --build

# Logs
docker-compose logs -f

# Stop
docker-compose down
```

## Access
- API: http://localhost:8000
- Docs: http://localhost:8000/docs

That's it! 🚀
