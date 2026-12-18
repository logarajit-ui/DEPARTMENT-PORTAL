package com.department.demo.department_portal.Controller;

import com.department.demo.department_portal.Repository.PortalJdbcRepository;
import jakarta.servlet.http.HttpSession;
import jakarta.annotation.PostConstruct;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.sql.Date;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.*;

@RestController
@CrossOrigin(origins = "*")
public class AdminController {
    private final JdbcTemplate jdbcTemplate;
    public AdminController(JdbcTemplate jdbcTemplate) { this.jdbcTemplate = jdbcTemplate; }

    private String role(HttpSession s){ Object v=s.getAttribute("portalRole"); return v==null?"":v.toString().toUpperCase(); }
    private boolean isHod(HttpSession s){ return "HOD".equals(role(s)); }
    private boolean loggedIn(HttpSession s){ return s.getAttribute("portalUser")!=null; }
    private ResponseEntity<?> unauthorized(){ return ResponseEntity.status(401).body(Map.of("message","Please login first.")); }
    private ResponseEntity<?> forbidden(){ return ResponseEntity.status(403).body(Map.of("message","HOD access required.")); }
    @SuppressWarnings("unchecked") private Map<String,Object> user(HttpSession s){ return (Map<String,Object>)s.getAttribute("portalUser"); }

    private Long resolveStudentIdFromSession(HttpSession s){
        Map<String,Object> current = user(s);
        if(current == null) return null;
        for(String key : List.of("studentId", "student_id", "id", "userId", "user_id")) {
            Object val = current.get(key);
            if(val != null && !val.toString().isBlank()) {
                try {
                    return Long.valueOf(val.toString().trim());
                } catch(NumberFormatException ignored) {}
            }
        }
        return null;
    }

    @PostConstruct
    public void ensureFinePaymentColumns(){
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS student_fines (" +
                "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                "student_id BIGINT NOT NULL," +
                "faculty_id BIGINT NOT NULL DEFAULT 0," +
                "reason VARCHAR(255) NOT NULL," +
                "amount DECIMAL(10,2) NOT NULL DEFAULT 0.00," +
                "status VARCHAR(20) NOT NULL DEFAULT 'PENDING'," +
                "payment_method VARCHAR(30) NULL," +
                "upi_reference VARCHAR(120) NULL," +
                "payment_reference VARCHAR(120) NULL," +
                "paid_at TIMESTAMP NULL," +
                "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP" +
                ") ENGINE=InnoDB");
        for(String alter : List.of(
                "ALTER TABLE student_fines ADD COLUMN payment_method VARCHAR(30) NULL",
                "ALTER TABLE student_fines ADD COLUMN upi_reference VARCHAR(120) NULL",
                "ALTER TABLE student_fines ADD COLUMN payment_reference VARCHAR(120) NULL",
                "ALTER TABLE student_fines ADD COLUMN paid_at TIMESTAMP NULL",
                "ALTER TABLE leave_requests ADD COLUMN approved_at TIMESTAMP NULL",
                "ALTER TABLE department_events ADD COLUMN category VARCHAR(30) NOT NULL DEFAULT 'EVENT'",
                "ALTER TABLE students ADD COLUMN parent_phone VARCHAR(30) NULL"
        )) {
            try { jdbcTemplate.execute(alter); } catch (Exception ignored) {}
        }
        try { PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate); } catch (Exception ignored) {}
        try { PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate); } catch (Exception ignored) {}
    }

    @PostMapping(value="/api/admin/announcements", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> createAnnouncement(@RequestParam String title,
            @RequestParam String message,
            @RequestParam(value="file",required=false) MultipartFile file,
            HttpSession session){
        if(!isHod(session)) return forbidden();
        if(title.isBlank()||message.isBlank()) return ResponseEntity.badRequest().body(Map.of("message","Title and message are required."));
        if(file!=null&&!file.isEmpty()&&!MediaType.APPLICATION_PDF_VALUE.equalsIgnoreCase(file.getContentType())) return ResponseEntity.badRequest().body(Map.of("message","Only PDF files are allowed."));
        try{
            Map<String,Object> u=user(session);
            jdbcTemplate.update("INSERT INTO announcements " +
                "                (title,message,posted_by,posted_role,pdf_name,pdf_type,pdf_data) " +
                "                VALUES (?,?,?,?,?,?,?) ", title.trim(),message.trim(),String.valueOf(u.getOrDefault("name","HOD")),"HOD",
                file==null||file.isEmpty()?null:file.getOriginalFilename(), file==null||file.isEmpty()?null:file.getContentType(), file==null||file.isEmpty()?null:file.getBytes());
            return ResponseEntity.ok(Map.of("success",true,"message","Message sent successfully."));
        }catch(Exception e){e.printStackTrace();return ResponseEntity.internalServerError().body(Map.of("message","Failed to send message: "+e.getMessage()));}
    }

    @GetMapping("/api/students/announcements")
    public ResponseEntity<?> getAnnouncements(HttpSession s){
        if(!loggedIn(s)) return unauthorized();
        return ResponseEntity.ok(jdbcTemplate.queryForList("SELECT id,title,message,posted_by AS postedBy,posted_role AS postedRole,posted_at AS postedAt, " +
                "            pdf_name AS pdfName,pdf_type AS pdfType,CASE WHEN pdf_data IS NULL THEN FALSE ELSE TRUE END AS hasPdf " +
                "            FROM announcements ORDER BY posted_at DESC,id DESC "));
    }

    @GetMapping("/api/students/announcements/{id}/file")
    public ResponseEntity<byte[]> getAnnouncementFile(@PathVariable Long id,HttpSession s){
        if(!loggedIn(s)) return ResponseEntity.status(401).build();
        List<Map<String,Object>> r=jdbcTemplate.queryForList("SELECT pdf_name,pdf_type,pdf_data FROM announcements WHERE id=?",id);
        if(r.isEmpty()||r.get(0).get("pdf_data")==null) return ResponseEntity.notFound().build();
        Map<String,Object> x=r.get(0); String type=String.valueOf(x.getOrDefault("pdf_type",MediaType.APPLICATION_PDF_VALUE));
        return ResponseEntity.ok().header("Content-Type",type).header("Content-Disposition","inline; filename=\""+x.get("pdf_name")+"\"").body((byte[])x.get("pdf_data"));
    }

    @PostMapping(value="/api/admin/events", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> createEvent(@RequestParam String title,@RequestParam String eventDate,
            @RequestParam(required=false,defaultValue="") String eventTime,@RequestParam(required=false,defaultValue="") String location,
            @RequestParam(required=false,defaultValue="") String description,@RequestParam(required=false,defaultValue="EVENT") String category,
            @RequestParam(value="file",required=false) MultipartFile file,HttpSession session){
        if(!isHod(session)) return forbidden();
        if(title.isBlank()||eventDate.isBlank()) return ResponseEntity.badRequest().body(Map.of("message","Event title and date are required."));
        if(file!=null&&!file.isEmpty()&&!MediaType.APPLICATION_PDF_VALUE.equalsIgnoreCase(file.getContentType())) return ResponseEntity.badRequest().body(Map.of("message","Only PDF files are allowed."));
        String normalizedCategory = "CALENDAR".equalsIgnoreCase(category == null ? "" : category.trim()) ? "CALENDAR" : "EVENT";
        try{
            Map<String,Object> u=user(session);
            jdbcTemplate.update("INSERT INTO department_events " +
                "                (title,event_date,event_time,location,description,category,created_by,created_role,pdf_name,pdf_type,pdf_data) " +
                "                VALUES (?,?,?,?,?,?,?,?,?,?,?) ",title.trim(),Date.valueOf(eventDate),eventTime,location,description,normalizedCategory,String.valueOf(u.getOrDefault("name","HOD")),"HOD",
                file==null||file.isEmpty()?null:file.getOriginalFilename(),file==null||file.isEmpty()?null:file.getContentType(),file==null||file.isEmpty()?null:file.getBytes());
            String okMsg = "CALENDAR".equals(normalizedCategory) ? "Calendar entry added successfully." : "Event added successfully.";
            return ResponseEntity.ok(Map.of("success",true,"category",normalizedCategory,"message",okMsg));
        }catch(Exception e){e.printStackTrace();return ResponseEntity.internalServerError().body(Map.of("message","Failed to add event: "+e.getMessage()));}
    }

    @GetMapping("/api/students/events")
    public ResponseEntity<?> getEvents(HttpSession s){
        if(!loggedIn(s)) return unauthorized();
        return ResponseEntity.ok(jdbcTemplate.queryForList("SELECT id,title,DATE_FORMAT(event_date,'%Y-%m-%d') AS eventDate,location,description, " +
                "            COALESCE(category,'EVENT') AS category,created_by AS createdBy,created_role AS createdRole,pdf_name AS pdfName,pdf_type AS pdfType,CASE WHEN pdf_data IS NULL THEN FALSE ELSE TRUE END AS hasPdf " +
                "            FROM department_events ORDER BY event_date ASC,id DESC "));
    }

    @GetMapping("/api/students/events/{id}/file")
    public ResponseEntity<byte[]> getEventFile(@PathVariable Long id,HttpSession s){
        if(!loggedIn(s)) return ResponseEntity.status(401).build();
        List<Map<String,Object>> r=jdbcTemplate.queryForList("SELECT pdf_name,pdf_type,pdf_data FROM department_events WHERE id=?",id);
        if(r.isEmpty()||r.get(0).get("pdf_data")==null) return ResponseEntity.notFound().build();
        Map<String,Object> x=r.get(0); String type=String.valueOf(x.getOrDefault("pdf_type",MediaType.APPLICATION_PDF_VALUE));
        return ResponseEntity.ok().header("Content-Type",type).header("Content-Disposition","inline; filename=\""+x.get("pdf_name")+"\"").body((byte[])x.get("pdf_data"));
    }

    @GetMapping("/api/admin/students")
    public ResponseEntity<?> getAllStudents(HttpSession s){
        if(!isHod(s)) return forbidden();
        List<Map<String,Object>> rows = jdbcTemplate.queryForList("SELECT id,register_no AS registerNo,name,date_of_birth AS dateOfBirth,department,year,section,parent_phone AS parentPhone,achievements,activities,certificates,internship, " +
                "            (SELECT id FROM student_photos p WHERE p.student_id=students.id ORDER BY uploaded_at DESC,id DESC LIMIT 1) AS photoId " +
                "            FROM students ORDER BY name ASC ");
        Map<Long, String> parentPhones = PortalJdbcRepository.loadStudentParentPhones(jdbcTemplate);
        for (Map<String,Object> r : rows) {
            Long sid = r.get("id") instanceof Number ? ((Number) r.get("id")).longValue() : null;
            if (sid != null && (r.get("parentPhone") == null || String.valueOf(r.get("parentPhone")).isBlank())) {
                String resolved = parentPhones.get(sid);
                if (resolved != null && !resolved.isBlank()) r.put("parentPhone", resolved);
            }
        }
        return ResponseEntity.ok(rows);
    }

    @GetMapping("/api/admin/students/{id}")
    public ResponseEntity<?> getStudent(@PathVariable Long id,HttpSession s){
        if(!isHod(s)) return forbidden();
        List<Map<String,Object>> r=jdbcTemplate.queryForList("SELECT id,register_no AS registerNo,name,DATE_FORMAT(date_of_birth,'%Y-%m-%d') AS dateOfBirth,department,year,section,parent_phone AS parentPhone,achievements,activities,certificates,internship, " +
                "            (SELECT id FROM student_photos p WHERE p.student_id=students.id ORDER BY uploaded_at DESC,id DESC LIMIT 1) AS photoId " +
                "            FROM students WHERE id=? ",id);
        if(r.isEmpty()) return ResponseEntity.notFound().build(); return ResponseEntity.ok(r.get(0));
    }

    @GetMapping("/api/admin/students/{id}/details")
    public ResponseEntity<?> getStudentFullDetails(@PathVariable Long id, HttpSession s){
        if(!isHod(s)) return forbidden();
        List<Map<String,Object>> r=jdbcTemplate.queryForList("SELECT id,register_no AS registerNo,name,DATE_FORMAT(date_of_birth,'%Y-%m-%d') AS dateOfBirth,department,year,section,parent_phone AS parentPhone,achievements,activities,certificates,internship, " +
                "            (SELECT id FROM student_photos p WHERE p.student_id=students.id ORDER BY uploaded_at DESC,id DESC LIMIT 1) AS photoId " +
                "            FROM students WHERE id=? ",id);
        if(r.isEmpty()) return ResponseEntity.notFound().build();
        Map<String,Object> result = new HashMap<>(PortalJdbcRepository.buildStudentAcademicSnapshot(jdbcTemplate, id));
        result.put("student", r.get(0));
        try {
            PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate);
            result.put("parentMessages", jdbcTemplate.queryForList(
                "SELECT id, student_id AS studentId, faculty_name AS facultyName, title, message, hod_note AS hodNote, status, " +
                "DATE_FORMAT(created_at, '%Y-%m-%d') AS createdAt, DATE_FORMAT(sent_to_parent_at, '%Y-%m-%d') AS sentToParentAt " +
                "FROM student_parent_messages WHERE student_id = ? ORDER BY id DESC", id
            ));
        } catch (Exception ignored) {
            result.put("parentMessages", List.of());
        }
        return ResponseEntity.ok(result);
    }

    @GetMapping("/api/admin/students-summary")
    public ResponseEntity<?> getStudentsSummary(HttpSession s){
        if(!isHod(s)) return forbidden();
        PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate);
        PortalJdbcRepository.cleanupExpiredApprovedLeaves(jdbcTemplate);
        List<Map<String,Object>> students = jdbcTemplate.queryForList(
            "SELECT id, register_no AS registerNo, name, department, year, section, parent_phone AS parentPhone FROM students ORDER BY name ASC"
        );
        Map<Long, String> parentPhones = PortalJdbcRepository.loadStudentParentPhones(jdbcTemplate);
        List<Map<String,Object>> studentSummaries = new ArrayList<>();
        double pctSum = 0.0;
        int attTrackedCount = 0;
        int lowAttCount = 0;
        double totalPendingFines = 0.0;
        for (Map<String,Object> st : students) {
            Long sid = ((Number) st.get("id")).longValue();
            Map<String,Object> snap = PortalJdbcRepository.buildStudentAcademicSnapshot(jdbcTemplate, sid);
            @SuppressWarnings("unchecked")
            Map<String,Object> att = (Map<String,Object>) snap.get("attendance");
            int totalDays = ((Number) att.getOrDefault("totalDays", 0)).intValue();
            double pct = ((Number) att.getOrDefault("percentage", 0.0)).doubleValue();
            if (totalDays > 0) {
                pctSum += pct;
                attTrackedCount++;
                if (pct < 75.0) lowAttCount++;
            }
            double pendingFine = ((Number) snap.getOrDefault("pendingFineTotal", 0.0)).doubleValue();
            totalPendingFines += pendingFine;
            @SuppressWarnings("unchecked")
            List<?> marksList = (List<?>) snap.get("marks");
            @SuppressWarnings("unchecked")
            List<?> leavesList = (List<?>) snap.get("leaves");

            Map<String,Object> row = new HashMap<>(st);
            if ((row.get("parentPhone") == null || String.valueOf(row.get("parentPhone")).isBlank()) && parentPhones.containsKey(sid)) {
                row.put("parentPhone", parentPhones.get(sid));
            }
            row.put("attendancePct", pct);
            row.put("presentDays", att.getOrDefault("presentDays", 0));
            row.put("totalDays", totalDays);
            row.put("subjectsCount", marksList == null ? 0 : marksList.size());
            row.put("pendingFines", pendingFine);
            row.put("leaveCount", leavesList == null ? 0 : leavesList.size());
            studentSummaries.add(row);
        }

        List<Map<String,Object>> parentMessages = jdbcTemplate.queryForList(
            "SELECT m.id, m.student_id AS studentId, s.name AS studentName, s.register_no AS registerNo, s.year, s.section, " +
            "m.faculty_name AS facultyName, m.title, m.message, m.hod_note AS hodNote, m.status, " +
            "DATE_FORMAT(m.created_at, '%Y-%m-%d') AS createdAt, " +
            "DATE_FORMAT(m.sent_to_parent_at, '%Y-%m-%d') AS sentToParentAt " +
            "FROM student_parent_messages m LEFT JOIN students s ON s.id = m.student_id " +
            "ORDER BY CASE WHEN UPPER(m.status) = 'SENT_TO_HOD' THEN 0 ELSE 1 END, m.id DESC"
        );
        long pendingMsgs = parentMessages.stream().filter(m -> "SENT_TO_HOD".equalsIgnoreCase(String.valueOf(m.get("status")))).count();
        long sentMsgs = parentMessages.stream().filter(m -> "SENT_TO_PARENT".equalsIgnoreCase(String.valueOf(m.get("status")))).count();

        Map<String,Object> summary = new HashMap<>();
        summary.put("totalStudents", students.size());
        summary.put("avgAttendance", attTrackedCount == 0 ? 0.0 : Math.round((pctSum / attTrackedCount) * 10.0) / 10.0);
        summary.put("lowAttendanceCount", lowAttCount);
        summary.put("totalPendingFines", Math.round(totalPendingFines * 100.0) / 100.0);
        summary.put("pendingParentMessages", pendingMsgs);
        summary.put("sentParentMessages", sentMsgs);

        return ResponseEntity.ok(Map.of(
            "summary", summary,
            "students", studentSummaries,
            "parentMessages", parentMessages
        ));
    }

    @PutMapping("/api/admin/parent-messages/{id}/send")
    public ResponseEntity<?> forwardParentMessage(@PathVariable Long id, @RequestBody(required = false) Map<String,Object> body, HttpSession s){
        if(!isHod(s)) return forbidden();
        PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate);
        Map<String,Object> payload = body == null ? Map.of() : body;
        String hodNote = String.valueOf(payload.getOrDefault("hodNote", "")).trim();
        String customMsg = payload.containsKey("message") ? String.valueOf(payload.get("message")).trim() : null;
        int updated;
        if (customMsg != null && !customMsg.isBlank()) {
            updated = jdbcTemplate.update(
                "UPDATE student_parent_messages SET message = ?, hod_note = ?, status = 'SENT_TO_PARENT', sent_to_parent_at = CURRENT_TIMESTAMP WHERE id = ?",
                customMsg, hodNote.isBlank() ? null : hodNote, id
            );
        } else {
            updated = jdbcTemplate.update(
                "UPDATE student_parent_messages SET hod_note = ?, status = 'SENT_TO_PARENT', sent_to_parent_at = CURRENT_TIMESTAMP WHERE id = ?",
                hodNote.isBlank() ? null : hodNote, id
            );
        }
        if (updated == 0) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("success", true, "message", "Student details sent to Parent."));
    }

    @PostMapping("/api/admin/parent-messages")
    public ResponseEntity<?> sendDirectParentMessage(@RequestBody Map<String,Object> body, HttpSession s){
        if(!isHod(s)) return forbidden();
        PortalJdbcRepository.ensureStudentParentMessagesTable(jdbcTemplate);
        try {
            Object sidRaw = body.get("studentId");
            if (sidRaw == null || String.valueOf(sidRaw).isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Student is required."));
            }
            Long studentId = Long.valueOf(String.valueOf(sidRaw).trim());
            String title = String.valueOf(body.getOrDefault("title", "Student Progress Summary")).trim();
            String message = String.valueOf(body.getOrDefault("message", "")).trim();
            if (title.isBlank() || message.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Title and message are required."));
            }
            Map<String,Object> u = user(s);
            String hodName = String.valueOf(u != null ? u.getOrDefault("name", "HOD") : "HOD");
            jdbcTemplate.update(
                "INSERT INTO student_parent_messages (student_id, faculty_id, faculty_name, title, message, hod_note, status, sent_to_parent_at) " +
                "VALUES (?, 0, ?, ?, ?, ?, 'SENT_TO_PARENT', CURRENT_TIMESTAMP)",
                studentId, hodName + " (HOD)", title, message, "Sent directly by HOD"
            );
            return ResponseEntity.ok(Map.of("success", true, "message", "Message sent to Parent."));
        } catch (Exception ex) {
            return ResponseEntity.badRequest().body(Map.of("message", "Unable to send message to Parent."));
        }
    }

    @PutMapping("/api/admin/students/{id}")
    public ResponseEntity<?> updateStudentProfile(@PathVariable Long id, @RequestBody Map<String,Object> data, HttpSession s){
        if(!isHod(s)) return forbidden();
        try {
            List<Map<String,Object>> rows = jdbcTemplate.queryForList(
                "SELECT id,name,date_of_birth,department,year,section,parent_phone,achievements,activities,certificates,internship FROM students WHERE id=?", id);
            if(rows.isEmpty()) return ResponseEntity.notFound().build();
            Map<String,Object> old = rows.get(0);
            Object dobValue = data.getOrDefault("dateOfBirth", old.get("date_of_birth"));
            Date dob = null;
            if (dobValue instanceof Date d) {
                dob = d;
            } else if (dobValue != null && !dobValue.toString().isBlank()) {
                dob = Date.valueOf(dobValue.toString().trim().substring(0, 10));
            }
            jdbcTemplate.update("UPDATE students SET name=?,date_of_birth=?,department=?,year=?,section=?,parent_phone=?,achievements=?,activities=?,certificates=?,internship=? WHERE id=?",
                data.getOrDefault("name", old.get("name")), dob,
                data.getOrDefault("department", old.get("department")),
                data.getOrDefault("year", old.get("year")),
                data.getOrDefault("section", old.get("section")),
                data.getOrDefault("parentPhone", old.get("parent_phone")),
                data.getOrDefault("achievements", old.get("achievements")),
                data.getOrDefault("activities", old.get("activities")),
                data.getOrDefault("certificates", old.get("certificates")),
                data.getOrDefault("internship", old.get("internship")), id);
            return getStudent(id, s);
        } catch(Exception ex) {
            ex.printStackTrace();
            return ResponseEntity.badRequest().body(Map.of("message", "Unable to update student profile. Check the date format (YYYY-MM-DD)."));
        }
    }

    @PutMapping("/api/admin/students-summary/phones")
    public ResponseEntity<?> saveBulkParentPhones(@RequestBody List<Map<String,Object>> items, HttpSession s){
        if(!isHod(s)) return forbidden();
        if(items == null) return ResponseEntity.badRequest().body(Map.of("message", "Phone list is required."));
        int updated = 0;
        for (Map<String,Object> item : items) {
            Object sidRaw = item.get("studentId");
            if (sidRaw == null) continue;
            try {
                Long sid = Long.valueOf(String.valueOf(sidRaw).trim());
                String phone = String.valueOf(item.getOrDefault("parentPhone", "")).trim();
                updated += jdbcTemplate.update("UPDATE students SET parent_phone = ? WHERE id = ?", phone.isBlank() ? null : phone, sid);
            } catch (Exception ignored) {}
        }
        return ResponseEntity.ok(Map.of("success", true, "updated", updated, "message", "Parent phone numbers saved."));
    }

    // Student views fines entered by faculty in student_fines
    @GetMapping("/api/students/fines/my")
    public ResponseEntity<?> getMyFines(HttpSession s){
        if(!"STUDENT".equals(role(s))) return ResponseEntity.status(403).body(Map.of("message","Student access required."));
        if(!loggedIn(s)) return unauthorized();
        Long studentId = resolveStudentIdFromSession(s);
        if(studentId == null) return ResponseEntity.badRequest().body(Map.of("message","Student session ID not found."));
        return ResponseEntity.ok(jdbcTemplate.queryForList(
            "SELECT f.id, f.student_id AS studentId, f.reason, f.amount, f.status, " +
            "f.payment_method AS paymentMethod, f.upi_reference AS upiReference, " +
            "COALESCE(f.payment_reference, f.upi_reference) AS paymentReference, " +
            "DATE_FORMAT(f.paid_at, '%Y-%m-%d') AS paidAt, DATE_FORMAT(f.created_at, '%Y-%m-%d') AS createdAt, " +
            "s.name AS studentName, s.register_no AS registerNo, s.department " +
            "FROM student_fines f " +
            "LEFT JOIN students s ON s.id = f.student_id " +
            "WHERE f.student_id=? ORDER BY f.created_at DESC, f.id DESC",
            studentId));
    }

    // Student pays a pending fine (supports QR / GPAY / UPI / CARD / CASH / ONLINE)
    @PostMapping("/api/students/fines/{id}/pay")
    public ResponseEntity<?> payFine(@PathVariable Long id, @RequestBody(required=false) Map<String,Object> body, HttpSession s){
        if(!"STUDENT".equals(role(s))) return ResponseEntity.status(403).body(Map.of("message","Student access required."));
        if(!loggedIn(s)) return unauthorized();
        Long studentId = resolveStudentIdFromSession(s);
        if(studentId == null) return ResponseEntity.badRequest().body(Map.of("message","Student session ID not found."));

        Map<String,Object> payload = body == null ? Map.of() : body;
        String method = String.valueOf(payload.getOrDefault("paymentMethod", payload.getOrDefault("method", "GPAY"))).trim().toUpperCase();
        if(method.isBlank()) method = "GPAY";
        if(!Set.of("QR", "GPAY", "UPI", "CARD", "CASH", "ONLINE").contains(method)) {
            return ResponseEntity.badRequest().body(Map.of("message","Invalid payment method. Allowed: QR, GPAY, UPI, CARD, CASH, ONLINE."));
        }
        String reference = String.valueOf(payload.getOrDefault("paymentReference", payload.getOrDefault("upiReference", payload.getOrDefault("reference", "")))).trim();
        if(reference.isBlank()) {
            reference = method + "-" + studentId + "-" + id + "-" + System.currentTimeMillis();
        } else if(reference.length() > 120) {
            return ResponseEntity.badRequest().body(Map.of("message","Payment reference must be 120 characters or less."));
        }

        List<Map<String,Object>> rows = jdbcTemplate.queryForList(
            "SELECT id, status, amount FROM student_fines WHERE id=? AND student_id=?", id, studentId);
        if(rows.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("message","Fine record not found for this student."));
        }
        String currentStatus = String.valueOf(rows.get(0).getOrDefault("status", "PENDING")).trim().toUpperCase();
        if("PAID".equals(currentStatus)) {
            return ResponseEntity.badRequest().body(Map.of("message","This fine has already been paid."));
        }

        int updated = jdbcTemplate.update(
            "UPDATE student_fines SET status='PAID', payment_method=?, upi_reference=?, payment_reference=?, paid_at=CURRENT_TIMESTAMP " +
            "WHERE id=? AND student_id=? AND UPPER(status)<>'PAID'",
            method, reference, reference, id, studentId);
        if(updated == 0) {
            return ResponseEntity.badRequest().body(Map.of("message","Unable to process payment for this fine."));
        }
        return ResponseEntity.ok(Map.of(
            "success", true,
            "message", "Fine paid successfully.",
            "fineId", id,
            "status", "PAID",
            "paymentMethod", method,
            "upiReference", reference,
            "paymentReference", reference
        ));
    }

    // HOD receives leaves forwarded by faculty (pending HOD decision + already decided by HOD)
    @GetMapping("/api/admin/leaves")
    public ResponseEntity<?> getLeaves(HttpSession s){
        if(!isHod(s)) return forbidden();
        PortalJdbcRepository.cleanupExpiredApprovedLeaves(jdbcTemplate);
        return ResponseEntity.ok(jdbcTemplate.queryForList("SELECT lr.id,lr.student_id AS studentId,s.name AS studentName,s.register_no AS registerNo, " +
                "            DATE_FORMAT(lr.from_date,'%Y-%m-%d') AS from_date,DATE_FORMAT(lr.to_date,'%Y-%m-%d') AS to_date,lr.reason,lr.status,lr.faculty_status AS facultyStatus,lr.faculty_reason AS facultyReason,lr.hod_reason,DATE_FORMAT(lr.applied_at,'%Y-%m-%d') AS applied_at,lr.approved_at AS approvedAt " +
                "            FROM leave_requests lr JOIN students s ON s.id=lr.student_id " +
                "            WHERE lr.faculty_status='APPROVED' " +
                "            ORDER BY lr.applied_at DESC,lr.id DESC "));
    }

    @PutMapping("/api/admin/leaves/{id}/status")
    public ResponseEntity<?> updateLeave(@PathVariable Long id,@RequestBody Map<String,String> data,HttpSession s){
        if(!isHod(s)) return forbidden(); String status=data.getOrDefault("status","").trim().toUpperCase();
        if(!Set.of("APPROVED","REJECTED","PENDING","CANCELLED").contains(status)) return ResponseEntity.badRequest().body(Map.of("message","Invalid leave status."));
        String hodReason=data.getOrDefault("hodReason","").trim();
        if("REJECTED".equals(status) && hodReason.isBlank()) return ResponseEntity.badRequest().body(Map.of("message","Rejection reason is required."));
        if("REJECTED".equals(status)) {
            int n=jdbcTemplate.update("UPDATE leave_requests SET status=?, hod_reason=?, approved_at=NULL WHERE id=? AND faculty_status='APPROVED' AND status='FACULTY_APPROVED' ",status,hodReason,id);
            if(n==0)return ResponseEntity.notFound().build();
        } else if("APPROVED".equals(status)) {
            int n=jdbcTemplate.update("UPDATE leave_requests SET status=?, hod_reason=NULL, approved_at=CURRENT_TIMESTAMP WHERE id=? AND faculty_status='APPROVED' AND status='FACULTY_APPROVED' ",status,id);
            if(n==0)return ResponseEntity.notFound().build();
        } else {
            int n=jdbcTemplate.update("UPDATE leave_requests SET status=?, hod_reason=NULL, approved_at=NULL WHERE id=? AND faculty_status='APPROVED' AND status='FACULTY_APPROVED' ",status,id);
            if(n==0)return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(Map.of("success",true,"message","Leave request updated."));
    }

    @PostMapping(value="/api/admin/achievements",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadAchievement(@RequestParam Long studentId,@RequestParam String title,@RequestParam(required=false,defaultValue="") String description,
            @RequestParam("file") MultipartFile file,HttpSession s){
        if(!isHod(s)) return forbidden(); if(file==null||file.isEmpty())return ResponseEntity.badRequest().body(Map.of("message","Achievement file is required."));
        try{Map<String,Object>u=user(s);jdbcTemplate.update("INSERT INTO student_achievements(student_id,title,description,file_name,file_type,file_data,posted_by,posted_role) VALUES(?,?,?,?,?,?,?,?) ",
            studentId,title.trim(),description.trim(),file.getOriginalFilename(),file.getContentType(),file.getBytes(),String.valueOf(u.getOrDefault("name","HOD")),"HOD");
            jdbcTemplate.update("UPDATE students SET achievements=CONCAT(CASE WHEN achievements IS NULL OR achievements='' THEN '' ELSE CONCAT(achievements,'\n') END,?) WHERE id=?",title.trim(),studentId);
            return ResponseEntity.ok(Map.of("success",true,"message","Student achievement uploaded successfully."));
        }catch(Exception e){e.printStackTrace();return ResponseEntity.internalServerError().body(Map.of("message","Failed to upload achievement."));}
    }

    @GetMapping("/api/students/achievements")
    public ResponseEntity<?> getAchievements(HttpSession s){
        if(!loggedIn(s)) return unauthorized();
        if("STUDENT".equals(role(s))) {
            Long id = resolveStudentIdFromSession(s);
            if(id == null) return unauthorized();
            return ResponseEntity.ok(jdbcTemplate.queryForList("SELECT a.id,a.student_id AS studentId,a.title,a.description,a.file_name AS fileName,s.name AS studentName,s.register_no AS registerNo,s.department,a.posted_by AS postedBy,a.posted_role AS postedRole,a.posted_at AS postedAt FROM student_achievements a JOIN students s ON s.id=a.student_id WHERE a.student_id=? ORDER BY a.posted_at DESC,a.id DESC", id));
        }
        if(!isHod(s)) return forbidden();
        return ResponseEntity.ok(jdbcTemplate.queryForList("SELECT a.id,a.student_id AS studentId,a.title,a.description,a.file_name AS fileName,s.name AS studentName,s.register_no AS registerNo,s.department,a.posted_by AS postedBy,a.posted_role AS postedRole,a.posted_at AS postedAt FROM student_achievements a JOIN students s ON s.id=a.student_id ORDER BY a.posted_at DESC,a.id DESC"));
    }

    @GetMapping("/api/students/achievements/{id}/file")
    public ResponseEntity<byte[]> getAchievementFile(@PathVariable Long id,HttpSession s){
        if(!loggedIn(s)) return ResponseEntity.status(401).build();
        List<Map<String,Object>> r;
        if("STUDENT".equals(role(s))) {
            Long studentId = resolveStudentIdFromSession(s);
            if(studentId==null) return ResponseEntity.status(401).build();
            r=jdbcTemplate.queryForList("SELECT file_name,file_type,file_data FROM student_achievements WHERE id=? AND student_id=?",id,studentId);
        } else if(isHod(s)) {
            r=jdbcTemplate.queryForList("SELECT file_name,file_type,file_data FROM student_achievements WHERE id=?",id);
        } else return ResponseEntity.status(403).build();
        if(r.isEmpty()||r.get(0).get("file_data")==null) return ResponseEntity.notFound().build();
        Map<String,Object> x=r.get(0);
        return ResponseEntity.ok().header("Content-Type",String.valueOf(x.getOrDefault("file_type",MediaType.APPLICATION_OCTET_STREAM_VALUE))).header("Content-Disposition","inline; filename=\""+x.get("file_name")+"\"").body((byte[])x.get("file_data"));
    }

    @PostMapping(value="/api/admin/gallery",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadGallery(@RequestParam String title,@RequestParam(required=false,defaultValue="")String description,@RequestParam("file")MultipartFile file,HttpSession s){
        if(!isHod(s))return forbidden();if(file==null||file.isEmpty())return ResponseEntity.badRequest().body(Map.of("message","Gallery image is required."));String type=file.getContentType();if(type==null||!type.startsWith("image/"))return ResponseEntity.badRequest().body(Map.of("message","Only image files are allowed."));
        try{Map<String,Object>u=user(s);jdbcTemplate.update("INSERT INTO department_gallery(title,description,file_name,file_type,file_data,uploaded_by,uploaded_role) VALUES(?,?,?,?,?,?,?)",title.trim(),description.trim(),file.getOriginalFilename(),type,file.getBytes(),String.valueOf(u.getOrDefault("name","HOD")),"HOD");return ResponseEntity.ok(Map.of("success",true,"message","Photo uploaded successfully."));}catch(Exception e){return ResponseEntity.internalServerError().body(Map.of("message","Failed to upload gallery photo."));}
    }

    @GetMapping("/api/students/gallery")
    public ResponseEntity<?> getGallery(HttpSession s){if(!loggedIn(s))return unauthorized();return ResponseEntity.ok(jdbcTemplate.queryForList("SELECT id,title,description,file_name AS fileName,file_type AS fileType,uploaded_by AS uploadedBy,uploaded_role AS uploadedRole,uploaded_at AS uploadedAt FROM department_gallery ORDER BY uploaded_at DESC,id DESC"));}

    @GetMapping("/api/students/gallery/{id}")
    public ResponseEntity<byte[]> getGalleryFile(@PathVariable Long id,HttpSession s){if(!loggedIn(s))return ResponseEntity.status(401).build();List<Map<String,Object>>r=jdbcTemplate.queryForList("SELECT file_name,file_type,file_data FROM department_gallery WHERE id=?",id);if(r.isEmpty())return ResponseEntity.notFound().build();Map<String,Object>x=r.get(0);return ResponseEntity.ok().header("Content-Type",String.valueOf(x.getOrDefault("file_type",MediaType.APPLICATION_OCTET_STREAM_VALUE))).header("Content-Disposition","inline; filename=\""+x.get("file_name")+"\"").body((byte[])x.get("file_data"));}

    @PostMapping(value="/api/admin/study-materials", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadStudyMaterial(@RequestParam String title,
            @RequestParam(required=false,defaultValue="") String subject,
            @RequestParam(required=false,defaultValue="") String description,
            @RequestParam("file") MultipartFile file, HttpSession s){
        if(!isHod(s)) return forbidden();
        if(title.isBlank()) return ResponseEntity.badRequest().body(Map.of("message","Study material title is required."));
        if(file==null||file.isEmpty()) return ResponseEntity.badRequest().body(Map.of("message","Study material PDF is required."));
        if(!MediaType.APPLICATION_PDF_VALUE.equalsIgnoreCase(file.getContentType())) return ResponseEntity.badRequest().body(Map.of("message","Only PDF files are allowed."));
        try{
            Map<String,Object> u=user(s);
            jdbcTemplate.update("INSERT INTO study_materials(title,subject,description,file_name,file_type,file_data,posted_by,posted_role) VALUES(?,?,?,?,?,?,?,?)",
                title.trim(),subject.trim(),description.trim(),file.getOriginalFilename(),file.getContentType(),file.getBytes(),String.valueOf(u.getOrDefault("name","HOD")),"HOD");
            return ResponseEntity.ok(Map.of("success",true,"message","Study material uploaded successfully."));
        }catch(Exception e){e.printStackTrace();return ResponseEntity.internalServerError().body(Map.of("message","Failed to upload study material."));}
    }

    @GetMapping("/api/students/study-materials")
    public ResponseEntity<?> getStudyMaterials(HttpSession s){
        if(!loggedIn(s)) return unauthorized();
        return ResponseEntity.ok(jdbcTemplate.queryForList("SELECT id,title,subject,description,file_name AS fileName,file_type AS fileType,posted_by AS postedBy,posted_role AS postedRole,posted_at AS postedAt FROM study_materials ORDER BY posted_at DESC,id DESC"));
    }

    @GetMapping("/api/students/study-materials/{id}/file")
    public ResponseEntity<byte[]> getStudyMaterialFile(@PathVariable Long id,HttpSession s){
        if(!loggedIn(s)) return ResponseEntity.status(401).build();
        List<Map<String,Object>> r=jdbcTemplate.queryForList("SELECT file_name,file_type,file_data FROM study_materials WHERE id=?",id);
        if(r.isEmpty()||r.get(0).get("file_data")==null) return ResponseEntity.notFound().build();
        Map<String,Object> x=r.get(0);
        return ResponseEntity.ok().header("Content-Type",String.valueOf(x.getOrDefault("file_type",MediaType.APPLICATION_PDF_VALUE))).header("Content-Disposition","inline; filename=\""+x.get("file_name")+"\"").body((byte[])x.get("file_data"));
    }

    @PostConstruct
    public void createInternalMarksTable(){
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS internal_marks (" +
                "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                "student_id BIGINT NOT NULL," +
                "subject VARCHAR(150) NOT NULL," +
                "internal1 DECIMAL(6,2) NOT NULL DEFAULT 0," +
                "internal2 DECIMAL(6,2) NOT NULL DEFAULT 0," +
                "assignment DECIMAL(6,2) NOT NULL DEFAULT 0," +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                "UNIQUE KEY uq_internal_marks_student_subject (student_id, subject)," +
                "CONSTRAINT fk_internal_marks_student FOREIGN KEY (student_id) REFERENCES students(id) ON DELETE CASCADE" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
    }

    private BigDecimal marksValue(Object value, String field, int maximum){
        if(value==null || value.toString().isBlank()) throw new IllegalArgumentException(field + " is required.");
        BigDecimal number;
        try { number = new BigDecimal(value.toString().trim()); }
        catch(Exception ex){ throw new IllegalArgumentException(field + " must be a number."); }
        if(number.compareTo(BigDecimal.ZERO)<0 || number.compareTo(BigDecimal.valueOf(maximum))>0)
            throw new IllegalArgumentException(field + " must be between 0 and " + maximum + ".");
        return number;
    }

    @PostMapping("/api/admin/internal-marks")
    public ResponseEntity<?> saveInternalMarks(@RequestBody Map<String,Object> data, HttpSession session){
        if(!isHod(session)) return forbidden();
        try{
            Object studentValue=data.get("studentId");
            if(studentValue==null) return ResponseEntity.badRequest().body(Map.of("message","Please select a student."));
            Long studentId=Long.valueOf(studentValue.toString());
            String subject=String.valueOf(data.getOrDefault("subject","")).trim();
            if(subject.isBlank() || subject.length()>150) return ResponseEntity.badRequest().body(Map.of("message","Enter a valid subject name (maximum 150 characters)."));
            BigDecimal internal1=marksValue(data.get("internal1"),"Internal 1 marks",40);
            BigDecimal internal2=marksValue(data.get("internal2"),"Internal 2 marks",40);
            BigDecimal assignment=marksValue(data.get("assignment"),"Assignment marks",20);
            Integer exists=jdbcTemplate.queryForObject("SELECT COUNT(*) FROM students WHERE id=?",Integer.class,studentId);
            if(exists==null || exists==0) return ResponseEntity.badRequest().body(Map.of("message","Selected student was not found."));
            jdbcTemplate.update("INSERT INTO internal_marks(student_id,subject,internal1,internal2,assignment) VALUES(?,?,?,?,?) " +
                    "ON DUPLICATE KEY UPDATE internal1=VALUES(internal1),internal2=VALUES(internal2),assignment=VALUES(assignment),updated_at=CURRENT_TIMESTAMP",
                    studentId,subject,internal1,internal2,assignment);
            return ResponseEntity.ok(Map.of("success",true,"message","Internal marks saved successfully."));
        }catch(IllegalArgumentException ex){ return ResponseEntity.badRequest().body(Map.of("message",ex.getMessage())); }
        catch(Exception ex){ ex.printStackTrace(); return ResponseEntity.internalServerError().body(Map.of("message","Unable to save internal marks.")); }
    }

    @GetMapping("/api/admin/internal-marks/{studentId}")
    public ResponseEntity<?> getStudentMarksForHod(@PathVariable Long studentId, HttpSession session){
        if(!isHod(session)) return forbidden();
        return ResponseEntity.ok(jdbcTemplate.queryForList("SELECT id,subject,internal1,internal2,assignment,updated_at AS updatedAt FROM internal_marks WHERE student_id=? ORDER BY subject ASC",studentId));
    }

    @GetMapping("/api/admin/queries")
    public ResponseEntity<?> getAdminQueries(HttpSession session) {
        if (!isHod(session)) return forbidden();
        PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "SELECT q.id, q.student_id AS studentId, s.name AS studentName, s.register_no AS registerNo, " +
            "s.year, s.section, q.subject, q.title, q.description, q.status, q.current_stage AS currentStage, " +
            "q.faculty_name AS facultyName, q.faculty_reply AS facultyReply, q.hod_name AS hodName, q.hod_reply AS hodReply, " +
            "DATE_FORMAT(q.created_at, '%Y-%m-%d') AS createdAt, " +
            "DATE_FORMAT(q.updated_at, '%Y-%m-%d') AS updatedAt, " +
            "DATE_FORMAT(q.solved_at, '%Y-%m-%d') AS solvedAt " +
            "FROM student_queries q LEFT JOIN students s ON s.id = q.student_id " +
            "WHERE UPPER(q.current_stage) IN ('HOD', 'STUDENT') OR UPPER(q.status) = 'GOING' OR UPPER(q.status) = 'SOLVED' " +
            "ORDER BY CASE WHEN UPPER(q.current_stage) = 'HOD' AND UPPER(q.status) <> 'SOLVED' THEN 0 WHEN UPPER(q.status) = 'GOING' THEN 1 ELSE 2 END, q.id DESC"
        );
        return ResponseEntity.ok(rows);
    }

    @PutMapping("/api/admin/queries/{queryId}")
    public ResponseEntity<?> updateAdminQuery(@PathVariable Long queryId, @RequestBody Map<String, Object> body, HttpSession session) {
        if (!isHod(session)) return forbidden();
        PortalJdbcRepository.ensureStudentQueriesTable(jdbcTemplate);
        String action = String.valueOf(body.getOrDefault("action", "")).trim().toUpperCase();
        String reply = String.valueOf(body.getOrDefault("reply", "")).trim();
        Map<String, Object> u = user(session);
        String hodName = String.valueOf(u != null ? u.getOrDefault("name", "HOD") : "HOD");
        int updated;
        if ("GOING".equals(action)) {
            updated = jdbcTemplate.update(
                "UPDATE student_queries SET status = 'GOING', current_stage = 'HOD', hod_name = ?, " +
                "hod_reply = CASE WHEN ? = '' THEN hod_reply ELSE ? END WHERE id = ?",
                hodName, reply, reply, queryId
            );
        } else if ("SOLVED".equals(action)) {
            if (reply.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Please enter HOD response/solution before returning to Student."));
            }
            updated = jdbcTemplate.update(
                "UPDATE student_queries SET status = 'SOLVED', current_stage = 'STUDENT', hod_name = ?, " +
                "hod_reply = ?, solved_at = CURRENT_TIMESTAMP WHERE id = ?",
                hodName, reply, queryId
            );
        } else {
            return ResponseEntity.badRequest().body(Map.of("message", "Invalid action. Use GOING or SOLVED."));
        }
        if (updated == 0) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of("success", true, "message", "Query updated."));
    }

    @GetMapping("/api/admin/attendance")
    public ResponseEntity<?> getTodayAttendance(@RequestParam(required = false) String date, HttpSession session) {
        if (!isHod(session)) return forbidden();
        LocalDate targetDate;
        try {
            targetDate = (date == null || date.isBlank()) ? LocalDate.now() : LocalDate.parse(date.trim());
        } catch (Exception e) {
            targetDate = LocalDate.now();
        }
        List<Map<String, Object>> records = PortalJdbcRepository.getAttendanceRecordsForDate(jdbcTemplate, targetDate);
        long presentCount = records.stream().filter(r -> "PRESENT".equalsIgnoreCase(String.valueOf(r.get("status")))).count();
        long absentCount = records.stream().filter(r -> "ABSENT".equalsIgnoreCase(String.valueOf(r.get("status")))).count();
        long notMarkedCount = records.size() - presentCount - absentCount;
        return ResponseEntity.ok(Map.of(
            "date", targetDate.toString(),
            "totalStudents", records.size(),
            "presentCount", presentCount,
            "absentCount", absentCount,
            "notMarkedCount", notMarkedCount,
            "records", records
        ));
    }
}
