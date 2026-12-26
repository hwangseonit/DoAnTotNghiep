import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
const state=vi.hoisted(()=>({
  conversations:[{id:18,patientName:'Tên cũ - 0900000001',responder:'LE_TAN',newMessage:false}],
  clearUnread:vi.fn(),getUnreadCount:()=>0,setUnreadCount:vi.fn(),
}))
vi.mock('@/stores/auth-store',()=>({useAuthStore:()=>({user:{id:2,name:'Lễ tân',role:'LE_TAN'}})}))
vi.mock('@/stores/unread-store',()=>({useUnreadStore:()=>state}))
vi.mock('@/stores/active-conversation-store',()=>({useActiveConversationStore:{getState:()=>({setActiveConversation:vi.fn(),clearActiveConversation:vi.fn()})}}))
vi.mock('@/lib/auth-storage',()=>({getAuthToken:()=>null}))
vi.mock('@/lib/websocket-client',()=>({wsClient:{isConnected:()=>true,connect:vi.fn().mockResolvedValue(undefined)}}))
vi.mock('@/components/layout/header',()=>({Header:({children}:{children:React.ReactNode})=><div>{children}</div>}))
vi.mock('@/components/layout/main',()=>({Main:({children}:{children:React.ReactNode})=><main>{children}</main>}))
vi.mock('@/components/layout/header-actions',()=>({HeaderActions:()=>null}))
vi.mock('@/components/search',()=>({Search:()=>null}))
vi.mock('./hooks/use-chat',()=>({
  useConversations:()=>({data:state.conversations,isLoading:false}),
  useMessages:()=>({data:{messages:[],hasMoreOld:false,totalMessage:0},isLoading:false}),
  useLoadMoreMessages:()=>({mutate:vi.fn(),isPending:false}),
  useSendMessage:()=>({mutate:vi.fn(),isPending:false}),
  useChatSubscription:vi.fn(),useUploadChatImages:()=>({mutate:vi.fn(),isPending:false}),
}))
import { Chats } from './chat-page'
describe('Tên người bệnh trong hộp thư lễ tân',()=>{
 it('đổi cả danh sách và tiêu đề phòng đang mở khi API cập nhật cùng ID, giữ khung soạn tin',()=>{
  const view=render(<Chats />)
  fireEvent.click(screen.getByRole('button',{name:/Tên cũ - 0900000001/}))
  const input=screen.getByPlaceholderText(/nhập tin nhắn/i)
  fireEvent.change(input,{target:{value:'Bản nháp đang viết'}})
  expect(screen.getAllByText('Tên cũ - 0900000001')).toHaveLength(2)
  state.conversations=[{...state.conversations[0],patientName:'Tên mới - 0900000002'}]
  view.rerender(<Chats />)
  expect(screen.getAllByText('Tên mới - 0900000002')).toHaveLength(2)
  expect(screen.queryByText('Tên cũ - 0900000001')).toBeNull()
  expect((screen.getByPlaceholderText(/nhập tin nhắn/i) as HTMLInputElement).value).toBe('Bản nháp đang viết')
 })
})
