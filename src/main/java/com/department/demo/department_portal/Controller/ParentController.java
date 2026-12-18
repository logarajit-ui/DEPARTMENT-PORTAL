package com.department.demo.department_portal.Controller;

import com.department.demo.department_portal.Repository.PortalJdbcRepository;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/parent")
@CrossOrigin(origins = "*")
public class ParentController {

    private final JdbcTemplate jdbcTemplate;

    public ParentController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private Long resolveStudentId(Map<?, ?> user) {
        Object rawStudentId = user.get("studentId");
        if (rawStudentId != null && !String.valueOf(rawStudentId).isBlank() && !"null".equalsIgnoreCase(String.valueOf(rawStudentId))) {
            try {
                return Long.valueOf(String.valueOf(rawStudentId).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        try {
            List<Map<String, Object>> firstStudent = jdbcTemplate.queryForList("SELECT id FROM students ORDER BY id ASC LIMIT 1");
            if (!firstStudent.isEmpty() && firstStudent.get(0).get("id") != null) {
                return ((Number) firstStudent.get(0).get("id")).longValue();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @GetMapping("/overview")
    public ResponseEntity<?> getParentOverview(HttpSession session) {
        if (session == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Please login as Parent."));
        }
        Object sessionUser = session.getAttribute("portalUser");
        Object sessionRole = session.getAttribute("portalRole");
        if (sessionUser == null || !(sessionUser instanceof Map<?, ?> user)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Please login as Parent."));
        }
        String effectiveRole = sessionRole != null ? String.valueOf(sessionRole) : String.valueOf(user.get("role"));
        if (!"PARENT".equalsIgnoreCase(effectiveRole)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Please login as Parent."));
        }

        Long studentId = resolveStudentId(user);
        Map<String, Object> student = Map.of();
        List<Map<String, Object>> marks = List.of();
        Map<String, Object> attendance = Map.of("presentDays", 0, "totalDays", 0, "percentage", 0.0);
        List<Map<String, Object>> fines = List.of();
        List<Map<String, Object>> leaves = List.of();
        List<Map<String, Object>> queries = List.of();
        List<Map<String, Object>> messages = List.of();

        if (studentId != null) {
            try {
                List<Map<String, Object>> students = jdbcTemplate.queryForList(
                        "SELECT id, register_no AS registerNo, name, department, year, section FROM students WHERE id = ?",
                        studentId);
                if (!students.isEmpty()) student = students.get(0);
            } catch (Exception ignored) {
            }

            try {
                marks = jdbcTemplate.queryForList(
                        "SELECT id, student_id AS studentId, subject, internal1, internal2, assignment, " +
                        "assignment1, assignment2, assignment3, marks_allocated AS marksAllocated, updated_at AS updatedAt " +
                        "FROM student_internal_marks WHERE student_id = ? ORDER BY subject",
                        studentId);
            } catch (Exception ignored) {
            }

            try {
                Integer totalDays = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM faculty_attendance WHERE student_id = ?", Integer.class, studentId);
                Integer presentDays = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM faculty_attendance WHERE student_id = ? AND UPPER(status) = 'PRESENT'", Integer.class, studentId);
                int tot = totalDays != null ? totalDays : 0;
                int pres = presentDays != null ? presentDays : 0;
                double pct = tot > 0 ? (pres * 100.0) / tot : 0.0;
                attendance = Map.of("presentDays", pres, "totalDays", tot, "percentage", pct);
            } catch (Exception ignored) {
            }

            try {
                fines = jdbcTemplate.queryForList(
                        "SELECT id, reason, amount, status, DATE_FORMAT(created_at, '%Y-%m-%d') AS createdAt " +
                        "FROM student_fines WHERE student_id = ? ORDER BY id DESC",
                        studentId);
            } catch (Exception ignored) {
            }

            try {
                PortalJdbcRepository.cleanupExpiredApprovedLeaves(jdbcTemplate);
                leaves = jdbcTemplate.queryForList(
                        "SELECT id, DATE_FORMAT(from_date, '%Y-%m-%d') AS fromDate, DATE_FORMAT(to_date, '%Y-%m-%d') AS toDate, reason, status, " +
                        "COALESCE(faculty_status, 'PENDING') AS facultyStatus " +
                        "FROM leave_requests WHERE student_id = ? ORDER BY id DESC",
                        studentId);
            } catch (Exception ignored) {
            }

            try {
                PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate);
                queries = jdbcTemplate.queryForList(
                        "SELECT id, subject, title, description, status, current_stage AS currentStage, " +
                        "faculty_name AS facultyName, faculty_reply AS facultyReply, " +
                        "hod_name AS hodName, hod_reply AS hodReply, " +
                        "DATE_FORMAT(created_at, '%Y-%m-%d') AS createdAt, " +
                        "DATE_FORMAT(solved_at, '%Y-%m-%d') AS solvedAt " +
                        "FROM student_queries WHERE student_id = ? ORDER BY id DESC",
                        studentId);
            } catch (Exception ignored) {
            }
        }

        try {
            PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate);
            List<Map<String, Object>> merged = new java.util.ArrayList<>();
            if (studentId != null) {
                List<Map<String, Object>> facultyParentMsgs = jdbcTemplate.queryForList(
                    "SELECT id, title, message, faculty_name AS postedBy, hod_note AS hodNote, " +
                    "DATE_FORMAT(COALESCE(sent_to_parent_at, created_at), '%Y-%m-%d') AS postedAt, " +
                    "'FACULTY_HOD' AS source " +
                    "FROM student_parent_messages " +
                    "WHERE student_id = ? AND UPPER(status) = 'SENT_TO_PARENT' " +
                    "ORDER BY COALESCE(sent_to_parent_at, created_at) DESC, id DESC",
                    studentId
                );
                merged.addAll(facultyParentMsgs);
            }
            List<Map<String, Object>> announcements = jdbcTemplate.queryForList(
                    "SELECT id, title, message, posted_by AS postedBy, DATE_FORMAT(posted_at, '%Y-%m-%d') AS postedAt, " +
                    "'ANNOUNCEMENT' AS source " +
                    "FROM announcements ORDER BY id DESC LIMIT 10");
            merged.addAll(announcements);
            messages = merged;
        } catch (Exception ignored) {
        }

        Map<String, Object> res = new HashMap<>();
        res.put("student", student);
        res.put("marks", marks);
        res.put("attendance", attendance);
        res.put("fines", fines);
        res.put("leaves", leaves);
        res.put("queries", queries);
        res.put("messages", messages);
        return ResponseEntity.ok(res);
    }

    @GetMapping("/marks/{studentId}")
    public ResponseEntity<?> getParentStudentMarks(@PathVariable Long studentId, HttpSession session) {
        if (session == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Please login as Parent."));
        }
        Object sessionUser = session.getAttribute("portalUser");
        Object sessionRole = session.getAttribute("portalRole");
        if (sessionUser == null || !(sessionUser instanceof Map<?, ?> user)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Please login as Parent."));
        }
        String effectiveRole = sessionRole != null ? String.valueOf(sessionRole) : String.valueOf(user.get("role"));
        if (!"PARENT".equalsIgnoreCase(effectiveRole)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Please login as Parent."));
        }
        Long linkedId = resolveStudentId(user);
        if (linkedId == null || !linkedId.equals(studentId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Access denied for this student."));
        }
        List<Map<String, Object>> marks = jdbcTemplate.queryForList(
                "SELECT id, student_id AS studentId, subject, internal1, internal2, assignment, updated_at AS updatedAt " +
                "FROM student_internal_marks WHERE student_id = ? ORDER BY subject",
                studentId);
        return ResponseEntity.ok(marks);
    }
}
