import { useEffect, useMemo, useRef } from 'react';

/**
 * Chống response cũ ghi đè state: mỗi lần gọi begin() trả về một token mới; chỉ token mới nhất còn hiệu lực.
 * invalidate() vô hiệu hóa mọi token đang chờ (dùng khi bỏ chọn, đổi lựa chọn mà không phát sinh request mới).
 * Unmount cũng vô hiệu hóa. So token theo số thứ tự nên đúng cả với chuỗi A → B → A.
 */
export const useRequestGuard = () => {
    const sequence = useRef(0);

    useEffect(() => {
        const ref = sequence;
        return () => {
            ref.current += 1;
        };
    }, []);

    return useMemo(() => ({
        begin: () => {
            sequence.current += 1;
            return sequence.current;
        },
        isCurrent: (token) => token === sequence.current,
        invalidate: () => {
            sequence.current += 1;
        },
    }), []);
};
