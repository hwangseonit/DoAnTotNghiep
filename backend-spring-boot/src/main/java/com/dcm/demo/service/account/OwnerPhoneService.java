package com.dcm.demo.service.account;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Relationship;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.PatientRepository;
import com.dcm.demo.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class OwnerPhoneService {
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9]{8,15}");
    private final ReentrantLock writes = new ReentrantLock();
    private final UserRepository users;
    private final PatientRepository patients;

    public static String canonical(String phone) {
        if (phone != null && phone.matches("\\+84[1-9][0-9]{8,9}")) {
            return "0" + phone.substring(3);
        }
        return phone;
    }

    public static boolean isValid(String phone) {
        return phone != null && PHONE.matcher(phone).matches();
    }

    public static List<String> aliases(String phone) {
        String canonical = canonical(phone);
        if (canonical.matches("0[1-9][0-9]{8,9}")) {
            return List.of(canonical, "+84" + canonical.substring(1));
        }
        return List.of(canonical);
    }

    // Serialize participating writers in one JVM until commit/rollback. Database uniqueness is still required.
    public void serializeWrites() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        writes.lock();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                writes.unlock();
            }
        });
    }

    public String availablePhone(String requested, Integer userId) {
        if (!isValid(requested)) {
            throw new AppException(ErrorCode.ACCOUNT_PHONE_INVALID);
        }
        List<User> owners = users.findAllByPhoneIn(aliases(requested));
        if (owners.stream().anyMatch(owner -> userId == null || !userId.equals(owner.getId()))) {
            throw new AppException(ErrorCode.ACCOUNT_PHONE_IN_USE);
        }
        return canonical(requested);
    }

    public void changeForAccount(User user, String requested) {
        Patient patient = selfPatient(user);
        change(user, patient, requested);
        patients.save(patient);
    }

    public void changeForPatient(Patient patient, String requested) {
        List<Relationship> self = selfLinks(patient.getRelationships());
        if (self.size() != 1 || self.get(0).getUser() == null) {
            throw new AppException(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        }
        User user = self.get(0).getUser();
        change(user, patient, requested);
        users.save(user);
    }

    private void change(User user, Patient patient, String requested) {
        List<Relationship> reverse = selfLinks(patient.getRelationships());
        if (user.getRole() != User.Role.BENH_NHAN || user.getId() == null
                || !Objects.equals(selfPatient(user).getId(), patient.getId())
                || reverse.size() != 1 || !Boolean.TRUE.equals(reverse.get(0).getVerified())
                || reverse.get(0).getUser() == null || !user.getId().equals(reverse.get(0).getUser().getId())
                || !Objects.equals(canonical(user.getPhone()), canonical(patient.getPhone()))) {
            throw new AppException(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        }
        String phone = availablePhone(requested, user.getId());
        if (patients.existsByPhoneInAndIdNot(aliases(phone), patient.getId())) {
            throw new AppException(ErrorCode.ACCOUNT_PATIENT_PHONE_IN_USE);
        }
        user.setPhone(phone);
        patient.setPhone(phone);
    }

    public static List<Relationship> selfLinks(List<Relationship> relationships) {
        return relationships == null ? List.of() : relationships.stream()
                .filter(link -> "BAN_THAN".equals(link.getRelational())).toList();
    }

    public static Patient selfPatient(User user) {
        List<Relationship> links = selfLinks(user.getRelationships());
        if (links.size() != 1 || !Boolean.TRUE.equals(links.get(0).getVerified())
                || links.get(0).getPatient() == null || links.get(0).getPatient().getId() == null
                || links.get(0).getUser() == null || !Objects.equals(user.getId(), links.get(0).getUser().getId())) {
            throw new AppException(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        }
        return links.get(0).getPatient();
    }

    /**
     * CODEX-REVIEW-FIX: quy tắc DUY NHẤT xác định hồ sơ chính chủ của một tài khoản, dùng chung cho đăng nhập mật khẩu, OTP,
     * {@code /api/patients/me} và {@code /api/appointments/me}.
     * <ol>
     *   <li>Có liên kết BAN_THAN: chỉ dùng liên kết đó và phải hợp lệ ({@link #selfPatient}: đúng một, đã xác thực, đúng
     *       tài khoản); mâu thuẫn → 409, không rơi về tra theo số.</li>
     *   <li>Tài khoản cũ chưa có BAN_THAN: tra hồ sơ theo số của tài khoản, nhưng CHỈ dùng hồ sơ đó khi tài khoản có liên kết
     *       đăng ký cũ ({@link #hasLegacySelfLink}) tới đúng hồ sơ ấy. Số chỉ trùng với hồ sơ khác, liên kết chưa xác thực,
     *       liên kết người thân hoặc trùng nhiều hồ sơ → 409.</li>
     *   <li>Chưa có số hoặc không tìm thấy hồ sơ nào → {@code null} (nơi gọi quyết định: 403 khi đăng nhập, danh sách rỗng…).</li>
     * </ol>
     * @param findByPhone tra hồ sơ theo số (Spring Data ném {@link IncorrectResultSizeDataAccessException} khi trùng nhiều dòng)
     */
    public static Patient ownerPatient(User user, Function<String, Patient> findByPhone) {
        if (!selfLinks(user.getRelationships()).isEmpty()) {
            return selfPatient(user);
        }
        if (user.getPhone() == null || user.getPhone().isBlank()) {
            return null;
        }
        Patient byPhone;
        try {
            byPhone = findByPhone.apply(user.getPhone());
        } catch (IncorrectResultSizeDataAccessException e) {
            throw new AppException(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        }
        if (byPhone == null) {
            return null;
        }
        if (!hasLegacySelfLink(user, byPhone)) {
            throw new AppException(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT);
        }
        return byPhone;
    }

    /**
     * Liên kết đăng ký cũ ({@code PatientServiceImpl.createPatient}: vai_tro NULL/rỗng, đã xác thực) của CHÍNH tài khoản tới
     * ĐÚNG hồ sơ. Liên kết người thân (CON, ME, NGUOI_THAN…) không phải hồ sơ chính chủ.
     */
    private static boolean hasLegacySelfLink(User user, Patient patient) {
        if (user.getRelationships() == null || patient.getId() == null) {
            return false;
        }
        List<Integer> linkedIds = user.getRelationships().stream()
                .filter(link -> (link.getRelational() == null || link.getRelational().isBlank())
                        && Boolean.TRUE.equals(link.getVerified())
                        && link.getUser() != null && Objects.equals(link.getUser().getId(), user.getId())
                        && link.getPatient() != null)
                .map(link -> link.getPatient().getId())
                .distinct().toList();
        return linkedIds.size() == 1 && patient.getId().equals(linkedIds.get(0));
    }
}
