package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Nước khoá được hiện và bán (V160). TEACHER như xuất bản khoá, trung tâm từ host. Không nằm trong bản xuất bản: đổi là có hiệu lực
 * ngay, và không đụng quyền học của học sinh đã có khoá.
 */
@RestController
@RequestMapping("/api/admin/courses/{courseId}/countries")
class CourseCountriesController {

    private final CenterAccess access;
    private final CourseCountriesService countries;

    CourseCountriesController(CenterAccess access, CourseCountriesService countries) {
        this.access = access;
        this.countries = countries;
    }

    @GetMapping
    CourseCountriesService.CourseCountriesView get(@PathVariable UUID courseId) {
        return countries.get(access.require(CenterRole.TEACHER).centerId(), courseId);
    }

    @PutMapping
    CourseCountriesService.CourseCountriesView put(@PathVariable UUID courseId, @Valid @RequestBody CourseSaleCountries request) {
        return countries.put(access.require(CenterRole.TEACHER), courseId, request);
    }
}
