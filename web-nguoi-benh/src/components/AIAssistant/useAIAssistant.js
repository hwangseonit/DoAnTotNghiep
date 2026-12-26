import { createContext, useContext } from 'react';

// WEB-AI-WIDGET: trạng thái mở/đóng khung trợ lý AI nổi (nút nổi, header, thẻ tiện ích, đường dẫn cũ /ai-chat).
export const AIAssistantContext = createContext({ isOpen: false, open: () => {}, close: () => {}, toggle: () => {} });

export const useAIAssistant = () => useContext(AIAssistantContext);
