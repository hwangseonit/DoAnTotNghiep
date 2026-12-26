package com.dcm.demo.service.Chat;

import com.dcm.demo.model.*;
import com.dcm.demo.repository.*;
import com.dcm.demo.service.interfaces.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConversationDisplayNameTest {
    final UserRepository users=mock(UserRepository.class);
    final PatientRepository patients=mock(PatientRepository.class);
    final ConversationDisplayName names=new ConversationDisplayName(users,patients);
    final User owner=new User();
    final Patient profile=new Patient();
    @BeforeEach void setup(){
        owner.setId(7);owner.setName("Tên tài khoản hiện tại");owner.setPhone("0900000001");
        profile.setId(9);profile.setFullName("Tên người bệnh hiện tại");profile.setPhone("0900000002");
        when(users.findById(7)).thenReturn(Optional.of(owner));
    }
    private Relationship link(String role,boolean verified,Patient patient){
        Relationship link=new Relationship();link.setUser(owner);link.setPatient(patient);link.setRelational(role);link.setVerified(verified);return link;
    }
    @Test void currentVerifiedSelfProfileWinsOverAccountAndOldRoomTitle(){
        owner.setRelationships(List.of(link("BAN_THAN",true,profile)));
        assertEquals("Tên người bệnh hiện tại - 0900000002",names.ofOwner(7));
        verifyNoInteractions(patients);verify(users,never()).save(any());
    }
    @Test void nextReadReflectsProfileRenameAndPhoneChangeWithoutRewritingRoom(){
        owner.setRelationships(List.of(link("BAN_THAN",true,profile)));
        assertEquals("Tên người bệnh hiện tại - 0900000002",names.ofOwner(7));
        profile.setFullName("Đã đổi tên");profile.setPhone("0900000003");
        assertEquals("Đã đổi tên - 0900000003",names.ofOwner(7));
        verify(users,times(2)).findById(7);verify(users,never()).save(any());
    }
    @Test void accountWithoutProfileUsesCurrentAccountIdentity(){
        assertEquals("Tên tài khoản hiện tại - 0900000001",names.ofOwner(7));
    }
    @Test void validLegacySelfLinkUsesTheSameOwnerRuleAsPatientProfile(){
        owner.setRelationships(List.of(link(null,true,profile)));
        when(patients.findByPhone(owner.getPhone())).thenReturn(Optional.of(profile));
        assertEquals("Tên người bệnh hiện tại - 0900000002",names.ofOwner(7));
    }
    @Test void relativeSharingPhoneIsNotMistakenForRoomOwner(){
        owner.setRelationships(List.of(link("CON",true,profile)));
        when(patients.findByPhone(owner.getPhone())).thenReturn(Optional.of(profile));
        assertEquals("Tên tài khoản hiện tại - 0900000001",names.ofOwner(7));
    }
    @Test void ambiguousSelfLinksFallBackToAccountWithoutLeakingAnotherProfile(){
        Patient other=new Patient();other.setId(10);other.setFullName("Không được lộ");
        owner.setRelationships(List.of(link("BAN_THAN",true,profile),link("BAN_THAN",true,other)));
        assertEquals("Tên tài khoản hiện tại - 0900000001",names.ofOwner(7));
        verifyNoInteractions(patients);
    }
    @Test void unverifiedSelfLinkDoesNotExposePatientIdentity(){
        owner.setRelationships(List.of(link("BAN_THAN",false,profile)));
        assertEquals("Tên tài khoản hiện tại - 0900000001",names.ofOwner(7));
    }
    @Test void emptyIdentityHasStableFallbackAndNeverPrintsNull(){
        owner.setName("  ");owner.setPhone(null);owner.setRelationships(List.of());
        assertEquals("Người bệnh #7",names.ofOwner(7));assertEquals("Người bệnh",names.ofOwner(null));
    }
    @Test void staffDtoReadsLiveIdentityButRetainsRoomIdTitleAndHistory(){
        owner.setRelationships(List.of(link("BAN_THAN",true,profile)));
        Conversation c=new Conversation();c.setId(18);c.setPatient(owner);c.setResponder("LE_TAN");c.setName("Tên cũ lưu từ lúc tạo");
        Message m=new Message();m.setId(77);c.setMessages(new ArrayList<>(List.of(m)));
        ConversationService service=new ConversationService(mock(ConversationRepository.class),mock(UserService.class),mock(PatientService.class),mock(MessageService.class),mock(ConversationAccess.class),mock(StaffRoomProvisioner.class),names);
        var dto=service.toDTO(c);assertEquals(18,dto.getId());assertEquals("Tên người bệnh hiện tại - 0900000002",dto.getPatientName());
        assertEquals("Tên cũ lưu từ lúc tạo",c.getName());assertEquals(77,c.getMessages().get(0).getId());
        profile.setFullName("Tên mới lần hai");assertEquals("Tên mới lần hai - 0900000002",service.toDTO(c).getPatientName());
    }
    @Test void aiConversationKeepsItsCustomTitleAndDoesNotResolvePatientIdentity(){
        ConversationDisplayName resolver=mock(ConversationDisplayName.class);
        ConversationService service=new ConversationService(mock(ConversationRepository.class),mock(UserService.class),mock(PatientService.class),mock(MessageService.class),mock(ConversationAccess.class),mock(StaffRoomProvisioner.class),resolver);
        Conversation c=new Conversation();c.setId(19);c.setResponder("AI");c.setName("Câu hỏi đã đặt tên");
        assertEquals("Câu hỏi đã đặt tên",service.toDTO(c).getPatientName());verifyNoInteractions(resolver);
    }
}
