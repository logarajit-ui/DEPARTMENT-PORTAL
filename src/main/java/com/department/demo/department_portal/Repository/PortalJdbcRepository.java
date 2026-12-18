package com.department.demo.department_portal.Repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.multipart.MultipartFile;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
public class PortalJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    public PortalJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // =========================
    // PHOTO
    // =========================

    public void savePhoto(
            Long studentId,
            MultipartFile file
    ) throws Exception {

        String sql = """
                INSERT INTO student_photos
                (student_id, file_name, file_type, file_data)
                VALUES (?, ?, ?, ?)
                """;

        jdbcTemplate.update(
                sql,
                studentId,
                file.getOriginalFilename(),
                file.getContentType(),
                file.getBytes()
        );
    }

    public List<Map<String, Object>> getPhotos(Long studentId) {

        String sql = """
                SELECT id, file_name, file_type, uploaded_at
                FROM student_photos
                WHERE student_id = ?
                ORDER BY uploaded_at DESC
                """;

        return jdbcTemplate.queryForList(sql, studentId);
    }

    public Map<String, Object> getPhoto(Long id) {

        String sql = """
                SELECT file_name, file_type, file_data
                FROM student_photos
                WHERE id = ?
                """;

        List<Map<String, Object>> result =
                jdbcTemplate.queryForList(sql, id);

        if (result.isEmpty()) {
            return null;
        }

        return result.get(0);
    }

    // =========================
    // GALLERY
    // =========================

    public void saveGallery(
            Long studentId,
            String title,
            String description,
            MultipartFile file
    ) throws Exception {

        String sql = """
                INSERT INTO gallery
                (student_id, title, description, file_name, file_type, file_data)
                VALUES (?, ?, ?, ?, ?, ?)
                """;

        jdbcTemplate.update(
                sql,
                studentId,
                title,
                description,
                file.getOriginalFilename(),
                file.getContentType(),
                file.getBytes()
        );
    }

    public List<Map<String, Object>> getGallery(Long studentId) {

        String sql = """
                SELECT id, title, description,
                       file_name, file_type, uploaded_at
                FROM gallery
                WHERE student_id = ?
                ORDER BY uploaded_at DESC
                """;

        return jdbcTemplate.queryForList(sql, studentId);
    }

    public Map<String, Object> getGalleryFile(Long id) {

        String sql = """
                SELECT file_name, file_type, file_data
                FROM gallery
                WHERE id = ?
                """;

        List<Map<String, Object>> result =
                jdbcTemplate.queryForList(sql, id);

        if (result.isEmpty()) {
            return null;
        }

        return result.get(0);
    }

    // =========================
    // CERTIFICATE
    // =========================

    public void saveCertificate(
            Long studentId,
            String title,
            String description,
            MultipartFile file
    ) throws Exception {

        String sql = """
                INSERT INTO certificates
                (student_id, title, description, file_name, file_type, file_data)
                VALUES (?, ?, ?, ?, ?, ?)
                """;

        jdbcTemplate.update(
                sql,
                studentId,
                title,
                description,
                file.getOriginalFilename(),
                file.getContentType(),
                file.getBytes()
        );
    }

    public List<Map<String, Object>> getCertificates(Long studentId) {

        String sql = """
                SELECT id, title, description,
                       file_name, file_type, uploaded_at
                FROM certificates
                WHERE student_id = ?
                ORDER BY uploaded_at DESC
                """;

        return jdbcTemplate.queryForList(sql, studentId);
    }

    public Map<String, Object> getCertificate(Long id) {

        String sql = """
                SELECT file_name, file_type, file_data
                FROM certificates
                WHERE id = ?
                """;

        List<Map<String, Object>> result =
                jdbcTemplate.queryForList(sql, id);

        if (result.isEmpty()) {
            return null;
        }

        return result.get(0);
    }

    // =========================
    // LEAVE
    // =========================

    public void saveLeave(
            Long studentId,
            LocalDate fromDate,
            LocalDate toDate,
            String reason
    ) {

        String sql = """
                INSERT INTO leave_requests
                (student_id, from_date, to_date, reason, status)
                VALUES (?, ?, ?, ?, 'PENDING')
                """;

        jdbcTemplate.update(
                sql,
                studentId,
                Date.valueOf(fromDate),
                Date.valueOf(toDate),
                reason
        );
    }

    private static final List<String> PARENT_PHONE_CANDIDATE_COLUMNS = List.of(
        "parent_phone", "parent_number", "parent_mobile", "guardian_phone",
        "phone", "phone_number", "mobile", "mobile_no", "mobile_number",
        "contact_no", "contact_number"
    );

    public static Map<Long, String> loadStudentParentPhones(JdbcTemplate jdbc) {
        Map<Long, String> phones = new HashMap<>();
        try {
            List<Map<String, Object>> cols = jdbc.queryForList(
                "SELECT TABLE_NAME, COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('students', 'parent_accounts')"
            );
            Set<String> studentCols = new LinkedHashSet<>();
            Set<String> parentCols = new LinkedHashSet<>();
            for (Map<String, Object> c : cols) {
                String t = String.valueOf(c.get("TABLE_NAME")).toLowerCase();
                String col = String.valueOf(c.get("COLUMN_NAME")).toLowerCase();
                if ("students".equals(t)) studentCols.add(col);
                else if ("parent_accounts".equals(t)) parentCols.add(col);
            }

            List<String> matchedStudentCols = PARENT_PHONE_CANDIDATE_COLUMNS.stream()
                .filter(studentCols::contains).toList();
            if (!matchedStudentCols.isEmpty()) {
                String selectCols = "id, " + String.join(", ", matchedStudentCols);
                for (Map<String, Object> row : jdbc.queryForList("SELECT " + selectCols + " FROM students")) {
                    Object sidObj = row.get("id");
                    if (!(sidObj instanceof Number)) continue;
                    Long sid = ((Number) sidObj).longValue();
                    for (String col : matchedStudentCols) {
                        Object val = row.get(col);
                        if (val != null && !String.valueOf(val).trim().isEmpty()) {
                            phones.put(sid, String.valueOf(val).trim());
                            break;
                        }
                    }
                }
            }

            if (parentCols.contains("student_id")) {
                List<String> matchedParentCols = PARENT_PHONE_CANDIDATE_COLUMNS.stream()
                    .filter(parentCols::contains).toList();
                if (!matchedParentCols.isEmpty()) {
                    String selectCols = "student_id, " + String.join(", ", matchedParentCols);
                    for (Map<String, Object> row : jdbc.queryForList("SELECT " + selectCols + " FROM parent_accounts WHERE student_id IS NOT NULL")) {
                        Object sidObj = row.get("student_id");
                        if (!(sidObj instanceof Number)) continue;
                        Long sid = ((Number) sidObj).longValue();
                        if (phones.containsKey(sid) && !phones.get(sid).isBlank()) continue;
                        for (String col : matchedParentCols) {
                            Object val = row.get(col);
                            if (val != null && !String.valueOf(val).trim().isEmpty()) {
                                phones.put(sid, String.valueOf(val).trim());
                                break;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return phones;
    }

    public static List<Map<String, Object>> getAttendanceRecordsForDate(JdbcTemplate jdbc, LocalDate targetDate) {
        List<Map<String, Object>> students = jdbc.queryForList(
            "SELECT id, register_no AS registerNo, name, department, year, section FROM students ORDER BY name"
        );
        Map<Long, String> parentPhones = loadStudentParentPhones(jdbc);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> s : students) {
            Long sid = ((Number) s.get("id")).longValue();
            String status = "NOT_MARKED";
            try {
                List<Map<String, Object>> dayRows = jdbc.queryForList(
                    "SELECT status FROM faculty_attendance WHERE student_id = ? AND attendance_date = ? LIMIT 1",
                    sid, Date.valueOf(targetDate)
                );
                if (!dayRows.isEmpty() && dayRows.get(0).get("status") != null) {
                    status = String.valueOf(dayRows.get(0).get("status"));
                }
            } catch (Exception ignored) {
            }

            double percentage = 0.0;
            try {
                Integer totalDays = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM faculty_attendance WHERE student_id = ?",
                    Integer.class, sid
                );
                Integer presentDays = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM faculty_attendance WHERE student_id = ? AND UPPER(status) = 'PRESENT'",
                    Integer.class, sid
                );
                if (totalDays != null && totalDays > 0 && presentDays != null) {
                    percentage = (presentDays * 100.0) / totalDays;
                }
            } catch (Exception ignored) {
            }

            Map<String, Object> row = new HashMap<>();
            row.put("studentId", sid);
            row.put("registerNo", s.get("registerNo"));
            row.put("studentName", s.get("name"));
            row.put("year", s.get("year"));
            row.put("section", s.get("section"));
            row.put("date", targetDate.toString());
            row.put("status", status);
            row.put("percentage", percentage);
            row.put("parentPhone", parentPhones.getOrDefault(sid, ""));
            result.add(row);
        }
        return result;
    }

    public static void ensureStudentQueriesTable(JdbcTemplate jdbc) {
        jdbc.execute(
            "CREATE TABLE IF NOT EXISTS student_queries (" +
            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
            "student_id BIGINT NOT NULL," +
            "subject VARCHAR(150) NULL," +
            "title VARCHAR(200) NOT NULL," +
            "description TEXT NOT NULL," +
            "status VARCHAR(30) NOT NULL DEFAULT 'PENDING'," +
            "current_stage VARCHAR(30) NOT NULL DEFAULT 'FACULTY'," +
            "faculty_id BIGINT NULL," +
            "faculty_name VARCHAR(150) NULL," +
            "faculty_reply TEXT NULL," +
            "hod_name VARCHAR(150) NULL," +
            "hod_reply TEXT NULL," +
            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
            "updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
            "solved_at TIMESTAMP NULL" +
            ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
        );
    }

    public static void ensureStudentParentMessagesTable(JdbcTemplate jdbc) {
        jdbc.execute(
            "CREATE TABLE IF NOT EXISTS student_parent_messages (" +
            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
            "student_id BIGINT NOT NULL," +
            "faculty_id BIGINT NOT NULL DEFAULT 0," +
            "faculty_name VARCHAR(150) NULL," +
            "title VARCHAR(200) NOT NULL," +
            "message TEXT NOT NULL," +
            "hod_note VARCHAR(500) NULL," +
            "status VARCHAR(30) NOT NULL DEFAULT 'SENT_TO_HOD'," +
            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
            "sent_to_parent_at TIMESTAMP NULL" +
            ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
        );
    }

    public static Map<String, Object> buildStudentAcademicSnapshot(JdbcTemplate jdbc, Long studentId) {
        Map<String, Object> snap = new HashMap<>();
        int presentDays = 0, absentDays = 0, totalDays = 0;
        double attendancePct = 0.0;
        try {
            List<Map<String, Object>> attRows = jdbc.queryForList(
                "SELECT id, DATE_FORMAT(attendance_date, '%Y-%m-%d') AS date, status " +
                "FROM faculty_attendance WHERE student_id = ? ORDER BY attendance_date DESC, id DESC",
                studentId
            );
            for (Map<String, Object> row : attRows) {
                String st = String.valueOf(row.get("status")).trim().toUpperCase();
                if ("PRESENT".equals(st)) presentDays++;
                else if ("ABSENT".equals(st)) absentDays++;
            }
            totalDays = presentDays + absentDays;
            attendancePct = totalDays == 0 ? 0.0 : Math.round((presentDays * 1000.0) / totalDays) / 10.0;
            snap.put("attendanceRecords", attRows);
        } catch (Exception ignored) {
            snap.put("attendanceRecords", List.of());
        }
        snap.put("attendance", Map.of(
            "presentDays", presentDays,
            "absentDays", absentDays,
            "totalDays", totalDays,
            "percentage", attendancePct
        ));

        List<Map<String, Object>> marks = List.of();
        try {
            marks = jdbc.queryForList(
                "SELECT id, subject, internal1, internal2, assignment, assignment1, assignment2, assignment3, " +
                "marks_allocated AS marksAllocated FROM student_internal_marks WHERE student_id = ? ORDER BY subject ASC",
                studentId
            );
        } catch (Exception ignored) {}
        snap.put("marks", marks);

        List<Map<String, Object>> fines = List.of();
        double pendingFineTotal = 0.0, paidFineTotal = 0.0;
        try {
            fines = jdbc.queryForList(
                "SELECT id, reason, amount, status, DATE_FORMAT(created_at, '%Y-%m-%d') AS createdAt " +
                "FROM student_fines WHERE student_id = ? ORDER BY id DESC",
                studentId
            );
            for (Map<String, Object> f : fines) {
                double amt = f.get("amount") instanceof Number n ? n.doubleValue() : 0.0;
                if ("PAID".equalsIgnoreCase(String.valueOf(f.get("status")))) paidFineTotal += amt;
                else pendingFineTotal += amt;
            }
        } catch (Exception ignored) {}
        snap.put("fines", fines);
        snap.put("pendingFineTotal", Math.round(pendingFineTotal * 100.0) / 100.0);
        snap.put("paidFineTotal", Math.round(paidFineTotal * 100.0) / 100.0);

        List<Map<String, Object>> leaves = List.of();
        try {
            cleanupExpiredApprovedLeaves(jdbc);
            leaves = jdbc.queryForList(
                "SELECT id, DATE_FORMAT(from_date, '%Y-%m-%d') AS fromDate, DATE_FORMAT(to_date, '%Y-%m-%d') AS toDate, " +
                "reason, status, COALESCE(faculty_status, 'PENDING') AS facultyStatus, hod_reason AS hodReason " +
                "FROM leave_requests WHERE student_id = ? ORDER BY id DESC",
                studentId
            );
        } catch (Exception ignored) {}
        snap.put("leaves", leaves);
        return snap;
    }

    public static void cleanupExpiredApprovedLeaves(JdbcTemplate jdbc) {
        try {
            jdbc.update(
                "DELETE FROM leave_requests " +
                "WHERE UPPER(status) = 'APPROVED' " +
                "AND COALESCE(approved_at, applied_at) < DATE_SUB(NOW(), INTERVAL 24 HOUR)"
            );
        } catch (Exception ignored) {
            try {
                jdbc.update(
                    "DELETE FROM leave_requests " +
                    "WHERE UPPER(status) = 'APPROVED' " +
                    "AND applied_at < DATE_SUB(NOW(), INTERVAL 24 HOUR)"
                );
            } catch (Exception ignoredFallback) {
            }
        }
    }

    public List<Map<String, Object>> getLeaves(Long studentId) {
        cleanupExpiredApprovedLeaves(jdbcTemplate);

        String sql = """
                SELECT id, DATE_FORMAT(from_date, '%Y-%m-%d') AS fromDate,
                       DATE_FORMAT(to_date, '%Y-%m-%d') AS toDate,
                       reason, status,
                       COALESCE(faculty_status, 'PENDING') AS facultyStatus,
                       faculty_reason AS facultyReason,
                       hod_reason AS hodReason,
                       DATE_FORMAT(applied_at, '%Y-%m-%d') AS appliedAt,
                       approved_at AS approvedAt
                FROM leave_requests
                WHERE student_id = ?
                ORDER BY applied_at DESC, id DESC
                """;

        return jdbcTemplate.queryForList(sql, studentId);
    }

    // =========================
    // BIRTHDAY WISHES
    // =========================

    // Send birthday wish
    public void saveBirthdayWish(
            Long senderId,
            Long receiverId,
            String message
    ) {

        String sql = """
                INSERT INTO birthday_wishes
                (sender_id, receiver_id, message, is_read)
                VALUES (?, ?, ?, FALSE)
                """;

        jdbcTemplate.update(
                sql,
                senderId,
                receiverId,
                message
        );
    }

    // Get all birthday wishes received by a student
    public List<Map<String, Object>> getBirthdayWishes(
            Long receiverId
    ) {

        String sql = """
                SELECT
                    bw.id,
                    bw.sender_id,
                    s.name AS sender_name,
                    s.department AS sender_department,
                    bw.message,
                    bw.is_read,
                    bw.sent_at
                FROM birthday_wishes bw
                JOIN students s
                    ON s.id = bw.sender_id
                WHERE bw.receiver_id = ?
                ORDER BY bw.sent_at DESC
                """;

        return jdbcTemplate.queryForList(
                sql,
                receiverId
        );
    }

    // Get unread birthday wish count
    public int getUnreadBirthdayWishCount(
            Long receiverId
    ) {

        String sql = """
                SELECT COUNT(*)
                FROM birthday_wishes
                WHERE receiver_id = ?
                AND is_read = FALSE
                """;

        Integer count =
                jdbcTemplate.queryForObject(
                        sql,
                        Integer.class,
                        receiverId
                );

        return count == null ? 0 : count;
    }

    // Mark birthday wish as read
    public void markBirthdayWishAsRead(
            Long wishId,
            Long receiverId
    ) {

        String sql = """
                UPDATE birthday_wishes
                SET is_read = TRUE
                WHERE id = ?
                AND receiver_id = ?
                """;

        jdbcTemplate.update(
                sql,
                wishId,
                receiverId
        );
    }

    // =========================
    // BIRTHDAY WISH REPLIES
    // =========================

    public boolean birthdayWishBelongsTo(Long wishId, Long receiverId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM birthday_wishes WHERE id = ? AND receiver_id = ?",
                Integer.class, wishId, receiverId);
        return count != null && count > 0;
    }

    public void saveBirthdayWishReply(Long wishId, Long senderId, Long receiverId, String message) {
        jdbcTemplate.update("""
                INSERT INTO birthday_wish_replies
                (wish_id, sender_id, receiver_id, message, is_read)
                VALUES (?, ?, ?, ?, FALSE)
                """, wishId, senderId, receiverId, message);
    }

    public List<Map<String, Object>> getBirthdayWishReplies(Long receiverId) {
        return jdbcTemplate.queryForList("""
                SELECT r.id, r.wish_id, r.sender_id,
                       s.name AS sender_name, r.message, r.is_read, r.sent_at
                FROM birthday_wish_replies r
                JOIN students s ON s.id = r.sender_id
                WHERE r.receiver_id = ?
                ORDER BY r.sent_at DESC
                """, receiverId);
    }

    public int getUnreadBirthdayWishReplyCount(Long receiverId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM birthday_wish_replies WHERE receiver_id = ? AND is_read = FALSE",
                Integer.class, receiverId);
        return count == null ? 0 : count;
    }

    public void markBirthdayWishReplyAsRead(Long replyId, Long receiverId) {
        jdbcTemplate.update("""
                UPDATE birthday_wish_replies SET is_read = TRUE
                WHERE id = ? AND receiver_id = ?
                """, replyId, receiverId);
    }

}
