package com.shop.inquiry.mapper;

import com.shop.inquiry.domain.GuestRows.*;
import com.shop.inquiry.domain.InquiryRows.Inquiry;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 신청인, 법정 요구, 비회원 문의의 인증번호. 휴대폰 해시는 키 교체 기간에 두 버전이라 목록으로 찾는다 */
@Mapper
public interface GuestInquiryMapper {

    // ---- 신청인
    int insertApplicant(Applicant a);
    Applicant findApplicant(@Param("inquiryId") long inquiryId);
    Applicant lockApplicant(@Param("inquiryId") long inquiryId);
    /** 문의 번호와 휴대폰이 둘 다 맞는 비회원 문의. 회원의 문의와 보관·파기한 문의는 없는 것과 같다 */
    Applicant findForLookup(@Param("inquiryNo") String inquiryNo, @Param("hashes") List<byte[]> hashes);
    Applicant findGuestByNo(@Param("inquiryNo") String inquiryNo);
    int saveLookup(@Param("inquiryId") long inquiryId, @Param("failureCnt") int failureCnt, @Param("lockedAt") LocalDateTime lockedAt);
    /** 같은 휴대폰의 비회원 문의를 모두 잠근다 */
    int lockLookupOfPhone(@Param("hashes") List<byte[]> hashes, @Param("now") LocalDateTime now);
    int countReceivedSince(@Param("hashes") List<byte[]> hashes, @Param("since") LocalDateTime since);
    List<Inquiry> findRecentOfPhone(@Param("hashes") List<byte[]> hashes, @Param("typeCd") String typeCd, @Param("since") LocalDateTime since);
    int saveRetention(@Param("inquiryId") long inquiryId, @Param("reasonCd") String reasonCd, @Param("baseDt") LocalDate baseDt, @Param("endDt") LocalDate endDt);
    int purgeApplicant(@Param("inquiryId") long inquiryId, @Param("now") LocalDateTime now);
    int deleteApplicant(@Param("inquiryId") long inquiryId);

    // ---- 법정 요구
    int insertLegal(LegalRequest r);
    LegalRequest findLegal(@Param("inquiryId") long inquiryId);
    LegalRequest lockLegal(@Param("inquiryId") long inquiryId);
    int saveLegal(LegalRequest r);
    int markNotified(@Param("inquiryId") long inquiryId, @Param("rowVer") int rowVer, @Param("at") LocalDateTime at);
    int archiveLegal(@Param("inquiryId") long inquiryId, @Param("text") String text);
    int deleteLegal(@Param("inquiryId") long inquiryId);

    // ---- 인증번호
    LocalDateTime findLastSentAt(@Param("hashes") List<byte[]> hashes);
    int countSentSince(@Param("hashes") List<byte[]> hashes, @Param("since") LocalDateTime since);
    int sumFailuresSince(@Param("hashes") List<byte[]> hashes, @Param("purposeCd") String purposeCd, @Param("since") LocalDateTime since);
    int invalidateOpen(@Param("purposeCd") String purposeCd, @Param("targetId") Long targetId, @Param("hashes") List<byte[]> hashes, @Param("now") LocalDateTime now, @Param("row") Write row);
    int insertCode(Code c);
    Code lockCode(@Param("id") long id);
    int verify(@Param("id") long id, @Param("now") LocalDateTime now, @Param("row") Write row);
    int recordFailure(@Param("id") long id, @Param("now") LocalDateTime now, @Param("row") Write row);
}
