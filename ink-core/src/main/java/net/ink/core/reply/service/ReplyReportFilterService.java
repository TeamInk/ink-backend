package net.ink.core.reply.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import net.ink.core.member.entity.Member;
import net.ink.core.member.repository.MemberBlockRepository;
import net.ink.core.member.repository.MemberReportRepository;
import net.ink.core.reply.entity.Reply;
import net.ink.core.reply.entity.ReplyReport;
import net.ink.core.reply.repository.ReplyReportRepository;

@Service
@RequiredArgsConstructor
public class ReplyReportFilterService {
    private final ReplyReportRepository replyReportRepository;
    private final MemberReportRepository memberReportRepository;
    private final MemberBlockRepository memberBlockRepository;

    /**
     * 신고자에게 숨겨야 하는 답변(숨김 신고한 답변, 숨김 신고하거나 차단한 회원의 답변)을 목록에서 제외한다.
     * 답변마다 조회하는 {@link #isReplyHideByReporter} 와 결과는 같고, 목록 크기와 무관하게 쿼리 3번으로 끝난다.
     */
    @Transactional(readOnly = true)
    public List<Reply> filterVisibleToReporter(List<Reply> replies, Member reporter) {
        if (replies.isEmpty() || reporter == null || reporter.getMemberId() == null) {
            return replies;
        }

        Set<Long> hiddenAuthorIds = new HashSet<>(memberReportRepository.findHiddenTargetIds(reporter.getMemberId()));
        hiddenAuthorIds.addAll(memberBlockRepository.findBlockedTargetIds(reporter.getMemberId()));
        List<Long> replyIds = replies.stream().map(Reply::getReplyId).collect(Collectors.toList());
        Set<Long> hiddenReplyIds = new HashSet<>(replyReportRepository.findHiddenReplyIds(reporter.getMemberId(), replyIds));

        return replies.stream()
                .filter(reply -> !hiddenAuthorIds.contains(reply.getAuthor().getMemberId()))
                .filter(reply -> !hiddenReplyIds.contains(reply.getReplyId()))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public boolean isReplyHideByReporter(Reply reply, Member reporter) {
        if (memberReportRepository.existsByTargetAndReporterAndHideToReporter(reply.getAuthor(), reporter, true)) {
            return true;
        }

        if (memberBlockRepository.findByBlockerIdAndTargetId(reporter.getMemberId(), reply.getAuthor().getMemberId()).isPresent()) {
            return true;
        }

        List<ReplyReport> replyReports = replyReportRepository.findByReply(reply);
        for (ReplyReport replyReport : replyReports) {
            if (replyReport.getReporter().getMemberId().equals(reporter.getMemberId()) && replyReport.getHideToReporter()) {
                return true;
            }
        }

        return false;
    }
}
