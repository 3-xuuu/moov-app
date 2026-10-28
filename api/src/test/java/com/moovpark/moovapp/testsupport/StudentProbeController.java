package com.moovpark.moovapp.testsupport;

import com.moovpark.moovapp.student.StudentDevices;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Endpoint giả của test đứng ở vị trí một API học bài: gọi cổng thiết bị rồi trả id học sinh. */
@RestController
@RequestMapping("/api/student/probe")
public class StudentProbeController {

    private final StudentDevices devices;

    StudentProbeController(StudentDevices devices) {
        this.devices = devices;
    }

    @GetMapping("/learn")
    Map<String, Object> learn(HttpServletRequest request) {
        return Map.of("studentId", devices.requireActive(request));
    }
}
