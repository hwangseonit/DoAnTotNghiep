// BRAND-RENAME (dashboard): tiêu đề tab/metadata/biểu tượng dùng nhận diện của hệ thống, không còn mẫu Shadcn Admin
// hay tên "Thái Hà"; trang đăng nhập hiện tên đầy đủ.
import crypto from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { AuthLayout } from '@/features/auth/auth-layout'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '../../..')
const read = (rel: string) => fs.readFileSync(path.join(root, rel), 'utf8')

const FULL = 'Phòng Khám Đa Khoa Thông Minh'
const OLD_BRAND = /(?<![\p{L}])th[aáàảãạ]i[\s_-]?h[aàáảãạ](?![\p{L}])|thaiha/iu

describe('nhận diện dashboard', () => {
  it('tiêu đề tab và metadata dùng tên hệ thống, không còn Shadcn Admin hay liên kết mẫu', () => {
    const html = read('index.html')
    expect(html).toContain(`<title>${FULL}</title>`)
    expect(html).toContain(`<meta property="og:title" content="${FULL}" />`)
    expect(html).not.toMatch(/shadcn/i)
    expect(html).not.toMatch(OLD_BRAND)
  })

  it('tiêu đề thanh bên và trang đăng nhập cùng dùng một tên nhận diện', () => {
    expect(read('src/components/layout/app-title.tsx')).toContain('Phòng Khám Đa Khoa Thông Minh')
    render(
      <AuthLayout>
        <span>nội dung</span>
      </AuthLayout>
    )
    expect(screen.getByRole('heading', { level: 1 }).textContent).toBe(FULL)
  })

  it('biểu tượng mới thay logo cũ "THAI HA CLINIC" (khác tệp, vẫn 225×225)', () => {
    const file = path.join(root, 'public/images/logo_only.png')
    const buf = fs.readFileSync(file)
    expect(crypto.createHash('sha256').update(buf).digest('hex')).not.toBe(
      '87a06f2b4fb3e3dd60ff3d9886d65fe6dcedb66d9d24eb23585224ca5974fde8'
    )
    expect([buf.readUInt32BE(16), buf.readUInt32BE(20)]).toEqual([225, 225])
  })

  it('docs mẫu email không còn tên cũ', () => {
    expect(read('docs/notiemail.md')).not.toMatch(OLD_BRAND)
  })
})
