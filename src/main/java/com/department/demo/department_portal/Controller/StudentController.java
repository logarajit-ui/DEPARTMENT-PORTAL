package com.department.demo.department_portal.Controller;

import com.department.demo.department_portal.Model.Student;
import com.department.demo.department_portal.Repository.PortalJdbcRepository;
import com.department.demo.department_portal.Service.StudentService;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Controller
@CrossOrigin(origins = "*")
public class StudentController {

    private final StudentService studentService;
    private final PortalJdbcRepository portalJdbcRepository;
    private final JdbcTemplate jdbcTemplate;

    private String sessionRole(HttpSession session) {
        Object role = session.getAttribute("portalRole");
        return role == null ? "" : role.toString().toUpperCase();
    }

    @SuppressWarnings("unchecked")
    private Long sessionStudentId(HttpSession session) {
        Object value = session.getAttribute("portalUser");
        if (!(value instanceof Map<?, ?> user)) return null;
        Object id = user.get("id");
        try { return id == null ? null : Long.valueOf(id.toString()); }
        catch (Exception ex) { return null; }
    }

    private boolean isHod(HttpSession session) { return "HOD".equals(sessionRole(session)); }
    private boolean loggedIn(HttpSession session) { return session.getAttribute("portalUser") != null; }
    private boolean canViewStudent(HttpSession session, Long studentId) {
        return isHod(session) || ("STUDENT".equals(sessionRole(session)) && studentId.equals(sessionStudentId(session)));
    }
    private ResponseEntity<?> loginRequired() { return ResponseEntity.status(401).body(Map.of("message", "Please login first.")); }
    private ResponseEntity<?> hodRequired() { return ResponseEntity.status(403).body(Map.of("message", "HOD access required.")); }
    private ResponseEntity<?> ownProfileOnly() { return ResponseEntity.status(403).body(Map.of("message", "You can view only your own profile.")); }

    public StudentController(
            StudentService studentService,
            PortalJdbcRepository portalJdbcRepository,
            JdbcTemplate jdbcTemplate) {

        this.studentService = studentService;
        this.portalJdbcRepository = portalJdbcRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    public void createBirthdayWishTables() {
        jdbcTemplate.execute(
            "CREATE TABLE IF NOT EXISTS birthday_wishes (" +
            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
            "sender_id BIGINT NOT NULL, " +
            "receiver_id BIGINT NOT NULL, " +
            "message TEXT NOT NULL, " +
            "is_read BOOLEAN NOT NULL DEFAULT FALSE, " +
            "sent_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
            "INDEX idx_birthday_wishes_receiver (receiver_id), " +
            "INDEX idx_birthday_wishes_sender (sender_id), " +
            "CONSTRAINT fk_birthday_wishes_sender FOREIGN KEY (sender_id) REFERENCES students(id) ON DELETE CASCADE, " +
            "CONSTRAINT fk_birthday_wishes_receiver FOREIGN KEY (receiver_id) REFERENCES students(id) ON DELETE CASCADE" +
            ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
        );
        jdbcTemplate.execute(
            "CREATE TABLE IF NOT EXISTS birthday_wish_replies (" +
            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
            "wish_id BIGINT NOT NULL, " +
            "sender_id BIGINT NOT NULL, " +
            "receiver_id BIGINT NOT NULL, " +
            "message TEXT NOT NULL, " +
            "is_read BOOLEAN NOT NULL DEFAULT FALSE, " +
            "sent_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
            "INDEX idx_bwr_receiver (receiver_id), " +
            "INDEX idx_bwr_wish (wish_id), " +
            "CONSTRAINT fk_bwr_wish FOREIGN KEY (wish_id) REFERENCES birthday_wishes(id) ON DELETE CASCADE, " +
            "CONSTRAINT fk_bwr_sender FOREIGN KEY (sender_id) REFERENCES students(id) ON DELETE CASCADE, " +
            "CONSTRAINT fk_bwr_receiver FOREIGN KEY (receiver_id) REFERENCES students(id) ON DELETE CASCADE" +
            ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
        );
        try { PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate); } catch (Exception ignored) {}
    }

    @GetMapping("/api/students/test")
    @ResponseBody
    public ResponseEntity<?> test() {
        return ResponseEntity.ok(Map.of("message", "Student API is working"));
    }

    @PostMapping("/api/students/login")
    @ResponseBody
    public ResponseEntity<?> login(
            @RequestBody Map<String, String> data,
            HttpSession session) {

        try {
            String registerNo = data.get("registerNo");
            String dateOfBirth = data.get("dateOfBirth");

            if (registerNo == null || registerNo.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Register number is required"));
            }
            if (dateOfBirth == null || dateOfBirth.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Date of birth is required"));
            }

            LocalDate dob;
            try {
                dob = LocalDate.parse(dateOfBirth.trim());
            } catch (Exception e) {
                return ResponseEntity.badRequest().body(Map.of("message", "Invalid date of birth"));
            }

            Optional<Student> student = studentService.login(registerNo.trim(), dob);
            if (student.isEmpty()) {
                return ResponseEntity.status(401).body(Map.of("message", "Invalid register number or date of birth"));
            }

            Map<String, Object> studentPayload = createStudentResponse(student.get());
            session.setAttribute("portalUser", studentPayload);
            session.setAttribute("portalRole", "STUDENT");

            return ResponseEntity.ok(studentPayload);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Login failed"));
        }
    }

    @PostMapping("/api/students/role-login")
    @ResponseBody
    public ResponseEntity<?> roleLogin(
            @RequestBody Map<String, String> data,
            HttpSession session) {

        try {
            String role = data.get("role");
            String collegeId = data.get("collegeId");
            String dateOfBirth = data.get("dateOfBirth");

            if (role == null || role.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Role is required"));
            }
            role = role.trim().toUpperCase();
            if (!role.equals("ADMIN") && !role.equals("HOD")) {
                return ResponseEntity.badRequest().body(Map.of("message", "Invalid role"));
            }
            if (collegeId == null || collegeId.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "College ID is required"));
            }
            if (dateOfBirth == null || dateOfBirth.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Date of birth is required"));
            }

            LocalDate dob;
            try {
                dob = LocalDate.parse(dateOfBirth.trim());
            } catch (Exception e) {
                return ResponseEntity.badRequest().body(Map.of("message", "Invalid date of birth. Use YYYY-MM-DD"));
            }

            String sql = "SELECT id, college_id, name, date_of_birth, role " +
                         "FROM users WHERE college_id = ? AND date_of_birth = ? AND UPPER(role) = UPPER(?)";

            List<Map<String, Object>> users = jdbcTemplate.queryForList(sql, collegeId.trim(), dob, role);
            if (users.isEmpty()) {
                return ResponseEntity.status(401).body(Map.of("success", false, "message", "Invalid " + role + " login"));
            }

            Map<String, Object> user = users.get(0);
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "Login successful");
            response.put("id", user.get("id"));
            response.put("collegeId", user.get("college_id"));
            response.put("name", user.get("name"));
            response.put("role", user.get("role"));

            session.setAttribute("portalUser", response);
            session.setAttribute("portalRole", String.valueOf(user.get("role")).toUpperCase());

            return ResponseEntity.ok(response);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("success", false, "message", "Admin/HOD login failed: " + e.getMessage()));
        }
    }

    @GetMapping("/api/students/department/{department}")
    @ResponseBody
    public ResponseEntity<?> getStudentsByDepartment(@PathVariable String department, HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        try {
            List<Student> students = studentService.getStudentsByDepartment(department);
            List<Map<String, Object>> response;
            if (isHod(session)) {
                response = students.stream().map(this::createStudentResponse).toList();
            } else if ("STUDENT".equals(sessionRole(session))) {
                response = students.stream().map(st -> {
                    Map<String, Object> item = new HashMap<>();
                    item.put("id", st.getId());
                    item.put("registerNo", st.getRegisterNo());
                    item.put("name", st.getName());
                    item.put("department", st.getDepartment());
                    item.put("year", st.getYear());
                    item.put("section", st.getSection());
                    return item;
                }).toList();
            } else {
                return ResponseEntity.status(403).body(Map.of("message", "Access denied."));
            }
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load students"));
        }
    }

    @GetMapping("/api/students/{id}")
    @ResponseBody
    public ResponseEntity<?> getStudentById(@PathVariable Long id, HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        if (!canViewStudent(session, id)) return ownProfileOnly();
        try {
            Optional<Student> student = studentService.getStudentById(id);
            if (student.isEmpty()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(createStudentResponse(student.get()));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load student"));
        }
    }

    @PutMapping("/api/students/{id}/profile")
    @ResponseBody
    public ResponseEntity<?> updateStudentProfile(@PathVariable Long id, @RequestBody Map<String, String> data, HttpSession session) {
        if (!isHod(session)) return hodRequired();
        try {
            Optional<Student> student = studentService.getStudentById(id);
            if (student.isEmpty()) return ResponseEntity.notFound().build();
            Student updated = studentService.updateStudentProfile(id, data);
            return ResponseEntity.ok(createStudentResponse(updated));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to update student profile"));
        }
    }

    @PostMapping(value = "/api/students/{studentId}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseBody
    public ResponseEntity<?> uploadPhoto(@PathVariable Long studentId, @RequestParam("file") MultipartFile file, HttpSession session) {
        if (!isHod(session)) return hodRequired();
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            if (file == null || file.isEmpty()) return ResponseEntity.badRequest().body(Map.of("message", "Photo file is required"));
            if (file.getContentType() == null || !file.getContentType().startsWith("image/")) {
                return ResponseEntity.badRequest().body(Map.of("message", "Only image files are allowed"));
            }
            portalJdbcRepository.savePhoto(studentId, file);
            return ResponseEntity.ok(Map.of("message", "Photo uploaded successfully"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to upload photo"));
        }
    }

    @GetMapping("/api/students/{studentId}/photos")
    @ResponseBody
    public ResponseEntity<?> getPhotos(@PathVariable Long studentId, HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        if (!canViewStudent(session, studentId)) return ownProfileOnly();
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(portalJdbcRepository.getPhotos(studentId));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load photos"));
        }
    }

    @GetMapping("/api/photos/{id}")
    public ResponseEntity<byte[]> getPhoto(@PathVariable Long id, HttpSession session) {
        if (!loggedIn(session)) return ResponseEntity.status(401).build();
        Map<String, Object> photo = portalJdbcRepository.getPhoto(id);
        if (photo == null) return ResponseEntity.notFound().build();
        Object ownerValue = photo.get("student_id");
        if (ownerValue == null && !isHod(session) && !"FACULTY".equals(sessionRole(session))) return ResponseEntity.status(403).build();
        if (ownerValue != null && !"FACULTY".equals(sessionRole(session)) && !canViewStudent(session, Long.valueOf(ownerValue.toString()))) return ResponseEntity.status(403).build();
        byte[] data = (byte[]) photo.get("file_data");
        String fileType = (String) photo.get("file_type");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, fileType != null ? fileType : "image/jpeg")
                .body(data);
    }

    @PostMapping(value = "/api/students/{studentId}/gallery", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseBody
    public ResponseEntity<?> uploadGallery(@PathVariable Long studentId, @RequestParam("file") MultipartFile file,
                                           @RequestParam(required = false) String title,
                                           @RequestParam(required = false) String description, HttpSession session) {
        if (!isHod(session)) return hodRequired();
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            if (file == null || file.isEmpty()) return ResponseEntity.badRequest().body(Map.of("message", "Gallery image is required"));
            portalJdbcRepository.saveGallery(studentId, title, description, file);
            return ResponseEntity.ok(Map.of("message", "Gallery image uploaded successfully"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to upload gallery image"));
        }
    }

    @GetMapping("/api/students/{studentId}/gallery")
    @ResponseBody
    public ResponseEntity<?> getGallery(@PathVariable Long studentId, HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        if (!canViewStudent(session, studentId)) return ownProfileOnly();
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(portalJdbcRepository.getGallery(studentId));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load gallery"));
        }
    }

    @GetMapping("/api/gallery/{id}")
    public ResponseEntity<byte[]> getGalleryFile(@PathVariable Long id, HttpSession session) {
        if (!loggedIn(session)) return ResponseEntity.status(401).build();
        Map<String, Object> image = portalJdbcRepository.getGalleryFile(id);
        if (image == null) return ResponseEntity.notFound().build();
        Object ownerValue = image.get("student_id");
        if (ownerValue == null && !isHod(session) && !"FACULTY".equals(sessionRole(session))) return ResponseEntity.status(403).build();
        if (ownerValue != null && !"FACULTY".equals(sessionRole(session)) && !canViewStudent(session, Long.valueOf(ownerValue.toString()))) return ResponseEntity.status(403).build();
        byte[] data = (byte[]) image.get("file_data");
        String fileType = (String) image.get("file_type");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, fileType != null ? fileType : "image/jpeg")
                .body(data);
    }

    @PostMapping(value = "/api/students/{studentId}/certificates", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseBody
    public ResponseEntity<?> uploadCertificate(@PathVariable Long studentId, @RequestParam("file") MultipartFile file,
                                               @RequestParam(required = false) String title,
                                               @RequestParam(required = false) String description, HttpSession session) {
        if (!isHod(session)) return hodRequired();
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            if (file == null || file.isEmpty()) return ResponseEntity.badRequest().body(Map.of("message", "Certificate PDF is required"));
            String contentType = file.getContentType();
            String fileName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
            if (!MediaType.APPLICATION_PDF_VALUE.equalsIgnoreCase(contentType) && !fileName.endsWith(".pdf")) {
                return ResponseEntity.badRequest().body(Map.of("message", "Only PDF files are allowed"));
            }
            portalJdbcRepository.saveCertificate(studentId, title, description, file);
            return ResponseEntity.ok(Map.of("message", "Certificate uploaded successfully"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to upload certificate"));
        }
    }

    @GetMapping("/api/students/{studentId}/certificates")
    @ResponseBody
    public ResponseEntity<?> getCertificates(@PathVariable Long studentId, HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        if (!canViewStudent(session, studentId)) return ownProfileOnly();
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(portalJdbcRepository.getCertificates(studentId));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load certificates"));
        }
    }

    @GetMapping("/api/certificates/{id}")
    public ResponseEntity<byte[]> getCertificate(@PathVariable Long id, HttpSession session) {
        if (!loggedIn(session)) return ResponseEntity.status(401).build();
        Map<String, Object> certificate = portalJdbcRepository.getCertificate(id);
        if (certificate == null) return ResponseEntity.notFound().build();
        Object ownerValue = certificate.get("student_id");
        if (ownerValue == null && !isHod(session) && !"FACULTY".equals(sessionRole(session))) return ResponseEntity.status(403).build();
        if (ownerValue != null && !"FACULTY".equals(sessionRole(session)) && !canViewStudent(session, Long.valueOf(ownerValue.toString()))) return ResponseEntity.status(403).build();
        byte[] data = (byte[]) certificate.get("file_data");
        String fileType = (String) certificate.get("file_type");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, fileType != null ? fileType : "application/pdf")
                .body(data);
    }

    @PostMapping("/api/students/{studentId}/leave")
    @ResponseBody
    public ResponseEntity<?> applyLeave(
            @PathVariable Long studentId,
            @RequestParam String fromDate,
            @RequestParam String toDate,
            @RequestParam String reason) {

        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            if (reason == null || reason.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Leave reason is required"));
            }

            LocalDate from = LocalDate.parse(fromDate);
            LocalDate to = LocalDate.parse(toDate);
            if (to.isBefore(from)) {
                return ResponseEntity.badRequest().body(Map.of("message", "To date cannot be before from date"));
            }

            portalJdbcRepository.saveLeave(studentId, from, to, reason.trim());

            jdbcTemplate.update(
                "UPDATE leave_requests " +
                "SET faculty_status = COALESCE(faculty_status, 'PENDING'), " +
                "status = CASE WHEN status IS NULL OR status = '' THEN 'PENDING' ELSE status END " +
                "WHERE student_id = ? AND from_date = ? AND to_date = ? " +
                "ORDER BY id DESC LIMIT 1",
                studentId, java.sql.Date.valueOf(from), java.sql.Date.valueOf(to)
            );

            return ResponseEntity.ok(Map.of(
                    "message", "Leave request submitted to faculty for approval",
                    "nextApprover", "FACULTY"
            ));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to submit leave request"));
        }
    }

    @GetMapping("/api/students/{studentId}/leaves")
    @ResponseBody
    public ResponseEntity<?> getLeaves(@PathVariable Long studentId) {
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(portalJdbcRepository.getLeaves(studentId));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load leave requests"));
        }
    }

    @GetMapping("/api/students/birthdays/today")
    @ResponseBody
    public ResponseEntity<?> getTodaysBirthdays() {
        try {
            List<Student> students = studentService.getTodaysBirthdays();
            List<Map<String, Object>> response = students.stream().map(student -> {
                Map<String, Object> data = new HashMap<>();
                data.put("id", student.getId());
                data.put("registerNo", student.getRegisterNo());
                data.put("name", student.getName());
                data.put("dateOfBirth", student.getDateOfBirth());
                data.put("department", student.getDepartment());
                data.put("year", student.getYear());
                data.put("section", student.getSection());
                return data;
            }).toList();
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load today's birthdays"));
        }
    }

    @PostMapping("/api/students/{receiverId}/birthday-wishes")
    @ResponseBody
    public ResponseEntity<?> sendBirthdayWish(@PathVariable Long receiverId, @RequestParam Long senderId, @RequestParam String message) {
        try {
            if (message == null || message.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Birthday message is required"));
            }
            if (studentService.getStudentById(senderId).isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Sender student not found"));
            }
            if (studentService.getStudentById(receiverId).isEmpty()) return ResponseEntity.notFound().build();
            if (senderId.equals(receiverId)) {
                return ResponseEntity.badRequest().body(Map.of("message", "You cannot send a birthday wish to yourself"));
            }
            portalJdbcRepository.saveBirthdayWish(senderId, receiverId, message.trim());
            return ResponseEntity.ok(Map.of("message", "Birthday wish sent successfully"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to send birthday wish"));
        }
    }

    @GetMapping("/api/students/{studentId}/birthday-wishes")
    @ResponseBody
    public ResponseEntity<?> getBirthdayWishes(@PathVariable Long studentId) {
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(portalJdbcRepository.getBirthdayWishes(studentId));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load birthday wishes"));
        }
    }

    @GetMapping("/api/students/{studentId}/birthday-wishes/unread-count")
    @ResponseBody
    public ResponseEntity<?> getUnreadBirthdayWishCount(@PathVariable Long studentId) {
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            int count = portalJdbcRepository.getUnreadBirthdayWishCount(studentId);
            return ResponseEntity.ok(Map.of("count", count));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load birthday wish count"));
        }
    }

    @PutMapping("/api/birthday-wishes/{wishId}/read")
    @ResponseBody
    public ResponseEntity<?> markBirthdayWishAsRead(@PathVariable Long wishId, @RequestParam Long studentId) {
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            portalJdbcRepository.markBirthdayWishAsRead(wishId, studentId);
            return ResponseEntity.ok(Map.of("message", "Birthday wish marked as read"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to update birthday wish"));
        }
    }

    @PostMapping("/api/birthday-wishes/{wishId}/replies")
    @ResponseBody
    public ResponseEntity<?> replyToBirthdayWish(@PathVariable Long wishId, @RequestParam Long studentId, @RequestParam String message) {
        try {
            if (message == null || message.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Reply message is required"));
            }
            if (message.trim().length() > 1000) {
                return ResponseEntity.badRequest().body(Map.of("message", "Reply must be 1000 characters or less"));
            }
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            if (!portalJdbcRepository.birthdayWishBelongsTo(wishId, studentId)) {
                return ResponseEntity.status(403).body(Map.of("message", "You can reply only to a wish sent to you"));
            }
            Long originalSenderId = jdbcTemplate.queryForObject(
                    "SELECT sender_id FROM birthday_wishes WHERE id = ?", Long.class, wishId);
            portalJdbcRepository.saveBirthdayWishReply(wishId, studentId, originalSenderId, message.trim());
            return ResponseEntity.ok(Map.of("message", "Reply sent successfully"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to send birthday wish reply"));
        }
    }

    @GetMapping("/api/students/{studentId}/birthday-wish-replies")
    @ResponseBody
    public ResponseEntity<?> getBirthdayWishReplies(@PathVariable Long studentId) {
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(portalJdbcRepository.getBirthdayWishReplies(studentId));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load birthday wish replies"));
        }
    }

    @GetMapping("/api/students/{studentId}/birthday-wish-replies/unread-count")
    @ResponseBody
    public ResponseEntity<?> getUnreadBirthdayWishReplyCount(@PathVariable Long studentId) {
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(Map.of("count", portalJdbcRepository.getUnreadBirthdayWishReplyCount(studentId)));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load reply notification count"));
        }
    }

    @PutMapping("/api/birthday-wish-replies/{replyId}/read")
    @ResponseBody
    public ResponseEntity<?> markBirthdayWishReplyAsRead(@PathVariable Long replyId, @RequestParam Long studentId) {
        try {
            if (studentService.getStudentById(studentId).isEmpty()) return ResponseEntity.notFound().build();
            portalJdbcRepository.markBirthdayWishReplyAsRead(replyId, studentId);
            return ResponseEntity.ok(Map.of("message", "Reply marked as read"));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to mark reply as read"));
        }
    }

    @GetMapping("/api/students/internal-marks/my")
    @ResponseBody
    public ResponseEntity<?> getMyInternalMarks(HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        Long studentId = sessionStudentId(session);
        if (studentId == null && session.getAttribute("portalUser") instanceof Map<?, ?> user) {
            Object regObj = user.get("registerNo");
            if (regObj != null) {
                try {
                    studentId = jdbcTemplate.queryForObject(
                        "SELECT id FROM students WHERE TRIM(register_no) = TRIM(?) LIMIT 1",
                        Long.class, String.valueOf(regObj)
                    );
                } catch (Exception ignored) {
                }
            }
        }
        if (studentId == null) {
            return ResponseEntity.status(403).body(Map.of("message", "Student session not found."));
        }
        try {
            List<Map<String, Object>> marks = jdbcTemplate.queryForList(
                "SELECT id, student_id AS studentId, faculty_id AS facultyId, subject, " +
                "internal1, internal2, assignment, assignment1, assignment2, assignment3, " +
                "assignment_given AS assignmentGiven, marks_allocated AS marksAllocated, " +
                "updated_at AS updatedAt " +
                "FROM student_internal_marks WHERE student_id = ? ORDER BY subject ASC, id DESC",
                studentId
            );
            return ResponseEntity.ok(marks);
        } catch (Exception ex) {
            ex.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load internal marks."));
        }
    }

    private Map<String, Object> createStudentResponse(Student student) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", student.getId());
        data.put("registerNo", student.getRegisterNo());
        data.put("name", student.getName());
        data.put("dateOfBirth", student.getDateOfBirth());
        data.put("department", student.getDepartment());
        data.put("year", student.getYear());
        data.put("section", student.getSection());
        data.put("achievements", student.getAchievements());
        data.put("activities", student.getActivities());
        data.put("certificates", student.getCertificates());
        data.put("internship", student.getInternship());
        return data;
    }

    @GetMapping("/api/students/{studentId}/attendance")
    @ResponseBody
    public ResponseEntity<?> getStudentAttendance(@PathVariable Long studentId, HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        if (!canViewStudent(session, studentId)) return ownProfileOnly();
        try {
            if (studentService.getStudentById(studentId).isEmpty()) {
                return ResponseEntity.status(404).body(Map.of("message", "Student not found."));
            }
            List<Map<String, Object>> records = jdbcTemplate.queryForList(
                "SELECT id, DATE_FORMAT(attendance_date, '%Y-%m-%d') AS date, status " +
                "FROM faculty_attendance WHERE student_id = ? ORDER BY attendance_date DESC, id DESC",
                studentId
            );
            int presentDays = 0;
            int absentDays = 0;
            for (Map<String, Object> row : records) {
                String st = String.valueOf(row.get("status")).trim().toUpperCase();
                if ("PRESENT".equals(st)) presentDays++;
                else if ("ABSENT".equals(st)) absentDays++;
            }
            int totalDays = presentDays + absentDays;
            double percentage = totalDays == 0 ? 0.0 : Math.round((presentDays * 1000.0) / totalDays) / 10.0;

            Map<String, Object> response = new HashMap<>();
            response.put("studentId", studentId);
            response.put("presentDays", presentDays);
            response.put("absentDays", absentDays);
            response.put("totalDays", totalDays);
            response.put("percentage", percentage);
            response.put("records", records);
            return ResponseEntity.ok(response);
        } catch (Exception ex) {
            ex.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Unable to load attendance records."));
        }
    }

    @GetMapping("/api/students/attendance/my")
    @ResponseBody
    public ResponseEntity<?> getMyStudentAttendance(HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        Long studentId = sessionStudentId(session);
        if (studentId == null) return ResponseEntity.status(403).body(Map.of("message", "Student session not found."));
        return getStudentAttendance(studentId, session);
    }

    @GetMapping("/api/students/queries/my")
    @ResponseBody
    public ResponseEntity<?> getMyQueries(HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        Long studentId = sessionStudentId(session);
        if (studentId == null) return ResponseEntity.status(403).body(Map.of("message", "Student session not found."));
        PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT id, student_id AS studentId, subject, title, description, status, " +
            "current_stage AS currentStage, faculty_name AS facultyName, faculty_reply AS facultyReply, " +
            "hod_name AS hodName, hod_reply AS hodReply, " +
            "DATE_FORMAT(created_at, '%Y-%m-%d') AS createdAt, " +
            "DATE_FORMAT(updated_at, '%Y-%m-%d') AS updatedAt, " +
            "DATE_FORMAT(solved_at, '%Y-%m-%d') AS solvedAt " +
            "FROM student_queries WHERE student_id = ? ORDER BY id DESC",
            studentId
        );
        return ResponseEntity.ok(rows);
    }

    @PostMapping("/api/students/queries")
    @ResponseBody
    public ResponseEntity<?> createStudentQuery(@RequestBody Map<String, Object> body, HttpSession session) {
        if (!loggedIn(session)) return loginRequired();
        if (!"STUDENT".equals(sessionRole(session))) {
            return ResponseEntity.status(403).body(Map.of("message", "Student access required."));
        }
        Long studentId = sessionStudentId(session);
        if (studentId == null) return ResponseEntity.status(403).body(Map.of("message", "Student session not found."));
        PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate);
        String subject = String.valueOf(body.getOrDefault("subject", "General")).trim();
        String title = String.valueOf(body.getOrDefault("title", "")).trim();
        String description = String.valueOf(body.getOrDefault("description", "")).trim();
        if (title.isBlank() || description.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Query title and description are required."));
        }
        if (title.length() > 200) title = title.substring(0, 200);
        if (subject.isBlank()) subject = "General";
        jdbcTemplate.update(
            "INSERT INTO student_queries (student_id, subject, title, description, status, current_stage) " +
            "VALUES (?, ?, ?, ?, 'PENDING', 'FACULTY')",
            studentId, subject, title, description
        );
        return ResponseEntity.ok(Map.of(
            "success", true,
            "status", "PENDING",
            "currentStage", "FACULTY",
            "message", "Query submitted to Faculty."
        ));
    }
}
