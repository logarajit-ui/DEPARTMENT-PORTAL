package com.department.demo.department_portal.Controller;

import com.department.demo.department_portal.Model.Student;
import com.department.demo.department_portal.Service.StudentService;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
@RequestMapping("/api/auth")
@CrossOrigin(origins = "*")
public class AuthController {

    private final StudentService studentService;
    private final JdbcTemplate jdbcTemplate;

    public AuthController(StudentService studentService, JdbcTemplate jdbcTemplate) {
        this.studentService = studentService;
        this.jdbcTemplate = jdbcTemplate;
    }

    private String resolveColumn(String tableName, List<String> candidates) {
        try {
            List<Map<String, Object>> cols = jdbcTemplate.queryForList("SHOW COLUMNS FROM " + tableName);
            Set<String> actual = new HashSet<>();
            for (Map<String, Object> c : cols) {
                Object field = c.get("Field");
                if (field != null) {
                    actual.add(field.toString().toLowerCase(Locale.ROOT));
                }
            }
            for (String cand : candidates) {
                if (actual.contains(cand.toLowerCase(Locale.ROOT))) {
                    return cand;
                }
            }
        } catch (Exception ignored) {
        }
        return candidates.get(0);
    }

    private Map<String, Object> findAccountByIdentifier(String tableName, String identifier) {
        List<String> idCandidates = List.of(
                "college_id", "collegeId", "hod_id", "hodId", "faculty_id", "facultyId",
                "parent_id", "parentId", "register_no", "registerNo", "username", "user_name",
                "email", "code", "id"
        );
        List<Map<String, Object>> cols = jdbcTemplate.queryForList("SHOW COLUMNS FROM " + tableName);
        Set<String> actualLower = new HashSet<>();
        Map<String, String> actualMap = new HashMap<>();
        for (Map<String, Object> c : cols) {
            Object field = c.get("Field");
            if (field != null) {
                String raw = field.toString();
                String low = raw.toLowerCase(Locale.ROOT);
                actualLower.add(low);
                actualMap.putIfAbsent(low, raw);
            }
        }

        List<String> matchingCols = new ArrayList<>();
        for (String cand : idCandidates) {
            String low = cand.toLowerCase(Locale.ROOT);
            if (actualLower.contains(low)) {
                matchingCols.add(actualMap.get(low));
            }
        }
        if (matchingCols.isEmpty() && !actualMap.isEmpty()) {
            for (Map.Entry<String, String> e : actualMap.entrySet()) {
                if (!List.of("password", "pass", "pwd", "password_hash", "auto_password_plain", "updated_at", "date_of_birth", "dob", "name", "hod_name", "faculty_name", "parent_name", "department", "dept", "active", "student_id", "ward_id").contains(e.getKey())) {
                    matchingCols.add(e.getValue());
                }
            }
        }
        if (matchingCols.isEmpty()) {
            return null;
        }

        StringBuilder where = new StringBuilder("(");
        List<Object> params = new ArrayList<>();
        for (int i = 0; i < matchingCols.size(); i++) {
            if (i > 0) where.append(" OR ");
            String col = matchingCols.get(i);
            if ("id".equalsIgnoreCase(col)) {
                where.append("CAST(").append(col).append(" AS CHAR) = ?");
                params.add(identifier);
            } else {
                where.append("LOWER(TRIM(").append(col).append(")) = LOWER(TRIM(?))");
                params.add(identifier);
            }
        }
        where.append(")");

        if (actualLower.contains("active")) {
            where.append(" AND (active = TRUE OR active = 1)");
        }

        String sql = "SELECT * FROM " + tableName + " WHERE " + where + " LIMIT 1";
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params.toArray());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Object firstPresent(Map<String, Object> row, List<String> keys) {
        if (row == null) return null;
        for (String k : keys) {
            if (row.containsKey(k) && row.get(k) != null) {
                return row.get(k);
            }
            for (Map.Entry<String, Object> e : row.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(k) && e.getValue() != null) {
                    return e.getValue();
                }
            }
        }
        return null;
    }

    private boolean isRowActive(Map<String, Object> row) {
        Object act = firstPresent(row, List.of("active", "is_active", "enabled"));
        if (act == null) return true;
        if (act instanceof Boolean b) return b;
        if (act instanceof Number n) return n.intValue() != 0;
        String s = act.toString().trim().toLowerCase(Locale.ROOT);
        return s.equals("true") || s.equals("1") || s.equals("yes") || s.equals("y");
    }

    private static final List<DateTimeFormatter> DOB_FORMATTERS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd")
    );

    private static final List<String> DOB_KEYS = List.of(
            "date_of_birth", "dateOfBirth", "dob", "birth_date", "birthDate"
    );

    private LocalDate parseDateOfBirth(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        for (DateTimeFormatter fmt : DOB_FORMATTERS) {
            try {
                return LocalDate.parse(trimmed, fmt);
            } catch (Exception ignored) {
            }
        }
        if (trimmed.length() >= 10) {
            String prefix = trimmed.substring(0, 10);
            for (DateTimeFormatter fmt : DOB_FORMATTERS) {
                try {
                    return LocalDate.parse(prefix, fmt);
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private LocalDate extractLocalDate(Object val) {
        if (val == null) return null;
        if (val instanceof LocalDate ld) return ld;
        if (val instanceof java.sql.Date sd) return sd.toLocalDate();
        if (val instanceof java.sql.Timestamp ts) return ts.toLocalDateTime().toLocalDate();
        if (val instanceof java.util.Date ud) return new java.sql.Date(ud.getTime()).toLocalDate();
        return parseDateOfBirth(String.valueOf(val));
    }

    private LocalDate extractRowDob(Map<String, Object> row) {
        return extractLocalDate(firstPresent(row, DOB_KEYS));
    }

    private Map<String, Object> findAccountInUsersTable(String identifier, List<String> allowedRoles) {
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT * FROM users WHERE LOWER(TRIM(college_id)) = LOWER(TRIM(?))",
                    identifier
            );
            for (Map<String, Object> row : rows) {
                String r = String.valueOf(firstPresent(row, List.of("role"))).trim().toUpperCase(Locale.ROOT);
                if (allowedRoles.contains(r)) {
                    return row;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private LocalDate findStudentDobById(Object studentIdObj) {
        if (studentIdObj == null) return null;
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT date_of_birth FROM students WHERE id = ? LIMIT 1",
                    Long.valueOf(String.valueOf(studentIdObj).trim())
            );
            if (!rows.isEmpty()) {
                return extractLocalDate(rows.get(0).get("date_of_birth"));
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private Object resolveLinkedStudentId(Map<String, Object> parentRow) {
        Object directId = firstPresent(parentRow, List.of("student_id", "studentId", "ward_id", "wardId"));
        if (directId != null && !String.valueOf(directId).isBlank()) {
            return directId;
        }
        Object regVal = firstPresent(parentRow, List.of(
                "student_register_no", "studentRegisterNo", "ward_register_no", "wardRegisterNo",
                "register_no", "registerNo", "child_register_no"
        ));
        if (regVal != null && !String.valueOf(regVal).isBlank()) {
            try {
                String regCol = resolveColumn("students", List.of("register_no", "registerNo", "college_id", "roll_no"));
                List<Map<String, Object>> stRows = jdbcTemplate.queryForList(
                        "SELECT id FROM students WHERE LOWER(TRIM(" + regCol + ")) = LOWER(TRIM(?)) LIMIT 1",
                        String.valueOf(regVal).trim()
                );
                if (!stRows.isEmpty() && stRows.get(0).get("id") != null) {
                    return stRows.get(0).get("id");
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> data, HttpSession session) {
        try {
            String role = data.getOrDefault("role", "STUDENT").trim().toUpperCase();
            String collegeId = data.get("collegeId");
            String dobRaw = data.get("dateOfBirth");
            if (dobRaw == null || dobRaw.isBlank()) {
                dobRaw = data.get("password");
            }

            if (collegeId == null || collegeId.isBlank() || dobRaw == null || dobRaw.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of(
                        "message", "ID and Date of Birth are required."));
            }

            LocalDate inputDob = parseDateOfBirth(dobRaw);
            if (inputDob == null) {
                return ResponseEntity.badRequest().body(Map.of(
                        "message", "Invalid Date of Birth format. Use YYYY-MM-DD."));
            }

            String idTrimmed = collegeId.trim();

            if ("STUDENT".equals(role)) {
                String regCol = resolveColumn("students", List.of("register_no", "registerNo", "college_id", "roll_no"));
                List<Map<String, Object>> stRows = jdbcTemplate.queryForList(
                        "SELECT id FROM students WHERE UPPER(TRIM(" + regCol + ")) = UPPER(TRIM(?)) LIMIT 1",
                        idTrimmed);
                if (stRows.isEmpty()) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Invalid register number or date of birth."));
                }
                Long sid = ((Number) stRows.get(0).get("id")).longValue();
                Optional<Student> found = studentService.getStudentById(sid);
                if (found.isEmpty()) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Student profile not found"));
                }
                Student student = found.get();
                if (student.getDateOfBirth() == null || !student.getDateOfBirth().equals(inputDob)) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Invalid register number or date of birth."));
                }
                Map<String, Object> user = new HashMap<>();
                user.put("id", student.getId());
                user.put("registerNo", student.getRegisterNo());
                user.put("name", student.getName());
                user.put("dateOfBirth", student.getDateOfBirth());
                user.put("department", student.getDepartment());
                user.put("year", student.getYear());
                user.put("section", student.getSection());
                user.put("achievements", student.getAchievements());
                user.put("activities", student.getActivities());
                user.put("certificates", student.getCertificates());
                user.put("internship", student.getInternship());
                user.put("role", "STUDENT");
                session.setAttribute("portalUser", user);
                session.setAttribute("portalRole", "STUDENT");
                return ResponseEntity.ok(user);
            }

            if ("FACULTY".equals(role)) {
                Map<String, Object> row = findAccountByIdentifier("faculty_accounts", idTrimmed);
                Map<String, Object> usersFallback = findAccountInUsersTable(idTrimmed, List.of("FACULTY"));
                if (row == null && usersFallback == null) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Invalid Faculty ID or Date of Birth."));
                }
                if (row != null && !isRowActive(row)) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Faculty account '" + idTrimmed + "' is inactive."));
                }
                LocalDate accountDob = extractRowDob(row);
                if (accountDob == null && usersFallback != null) {
                    accountDob = extractRowDob(usersFallback);
                }
                if (accountDob == null || !accountDob.equals(inputDob)) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Invalid Faculty ID or Date of Birth."));
                }
                Map<String, Object> sourceRow = row != null ? row : usersFallback;
                Object loginId = firstPresent(sourceRow, List.of("college_id", "faculty_id", "register_no", "username", "code", "id"));
                Object userName = firstPresent(sourceRow, List.of("name", "faculty_name", "full_name"));
                Object userDept = firstPresent(sourceRow, List.of("department", "dept"));
                Map<String, Object> user = new HashMap<>();
                user.put("id", sourceRow.get("id"));
                user.put("collegeId", loginId);
                user.put("name", userName);
                user.put("department", userDept);
                user.put("role", "FACULTY");
                session.setAttribute("portalUser", user);
                session.setAttribute("portalRole", "FACULTY");
                return ResponseEntity.ok(user);
            }

            if ("HOD".equals(role)) {
                Map<String, Object> row = findAccountByIdentifier("hod_accounts", idTrimmed);
                Map<String, Object> usersFallback = findAccountInUsersTable(idTrimmed, List.of("HOD", "ADMIN"));
                if (row == null && usersFallback == null) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Invalid HOD ID or Date of Birth."));
                }
                if (row != null && !isRowActive(row)) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "HOD account '" + idTrimmed + "' is inactive."));
                }
                LocalDate accountDob = extractRowDob(row);
                if (accountDob == null && usersFallback != null) {
                    accountDob = extractRowDob(usersFallback);
                }
                if (accountDob == null || !accountDob.equals(inputDob)) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Invalid HOD ID or Date of Birth."));
                }
                Map<String, Object> sourceRow = row != null ? row : usersFallback;
                Object loginId = firstPresent(sourceRow, List.of("college_id", "hod_id", "register_no", "username", "code", "id"));
                Object userName = firstPresent(sourceRow, List.of("name", "hod_name", "full_name"));
                Object userDept = firstPresent(sourceRow, List.of("department", "dept"));
                Map<String, Object> user = new HashMap<>();
                user.put("id", sourceRow.get("id"));
                user.put("collegeId", loginId);
                user.put("name", userName);
                user.put("department", userDept);
                user.put("role", "HOD");
                session.setAttribute("portalUser", user);
                session.setAttribute("portalRole", "HOD");
                return ResponseEntity.ok(user);
            }

            if ("PARENT".equals(role)) {
                Map<String, Object> row = findAccountByIdentifier("parent_accounts", idTrimmed);
                if (row == null) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Invalid Parent ID or Date of Birth."));
                }
                if (!isRowActive(row)) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Parent account '" + idTrimmed + "' is inactive."));
                }
                Object linkedStudentId = resolveLinkedStudentId(row);
                LocalDate accountDob = extractRowDob(row);
                if (accountDob == null && linkedStudentId != null) {
                    accountDob = findStudentDobById(linkedStudentId);
                }
                if (accountDob == null || !accountDob.equals(inputDob)) {
                    return ResponseEntity.status(401).body(Map.of(
                            "message", "Invalid Parent ID or Date of Birth."));
                }

                Object loginId = firstPresent(row, List.of("college_id", "parent_id", "username", "code", "id"));
                Object userName = firstPresent(row, List.of("name", "parent_name", "full_name"));
                Map<String, Object> user = new HashMap<>();
                user.put("id", row.get("id"));
                user.put("collegeId", loginId);
                user.put("name", userName);
                user.put("studentId", linkedStudentId);
                user.put("role", "PARENT");
                session.setAttribute("portalUser", user);
                session.setAttribute("portalRole", "PARENT");
                return ResponseEntity.ok(user);
            }

            return ResponseEntity.badRequest().body(Map.of("message", "Unsupported login role."));
        } catch (Exception e) {
            e.printStackTrace();
            String msg = e.getMessage() != null ? e.getMessage() : "Check database tables and server logs.";
            return ResponseEntity.internalServerError().body(Map.of(
                    "message", "Login failed: " + msg));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(HttpSession session) {
        Object user = session.getAttribute("portalUser");
        if (user == null) {
            return ResponseEntity.ok(Map.of("loggedIn", false));
        }
        return ResponseEntity.ok(Map.of("loggedIn", true, "user", user));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpSession session) {
        session.invalidate();
        return ResponseEntity.ok(Map.of("success", true, "message", "Logged out successfully"));
    }
}
