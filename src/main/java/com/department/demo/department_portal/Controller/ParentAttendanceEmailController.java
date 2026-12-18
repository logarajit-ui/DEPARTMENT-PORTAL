package com.department.demo.department_portal.Controller;

import com.department.demo.department_portal.Service.ParentAutoEmailService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/faculty/attendance")
public class ParentAttendanceEmailController {

    private final ParentAutoEmailService parentAutoEmailService;

    public ParentAttendanceEmailController(ParentAutoEmailService parentAutoEmailService) {
        this.parentAutoEmailService = parentAutoEmailService;
    }

    @PostMapping("/email")
    public ResponseEntity<Map<String, Object>> sendAutoAttendanceEmail(@RequestBody Map<String, Object> req) {
        String parentEmail = req.get("parentEmail") != null ? String.valueOf(req.get("parentEmail")).trim() : "";
        String studentName = req.get("studentName") != null ? String.valueOf(req.get("studentName")).trim() : "Student";
        String registerNo = req.get("registerNo") != null ? String.valueOf(req.get("registerNo")).trim() : "";
        String date = req.get("date") != null ? String.valueOf(req.get("date")).trim() : "";
        String status = req.get("status") != null ? String.valueOf(req.get("status")).trim() : "";
        String pctText = req.get("percentageText") != null ? String.valueOf(req.get("percentageText")).trim() : "N/A";

        String subject = req.get("subject") != null && !String.valueOf(req.get("subject")).isBlank()
                ? String.valueOf(req.get("subject")).trim()
                : "Attendance Alert: " + studentName + " (" + registerNo + ") is " + status + " on " + date;

        String body = req.get("message") != null && !String.valueOf(req.get("message")).isBlank()
                ? String.valueOf(req.get("message"))
                : "Hello Parent,\n\nAttendance Update for " + studentName + " (" + registerNo + "):\n"
                + "Date: " + date + "\nStatus: " + status + "\nMonthly Attendance: " + pctText;

        boolean sent = parentAutoEmailService.sendAttendanceAlert(parentEmail, subject, body);
        if (!sent) {
            return ResponseEntity.badRequest().body(Map.of(
                    "sent", false,
                    "message", "Failed to send email. Check parentEmail and spring.mail.* properties."
            ));
        }

        return ResponseEntity.ok(Map.of(
                "sent", true,
                "to", parentEmail,
                "message", "Automatic attendance email sent."
        ));
    }
}
