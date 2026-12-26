import { cleanup } from '@testing-library/react'
import { afterEach } from 'vitest'

// Không bật globals của Vitest nên React Testing Library không tự dọn sau mỗi test
afterEach(() => {
  cleanup()
})

// jsdom chưa có ResizeObserver; Radix (Checkbox, Dialog) dùng nó để đo kích thước
if (typeof globalThis.ResizeObserver === 'undefined') {
  globalThis.ResizeObserver = class {
    observe() {}
    unobserve() {}
    disconnect() {}
  }
}
