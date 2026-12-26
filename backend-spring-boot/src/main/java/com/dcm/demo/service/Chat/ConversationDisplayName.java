package com.dcm.demo.service.Chat;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.account.OwnerPhoneService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Current identity for staff chat. Never rename stored rooms or infer identity from an unrelated phone match. */
@Component
@RequiredArgsConstructor
public class ConversationDisplayName {
    private final UserRepository users;
    private final PatientRepository patients;

    @Transactional(readOnly = true)
    public String ofOwner(Integer userId) {
        User user = userId == null ? null : users.findById(userId).orElse(null);
        if (user == null) return "Người bệnh";
        Patient patient = null;
        try {
            patient = OwnerPhoneService.ownerPatient(user, phone -> patients.findByPhone(phone).orElse(null));
        } catch (AppException error) {
            // An ambiguous/unverified link must not expose another patient's identity.
            if (error.getErrorCode() != ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT) throw error;
        }
        String name = patient == null ? null : nonblank(patient.getFullName());
        if (name == null) name = nonblank(user.getName());
        if (name == null) name = "Người bệnh #" + user.getId();
        String phone = patient == null ? null : nonblank(patient.getPhone());
        if (phone == null) phone = nonblank(user.getPhone());
        return phone == null ? name : name + " - " + phone;
    }

    private static String nonblank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
