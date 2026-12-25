package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.inquiry.service.InquiryEvaluationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 상담 만족도의 달별 합계 (IM-1419 B). 상담원별 값도 고객별 값도 없어 열람 사유를 받지 않는다 */
@RestController
public class AdminInquirySatisfactionController {

    private final InquiryEvaluationService evaluations;

    public AdminInquirySatisfactionController(InquiryEvaluationService evaluations) {
        this.evaluations = evaluations;
    }

    @GetMapping("/api/admin/inquiry-satisfaction")
    @AdminPermission(menu = "CLM_INQUIRY", action = "READ")
    public List<InquiryEvaluationService.Month> monthly(@RequestParam(defaultValue = "6") int months) {
        return evaluations.monthly(months);
    }
}
