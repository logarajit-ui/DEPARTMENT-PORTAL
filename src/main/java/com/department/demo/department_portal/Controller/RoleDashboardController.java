package com.department.demo.department_portal.Controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@CrossOrigin(origins = "*")
public class RoleDashboardController {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public RoleDashboardController(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    private Map<?, ?> sessionUser(HttpSession session) {
        Object value = session.getAttribute("portalUser");
        return value instanceof Map<?, ?> map ? map : null;
    }

    private Long userId(HttpSession session) {
        Map<?, ?> user = sessionUser(session);
        if (user == null || user.get("id") == null) return null;
        return Long.valueOf(user.get("id").toString());
    }

    @GetMapping("/api/faculty/dashboard")
    public ResponseEntity<?> facultyDashboard(HttpSession session) {
        if (!"FACULTY".equals(String.valueOf(session.getAttribute("portalRole")))) {
            return ResponseEntity.status(403).body(Map.of("message", "Faculty access required."));
        }
        Long facultyId = userId(session);
        if (facultyId == null) return ResponseEntity.status(401).body(Map.of("message", "Please login first."));

        List<Map<String, Object>> students = jdbc.queryForList("""
                SELECT s.id, s.register_no AS registerNo, s.name, s.year, s.section
                FROM faculty_student_assignments a
                JOIN students s ON s.id = a.student_id
                WHERE a.faculty_id = ?
                ORDER BY s.year, s.section, s.name
                """, facultyId);

        Integer todayAttendance = jdbc.queryForObject("""
                SELECT COUNT(*) FROM student_attendance a
                JOIN faculty_student_assignments f ON f.student_id = a.student_id
                WHERE f.faculty_id = ? AND a.attendance_date = CURRENT_DATE()
                """, Integer.class, facultyId);

        Integer pendingTasks = jdbc.queryForObject("""
                SELECT COUNT(*) FROM faculty_student_assignments f
                WHERE f.faculty_id = ? AND NOT EXISTS (
                    SELECT 1 FROM student_attendance a
                    WHERE a.student_id = f.student_id AND a.attendance_date = CURRENT_DATE()
                )
                """, Integer.class, facultyId);

        Map<String, Object> result = new HashMap<>();
        result.put("studentCount", students.size());
        result.put("todayAttendance", todayAttendance == null ? 0 : todayAttendance);
        result.put("pendingTasks", pendingTasks == null ? 0 : pendingTasks);
        result.put("students", students);
        result.put("attendanceHtml", "<p>Attendance records are connected. Attendance entry form can be added next.</p>");
        result.put("marksHtml", "<p>Internal marks records are connected. Marks entry form can be added next.</p>");
        return ResponseEntity.ok(result);
    }

    @GetMapping("/api/parent/dashboard")
    public ResponseEntity<?> parentDashboard(HttpSession session) {
        if (!"PARENT".equals(String.valueOf(session.getAttribute("portalRole")))) {
            return ResponseEntity.status(403).body(Map.of("message", "Parent access required."));
        }
        Long parentId = userId(session);
        if (parentId == null) return ResponseEntity.status(401).body(Map.of("message", "Please login first."));

        List<Map<String, Object>> children = jdbc.queryForList("""
                SELECT s.id, s.register_no AS registerNo, s.name, s.department, s.year, s.section,
                       s.leave_management AS leaveManagement
                FROM parent_accounts p
                JOIN students s ON s.id = p.student_id
                WHERE p.id = ?
                LIMIT 1
                """, parentId);
        if (children.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("message", "No student is linked to this parent account."));
        }

        Map<String, Object> child = children.get(0);
        Long studentId = ((Number) child.get("id")).longValue();

        Integer totalDays = jdbc.queryForObject(
                "SELECT COUNT(*) FROM student_attendance WHERE student_id=?", Integer.class, studentId);
        Integer presentDays = jdbc.queryForObject(
                "SELECT COUNT(*) FROM student_attendance WHERE student_id=? AND UPPER(status)='PRESENT'",
                Integer.class, studentId);
        double attendancePercentage = totalDays == null || totalDays == 0 ? 0.0
                : Math.round((presentDays * 10000.0 / totalDays)) / 100.0;

        List<Map<String, Object>> marks = jdbc.queryForList("""
                SELECT subject, CONCAT(marks_obtained, ' / ', max_marks) AS total
                FROM internal_marks
                WHERE student_id=?
                ORDER BY exam_date DESC, subject
                """, studentId);

        List<Map<String, Object>> announcements = jdbc.queryForList("""
                SELECT title, message
                FROM portal_announcements
                WHERE active=TRUE AND (student_id IS NULL OR student_id=?)
                ORDER BY created_at DESC
                LIMIT 20
                """, studentId);

        List<Map<String, Object>> leaves = parseLeaves(child.get("leaveManagement"));

        Map<String, Object> result = new HashMap<>();
        result.put("child", child);
        result.put("attendancePercentage", attendancePercentage);
        result.put("academicAverage", academicAverage(studentId));
        result.put("marks", marks);
        result.put("leaves", leaves);
        result.put("announcements", announcements);
        return ResponseEntity.ok(result);
    }


    @PostMapping("/api/faculty/attendance")
    public ResponseEntity<?> saveAttendance(@RequestBody Map<String, String> data, HttpSession session) {
        if (!"FACULTY".equals(String.valueOf(session.getAttribute("portalRole")))) {
            return ResponseEntity.status(403).body(Map.of("message", "Faculty access required."));
        }
        Long facultyId = userId(session);
        try {
            Long studentId = Long.valueOf(data.get("studentId"));
            java.time.LocalDate date = java.time.LocalDate.parse(data.get("attendanceDate"));
            String status = data.getOrDefault("status", "").trim().toUpperCase();
            if (!List.of("PRESENT", "ABSENT", "OD", "LEAVE").contains(status)) {
                return ResponseEntity.badRequest().body(Map.of("message", "Choose a valid attendance status."));
            }
            Integer assigned = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM faculty_student_assignments WHERE faculty_id=? AND student_id=?",
                    Integer.class, facultyId, studentId);
            if (assigned == null || assigned == 0) {
                return ResponseEntity.status(403).body(Map.of("message", "This student is not assigned to you."));
            }
            jdbc.update("""
                    INSERT INTO student_attendance (student_id,attendance_date,status,marked_by)
                    VALUES (?,?,?,?)
                    ON DUPLICATE KEY UPDATE status=VALUES(status), marked_by=VALUES(marked_by)
                    """, studentId, date, status, facultyId);
            return ResponseEntity.ok(Map.of("message", "Attendance saved."));
        } catch (Exception ex) {
            return ResponseEntity.badRequest().body(Map.of("message", "Invalid attendance details."));
        }
    }

    @PostMapping("/api/faculty/marks")
    public ResponseEntity<?> saveMarks(@RequestBody Map<String, String> data, HttpSession session) {
        if (!"FACULTY".equals(String.valueOf(session.getAttribute("portalRole")))) {
            return ResponseEntity.status(403).body(Map.of("message", "Faculty access required."));
        }
        Long facultyId = userId(session);
        try {
            Long studentId = Long.valueOf(data.get("studentId"));
            String subject = data.getOrDefault("subject", "").trim();
            String examName = data.getOrDefault("examName", "").trim();
            double obtained = Double.parseDouble(data.get("marksObtained"));
            double maximum = Double.parseDouble(data.get("maxMarks"));
            java.sql.Date examDate = (data.get("examDate") == null || data.get("examDate").isBlank())
                    ? null : java.sql.Date.valueOf(data.get("examDate"));
            if (subject.isBlank() || examName.isBlank() || maximum <= 0 || obtained < 0 || obtained > maximum) {
                return ResponseEntity.badRequest().body(Map.of("message", "Enter valid marks details."));
            }
            Integer assigned = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM faculty_student_assignments WHERE faculty_id=? AND student_id=?",
                    Integer.class, facultyId, studentId);
            if (assigned == null || assigned == 0) {
                return ResponseEntity.status(403).body(Map.of("message", "This student is not assigned to you."));
            }
            jdbc.update("""
                    INSERT INTO internal_marks
                    (student_id,subject,exam_name,marks_obtained,max_marks,exam_date,entered_by)
                    VALUES (?,?,?,?,?,?,?)
                    """, studentId, subject, examName, obtained, maximum, examDate, facultyId);
            return ResponseEntity.ok(Map.of("message", "Internal marks saved."));
        } catch (Exception ex) {
            return ResponseEntity.badRequest().body(Map.of("message", "Invalid marks details."));
        }
    }

    private double academicAverage(Long studentId) {
        List<Map<String, Object>> totals = jdbc.queryForList("""
                SELECT SUM(marks_obtained) AS obtained, SUM(max_marks) AS maximum
                FROM internal_marks WHERE student_id=?
                """, studentId);
        if (totals.isEmpty() || totals.get(0).get("maximum") == null) return 0.0;
        double obtained = ((Number) totals.get(0).get("obtained")).doubleValue();
        double maximum = ((Number) totals.get(0).get("maximum")).doubleValue();
        return maximum == 0 ? 0.0 : Math.round(obtained * 10000.0 / maximum) / 100.0;
    }

    private List<Map<String, Object>> parseLeaves(Object raw) {
        if (raw == null || raw.toString().isBlank()) return new ArrayList<>();
        try {
            return mapper.readValue(raw.toString(), new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
    }
}
