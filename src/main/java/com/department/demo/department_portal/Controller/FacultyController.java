package com.department.demo.department_portal.Controller;

import com.department.demo.department_portal.Repository.PortalJdbcRepository;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/faculty")
@CrossOrigin(origins = "*")
public class FacultyController {

    private final JdbcTemplate jdbcTemplate;

    public FacultyController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    public void createFacultyTablesIfMissing() {
        jdbcTemplate.execute(
            "CREATE TABLE IF NOT EXISTS student_internal_marks (" +
            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
            "student_id BIGINT NOT NULL, " +
            "faculty_id BIGINT NOT NULL, " +
            "subject VARCHAR(150) NOT NULL, " +
            "internal1 DECIMAL(5,2) NOT NULL DEFAULT 0, " +
            "internal2 DECIMAL(5,2) NOT NULL DEFAULT 0, " +
            "assignment DECIMAL(5,2) NOT NULL DEFAULT 0, " +
            "assignment1 DECIMAL(5,2), " +
            "assignment2 DECIMAL(5,2), " +
            "assignment3 DECIMAL(5,2), " +
            "assignment_given BOOLEAN NOT NULL DEFAULT FALSE, " +
            "marks_allocated BOOLEAN NOT NULL DEFAULT TRUE, " +
            "updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, " +
            "UNIQUE KEY uq_student_subject (student_id, subject)" +
            ") ENGINE=InnoDB"
        );
        ensureColumnExists("student_internal_marks", "assignment1", "DECIMAL(5,2) NULL");
        ensureColumnExists("student_internal_marks", "assignment2", "DECIMAL(5,2) NULL");
        ensureColumnExists("student_internal_marks", "assignment3", "DECIMAL(5,2) NULL");
        ensureColumnExists("student_internal_marks", "assignment_given", "BOOLEAN NOT NULL DEFAULT FALSE");
        ensureColumnExists("student_internal_marks", "marks_allocated", "BOOLEAN NOT NULL DEFAULT TRUE");

        jdbcTemplate.execute(
            "CREATE TABLE IF NOT EXISTS faculty_attendance (" +
            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
            "student_id BIGINT NOT NULL, " +
            "faculty_id BIGINT NOT NULL, " +
            "attendance_date DATE NOT NULL, " +
            "status VARCHAR(20) NOT NULL, " +
            "updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, " +
            "UNIQUE KEY uq_student_date (student_id, attendance_date)" +
            ") ENGINE=InnoDB"
        );
        jdbcTemplate.execute(
            "CREATE TABLE IF NOT EXISTS student_fines (" +
            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
            "student_id BIGINT NOT NULL, " +
            "faculty_id BIGINT NOT NULL, " +
            "reason VARCHAR(255) NOT NULL, " +
            "amount DECIMAL(10,2) NOT NULL DEFAULT 0, " +
            "status VARCHAR(20) NOT NULL DEFAULT 'PENDING', " +
            "payment_method VARCHAR(30), " +
            "upi_reference VARCHAR(120), " +
            "payment_reference VARCHAR(120), " +
            "paid_at TIMESTAMP NULL, " +
            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP" +
            ") ENGINE=InnoDB"
        );
        ensureColumnExists("student_fines", "payment_reference", "VARCHAR(120) NULL");
        ensureColumnExists("student_fines", "paid_at", "TIMESTAMP NULL");
        ensureColumnExists("leave_requests", "faculty_status", "VARCHAR(30) NOT NULL DEFAULT 'PENDING'");
        ensureColumnExists("leave_requests", "faculty_reason", "VARCHAR(1000) NULL");
        ensureColumnExists("leave_requests", "hod_reason", "VARCHAR(1000) NULL");
        ensureColumnExists("leave_requests", "approved_at", "TIMESTAMP NULL");
        ensureColumnExists("students", "parent_phone", "VARCHAR(30) NULL");
        PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate);
        PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate);
    }

    private void ensureColumnExists(String tableName, String columnName, String columnDefinition) {
        try {
            Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, tableName, columnName
            );
            if (cnt != null && cnt == 0) {
                jdbcTemplate.execute("ALTER TABLE " + tableName + " ADD COLUMN " + columnName + " " + columnDefinition);
            }
        } catch (Exception ignored) {
        }
    }

    @GetMapping("/students")
    public ResponseEntity<?> getFacultyStudents(HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();

        try {
            List<Map<String, Object>> students = jdbcTemplate.queryForList(
                "SELECT id, register_no AS registerNo, name, date_of_birth AS dateOfBirth, " +
                "department, year, section FROM students " +
                "WHERE LOWER(TRIM(department)) = LOWER(TRIM(?)) " +
                "OR LOWER(TRIM(department)) LIKE LOWER(CONCAT('%', TRIM(?), '%')) " +
                "OR LOWER(TRIM(?)) LIKE LOWER(CONCAT('%', TRIM(department), '%')) " +
                "ORDER BY name",
                faculty.department(), faculty.department(), faculty.department()
            );

            if (students.isEmpty()) {
                students = jdbcTemplate.queryForList(
                    "SELECT id, register_no AS registerNo, name, date_of_birth AS dateOfBirth, " +
                    "department, year, section FROM students ORDER BY name"
                );
            }
            return ResponseEntity.ok(students);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "Unable to load students: " + e.getMessage()));
        }
    }

    @GetMapping("/attendance")
    public ResponseEntity<?> getFacultyAttendance(
            @RequestParam(required = false) String date,
            HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();

        LocalDate targetDate;
        try {
            targetDate = (date == null || date.isBlank()) ? LocalDate.now() : LocalDate.parse(date.trim());
        } catch (Exception e) {
            targetDate = LocalDate.now();
        }

        return ResponseEntity.ok(PortalJdbcRepository.getAttendanceRecordsForDate(jdbcTemplate, targetDate));
    }

    @PostMapping("/attendance/record")
    public ResponseEntity<?> saveFacultyAttendanceRecord(@RequestBody Map<String, Object> body, HttpSession session) {
        return saveAttendanceInternal(body, session);
    }

    private ResponseEntity<?> saveAttendanceInternal(Map<String, Object> body, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        try {
            Long studentId = Long.valueOf(String.valueOf(body.get("studentId")));
            String dateStr = String.valueOf(body.getOrDefault("date", LocalDate.now().toString())).trim();
            String status = String.valueOf(body.get("status")).trim().toUpperCase();
            if (!"PRESENT".equals(status) && !"ABSENT".equals(status)) {
                return ResponseEntity.badRequest().body(Map.of("message", "Status must be PRESENT or ABSENT."));
            }
            LocalDate attDate = LocalDate.parse(dateStr);
            jdbcTemplate.update(
                "INSERT INTO faculty_attendance (student_id, faculty_id, attendance_date, status) " +
                "VALUES (?, ?, ?, ?) " +
                "ON DUPLICATE KEY UPDATE faculty_id = VALUES(faculty_id), status = VALUES(status), updated_at = CURRENT_TIMESTAMP",
                studentId, faculty.id(), Date.valueOf(attDate), status
            );
            return ResponseEntity.ok(Map.of("success", true, "message", "Attendance saved."));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.badRequest().body(Map.of("message", "Unable to save attendance."));
        }
    }

    @GetMapping("/fines")
    public ResponseEntity<?> getFacultyFines(HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        try {
            List<Map<String, Object>> fines = jdbcTemplate.queryForList(
                "SELECT f.id, f.student_id AS studentId, s.name AS studentName, s.register_no AS registerNo, " +
                "f.reason, f.amount, f.status, f.payment_method AS paymentMethod, " +
                "f.upi_reference AS upiReference, COALESCE(f.payment_reference, f.upi_reference) AS paymentReference, " +
                "DATE_FORMAT(f.paid_at, '%Y-%m-%d') AS paidAt, DATE_FORMAT(f.created_at, '%Y-%m-%d') AS createdAt " +
                "FROM student_fines f LEFT JOIN students s ON f.student_id = s.id ORDER BY f.id DESC"
            );
            return ResponseEntity.ok(fines);
        } catch (Exception e) {
            return ResponseEntity.ok(List.of());
        }
    }

    @PostMapping("/fines")
    public ResponseEntity<?> addFacultyFine(@RequestBody Map<String, Object> body, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        try {
            Object rawStudentId = body.get("studentId") != null ? body.get("studentId") : body.get("student_id");
            if (rawStudentId == null || String.valueOf(rawStudentId).isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Student ID is required."));
            }
            Long studentId = Long.valueOf(String.valueOf(rawStudentId).trim());
            Integer studentExists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM students WHERE id = ?", Integer.class, studentId
            );
            if (studentExists == null || studentExists == 0) {
                return ResponseEntity.badRequest().body(Map.of("message", "Selected student does not exist."));
            }
            String reason = String.valueOf(body.getOrDefault("reason", "")).trim();
            Object rawAmount = body.get("amount") != null ? body.get("amount") : body.get("fineAmount");
            if (rawAmount == null || String.valueOf(rawAmount).isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Valid reason and amount are required."));
            }
            BigDecimal amount = new BigDecimal(String.valueOf(rawAmount).trim());
            if (reason.isBlank() || amount.compareTo(BigDecimal.ZERO) <= 0) {
                return ResponseEntity.badRequest().body(Map.of("message", "Valid reason and amount are required."));
            }
            jdbcTemplate.update(
                "INSERT INTO student_fines (student_id, faculty_id, reason, amount, status) VALUES (?, ?, ?, ?, 'PENDING')",
                studentId, faculty.id(), reason, amount
            );
            return ResponseEntity.ok(Map.of("success", true, "message", "Fine added successfully."));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.badRequest().body(Map.of("message", "Unable to add fine."));
        }
    }

    @PutMapping("/fines/{fineId}/status")
    public ResponseEntity<?> updateFineStatus(@PathVariable Long fineId, @RequestBody Map<String, Object> body, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        String status = String.valueOf(body.getOrDefault("status", "PAID")).trim().toUpperCase();
        jdbcTemplate.update("UPDATE student_fines SET status = ? WHERE id = ?", status, fineId);
        return ResponseEntity.ok(Map.of("success", true, "status", status));
    }

    @GetMapping("/leaves")
    public ResponseEntity<?> getFacultyLeaves(HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        try {
            PortalJdbcRepository.cleanupExpiredApprovedLeaves(jdbcTemplate);
            List<Map<String, Object>> leaves = jdbcTemplate.queryForList(
                "SELECT l.id, l.student_id AS studentId, s.name AS studentName, s.register_no AS registerNo, " +
                "DATE_FORMAT(l.from_date, '%Y-%m-%d') AS fromDate, DATE_FORMAT(l.to_date, '%Y-%m-%d') AS toDate, l.reason, l.status, " +
                "COALESCE(l.faculty_status, 'PENDING') AS facultyStatus, " +
                "l.faculty_reason AS facultyReason, l.hod_reason AS hodReason, DATE_FORMAT(l.applied_at, '%Y-%m-%d') AS appliedAt, l.approved_at AS approvedAt " +
                "FROM leave_requests l LEFT JOIN students s ON l.student_id = s.id ORDER BY l.id DESC"
            );
            return ResponseEntity.ok(leaves);
        } catch (Exception e) {
            return ResponseEntity.ok(List.of());
        }
    }

    @PutMapping("/leaves/{leaveId}/status")
    public ResponseEntity<?> decideFacultyLeave(@PathVariable Long leaveId, @RequestBody Map<String, Object> body, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        String decision = String.valueOf(body.getOrDefault("status", "PENDING")).trim().toUpperCase();
        String facultyReason = String.valueOf(body.getOrDefault("facultyReason", body.getOrDefault("reason", ""))).trim();
        try {
            if ("APPROVED".equals(decision) || "FACULTY_APPROVED".equals(decision)) {
                int updated = jdbcTemplate.update(
                    "UPDATE leave_requests SET faculty_status = 'APPROVED', status = 'FACULTY_APPROVED', faculty_reason = NULL WHERE id = ?",
                    leaveId
                );
                if (updated == 0) return ResponseEntity.notFound().build();
                return ResponseEntity.ok(Map.of(
                    "success", true,
                    "status", "FACULTY_APPROVED",
                    "facultyStatus", "APPROVED",
                    "message", "Leave approved by Faculty and forwarded to HOD."
                ));
            }
            if ("REJECTED".equals(decision)) {
                int updated = jdbcTemplate.update(
                    "UPDATE leave_requests SET faculty_status = 'REJECTED', status = 'REJECTED', faculty_reason = ? WHERE id = ?",
                    facultyReason.isBlank() ? null : facultyReason, leaveId
                );
                if (updated == 0) return ResponseEntity.notFound().build();
                return ResponseEntity.ok(Map.of(
                    "success", true,
                    "status", "REJECTED",
                    "facultyStatus", "REJECTED",
                    "message", "Leave rejected by Faculty."
                ));
            }
            return ResponseEntity.badRequest().body(Map.of("message", "Invalid leave status. Allowed: APPROVED or REJECTED."));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", "Unable to update leave status."));
        }
    }

    @GetMapping("/internal-marks/{studentId}")
    public ResponseEntity<?> getFacultyStudentMarks(@PathVariable Long studentId, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT id, student_id AS studentId, subject, internal1, internal2, assignment, " +
            "assignment1, assignment2, assignment3, assignment_given AS assignmentGiven, " +
            "marks_allocated AS marksAllocated, updated_at AS updatedAt " +
            "FROM student_internal_marks WHERE student_id = ? ORDER BY subject", studentId
        );
        return ResponseEntity.ok(rows);
    }

    @PostMapping("/internal-marks")
    public ResponseEntity<?> saveFacultyStudentMarks(@RequestBody Map<String, Object> body, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        try {
            Long studentId = Long.valueOf(String.valueOf(body.get("studentId")));
            String subject = String.valueOf(body.get("subject")).trim();
            BigDecimal internal1 = new BigDecimal(String.valueOf(body.get("internal1")));
            BigDecimal internal2 = new BigDecimal(String.valueOf(body.get("internal2")));
            BigDecimal assignment = body.get("assignment") != null && !String.valueOf(body.get("assignment")).isBlank()
                ? new BigDecimal(String.valueOf(body.get("assignment")))
                : BigDecimal.ZERO;
            BigDecimal assignment1 = parseOptionalDecimal(body.get("assignment1"));
            BigDecimal assignment2 = parseOptionalDecimal(body.get("assignment2"));
            BigDecimal assignment3 = parseOptionalDecimal(body.get("assignment3"));
            boolean assignmentGiven = parseBooleanOrDefault(body.get("assignmentGiven"), false);
            boolean marksAllocated = parseBooleanOrDefault(body.get("marksAllocated"), true);

            if (subject.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Subject is required."));
            }

            jdbcTemplate.update(
                "INSERT INTO student_internal_marks (" +
                "student_id, faculty_id, subject, internal1, internal2, assignment, " +
                "assignment1, assignment2, assignment3, assignment_given, marks_allocated) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON DUPLICATE KEY UPDATE " +
                "faculty_id = VALUES(faculty_id), " +
                "internal1 = VALUES(internal1), " +
                "internal2 = VALUES(internal2), " +
                "assignment = VALUES(assignment), " +
                "assignment1 = VALUES(assignment1), " +
                "assignment2 = VALUES(assignment2), " +
                "assignment3 = VALUES(assignment3), " +
                "assignment_given = VALUES(assignment_given), " +
                "marks_allocated = VALUES(marks_allocated), " +
                "updated_at = CURRENT_TIMESTAMP",
                studentId, faculty.id(), subject, internal1, internal2, assignment,
                assignment1, assignment2, assignment3, assignmentGiven, marksAllocated
            );

            return ResponseEntity.ok(Map.of("success", true, "message", "Student marks saved."));
        } catch (Exception ex) {
            ex.printStackTrace();
            return ResponseEntity.badRequest().body(Map.of("message", "Unable to save student marks."));
        }
    }

    @GetMapping("/students/{studentId}/details")
    public ResponseEntity<?> getFacultyStudentDetails(@PathVariable Long studentId, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        List<Map<String, Object>> st;
        try {
            st = jdbcTemplate.queryForList(
                "SELECT id, register_no AS registerNo, name, DATE_FORMAT(date_of_birth, '%Y-%m-%d') AS dateOfBirth, " +
                "department, year, section, parent_phone AS parentPhone, achievements, activities, internship, " +
                "(SELECT id FROM student_photos p WHERE p.student_id = students.id ORDER BY uploaded_at DESC, id DESC LIMIT 1) AS photoId " +
                "FROM students WHERE id = ?",
                studentId
            );
        } catch (Exception fallbackEx) {
            st = jdbcTemplate.queryForList(
                "SELECT id, register_no AS registerNo, name, DATE_FORMAT(date_of_birth, '%Y-%m-%d') AS dateOfBirth, " +
                "department, year, section FROM students WHERE id = ?",
                studentId
            );
        }
        if (st.isEmpty()) return ResponseEntity.notFound().build();
        Map<String, Object> result = new HashMap<>(PortalJdbcRepository.buildStudentAcademicSnapshot(jdbcTemplate, studentId));
        result.put("student", st.get(0));
        return ResponseEntity.ok(result);
    }

    @GetMapping("/parent-messages")
    public ResponseEntity<?> getFacultyParentMessages(HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT m.id, m.student_id AS studentId, s.name AS studentName, s.register_no AS registerNo, " +
            "m.faculty_name AS facultyName, m.title, m.message, m.hod_note AS hodNote, m.status, " +
            "DATE_FORMAT(m.created_at, '%Y-%m-%d') AS createdAt, " +
            "DATE_FORMAT(m.sent_to_parent_at, '%Y-%m-%d') AS sentToParentAt " +
            "FROM student_parent_messages m LEFT JOIN students s ON s.id = m.student_id " +
            "ORDER BY m.id DESC"
        );
        return ResponseEntity.ok(rows);
    }

    @PostMapping("/parent-messages")
    public ResponseEntity<?> sendFacultyParentMessage(@RequestBody Map<String, Object> body, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate);
        try {
            Object rawSid = body.get("studentId");
            if (rawSid == null || String.valueOf(rawSid).isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Please select a student."));
            }
            Long studentId = Long.valueOf(String.valueOf(rawSid).trim());
            String title = String.valueOf(body.getOrDefault("title", "Student Progress Update")).trim();
            String message = String.valueOf(body.getOrDefault("message", "")).trim();
            if (title.isBlank() || message.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Title and details message are required."));
            }
            Object portalUser = session.getAttribute("portalUser");
            String facultyName = "Faculty";
            if (portalUser instanceof Map<?, ?> u && u.get("name") != null && !String.valueOf(u.get("name")).isBlank()) {
                facultyName = String.valueOf(u.get("name")).trim();
            }
            jdbcTemplate.update(
                "INSERT INTO student_parent_messages (student_id, faculty_id, faculty_name, title, message, status) " +
                "VALUES (?, ?, ?, ?, ?, 'SENT_TO_HOD')",
                studentId, faculty.id(), facultyName, title, message
            );
            return ResponseEntity.ok(Map.of(
                "success", true,
                "status", "SENT_TO_HOD",
                "message", "Student details sent to HOD box for Parent delivery."
            ));
        } catch (Exception ex) {
            ex.printStackTrace();
            return ResponseEntity.badRequest().body(Map.of("message", "Unable to submit parent update."));
        }
    }

    @GetMapping("/queries")
    public ResponseEntity<?> getFacultyQueries(HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT q.id, q.student_id AS studentId, s.name AS studentName, s.register_no AS registerNo, " +
            "s.year, s.section, q.subject, q.title, q.description, q.status, q.current_stage AS currentStage, " +
            "q.faculty_name AS facultyName, q.faculty_reply AS facultyReply, q.hod_name AS hodName, q.hod_reply AS hodReply, " +
            "DATE_FORMAT(q.created_at, '%Y-%m-%d') AS createdAt, " +
            "DATE_FORMAT(q.updated_at, '%Y-%m-%d') AS updatedAt, " +
            "DATE_FORMAT(q.solved_at, '%Y-%m-%d') AS solvedAt " +
            "FROM student_queries q LEFT JOIN students s ON s.id = q.student_id " +
            "ORDER BY CASE WHEN UPPER(q.status) = 'PENDING' THEN 0 WHEN UPPER(q.status) = 'GOING' THEN 1 ELSE 2 END, q.id DESC"
        );
        return ResponseEntity.ok(rows);
    }

    @PutMapping("/queries/{queryId}")
    public ResponseEntity<?> updateFacultyQuery(@PathVariable Long queryId, @RequestBody Map<String, Object> body, HttpSession session) {
        FacultyContext faculty = getFacultyContext(session);
        if (faculty == null) return unauthorized();
        PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate);
        String action = String.valueOf(body.getOrDefault("action", "")).trim().toUpperCase();
        String reply = String.valueOf(body.getOrDefault("reply", "")).trim();
        Object portalUser = session.getAttribute("portalUser");
        String facultyName = "Faculty";
        if (portalUser instanceof Map<?, ?> u && u.get("name") != null && !String.valueOf(u.get("name")).isBlank()) {
            facultyName = String.valueOf(u.get("name")).trim();
        }
        int updated;
        if ("GOING".equals(action)) {
            updated = jdbcTemplate.update(
                "UPDATE student_queries SET status = 'GOING', current_stage = 'FACULTY', faculty_id = ?, faculty_name = ?, " +
                "faculty_reply = CASE WHEN ? = '' THEN faculty_reply ELSE ? END WHERE id = ?",
                faculty.id(), facultyName, reply, reply, queryId
            );
        } else if ("FORWARD_HOD".equals(action)) {
            updated = jdbcTemplate.update(
                "UPDATE student_queries SET status = 'GOING', current_stage = 'HOD', faculty_id = ?, faculty_name = ?, " +
                "faculty_reply = CASE WHEN ? = '' THEN faculty_reply ELSE ? END WHERE id = ?",
                faculty.id(), facultyName, reply, reply, queryId
            );
        } else if ("SOLVED".equals(action)) {
            if (reply.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Please enter a reply / solution before marking Solved."));
            }
            updated = jdbcTemplate.update(
                "UPDATE student_queries SET status = 'SOLVED', current_stage = 'STUDENT', faculty_id = ?, faculty_name = ?, " +
                "faculty_reply = ?, solved_at = CURRENT_TIMESTAMP WHERE id = ?",
                faculty.id(), facultyName, reply, queryId
            );
        } else {
            return ResponseEntity.badRequest().body(Map.of("message", "Invalid action. Use GOING, FORWARD_HOD, or SOLVED."));
        }
        if (updated == 0) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("success", true, "message", "Query updated."));
    }

    private BigDecimal parseOptionalDecimal(Object val) {
        if (val == null) return null;
        String s = String.valueOf(val).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        return new BigDecimal(s);
    }

    private boolean parseBooleanOrDefault(Object val, boolean defaultValue) {
        if (val == null) return defaultValue;
        if (val instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(val).trim());
    }

    private FacultyContext getFacultyContext(HttpSession session) {
        if (session == null) return null;
        Object sessionUser = session.getAttribute("portalUser");
        Object sessionRole = session.getAttribute("portalRole");
        if (sessionUser == null || !(sessionUser instanceof Map<?, ?> user)) return null;
        String effectiveRole = sessionRole != null ? String.valueOf(sessionRole) : String.valueOf(user.get("role"));
        if (!"FACULTY".equalsIgnoreCase(effectiveRole)) return null;
        Object idValue = user.get("id");
        Object departmentValue = user.get("department");
        String dept = (departmentValue == null || String.valueOf(departmentValue).isBlank())
            ? "IT"
            : String.valueOf(departmentValue).trim();
        if (idValue == null) return null;
        try {
            return new FacultyContext(Long.valueOf(String.valueOf(idValue)), dept);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private ResponseEntity<?> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(Map.of("message", "Please login using a valid faculty account."));
    }

    private record FacultyContext(Long id, String department) { }
}
