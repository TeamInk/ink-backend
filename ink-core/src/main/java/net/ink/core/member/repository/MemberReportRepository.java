package net.ink.core.member.repository;

import net.ink.core.member.entity.Member;
import net.ink.core.member.entity.MemberReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface MemberReportRepository extends JpaRepository<MemberReport, Long> {
    // Add any custom queries if needed
    List<MemberReport> findByTarget(Member target);
    boolean existsByTargetAndReporterAndHideToReporter(Member target, Member reporter, Boolean hideToReporter);

    /** 신고자가 "나에게 숨김"으로 신고한 회원 id 목록 */
    @Query("select mr.target.memberId from MemberReport mr " +
            "where mr.reporter.memberId = :reporterId and mr.hideToReporter = true")
    List<Long> findHiddenTargetIds(@Param("reporterId") Long reporterId);
}