package net.ink.core.reply.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

import net.ink.core.reply.entity.Reply;
import net.ink.core.reply.entity.ReplyReport;

public interface ReplyReportRepository extends JpaRepository<ReplyReport, Long> {
    List<ReplyReport> findByReply(Reply reply);
    int countByReply(Reply reply);

    /** 주어진 답변들 중 신고자가 "나에게 숨김"으로 신고한 답변 id 목록 */
    @Query("select rr.reply.replyId from ReplyReport rr " +
            "where rr.reporter.memberId = :reporterId and rr.hideToReporter = true and rr.reply.replyId in :replyIds")
    List<Long> findHiddenReplyIds(@Param("reporterId") Long reporterId, @Param("replyIds") Collection<Long> replyIds);
}