import { useCallback, useMemo, useState } from 'react';
import { AIAssistantContext } from './useAIAssistant';

export function AIAssistantProvider({ children }) {
    const [isOpen, setIsOpen] = useState(false);
    const open = useCallback(() => setIsOpen(true), []);
    const close = useCallback(() => setIsOpen(false), []);
    const toggle = useCallback(() => setIsOpen((v) => !v), []);
    const value = useMemo(() => ({ isOpen, open, close, toggle }), [isOpen, open, close, toggle]);
    return <AIAssistantContext.Provider value={value}>{children}</AIAssistantContext.Provider>;
}
