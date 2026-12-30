package net.ink.core.reply.service;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.junit.jupiter.api.Assertions.assertEquals;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Collections;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import net.ink.core.common.EntityCreator;
import net.ink.core.member.entity.Member;
import net.ink.core.member.repository.MemberBlockRepository;
import net.ink.core.member.repository.MemberReportRepository;
import net.ink.core.reply.entity.Reply;
import net.ink.core.reply.entity.ReplyReport;
import net.ink.core.reply.repository.ReplyReportRepository;

@ExtendWith(MockitoExtension.class)
class ReplyReportFilterServiceTest {

    @Mock
    private ReplyReportRepository replyReportRepository;

    @Mock
    private MemberReportRepository memberReportRepository;

    @Mock
    private MemberBlockRepository memberBlockRepository;

    @InjectMocks
    private ReplyReportFilterService replyReportFilterService;

    private final Reply reply = EntityCreator.createReplyEntity();
    private final Member reporter = EntityCreator.createMemberEntity();
    private final ReplyReport replyReport = EntityCreator.createReplyReportEntity();

    @Test
    @DisplayName("Should return true when reply is hidden by reporter")
    void shouldReturnTrueWhenReplyIsHiddenByReporter() {
        when(memberReportRepository.existsByTargetAndReporterAndHideToReporter(any(), any(), any())).thenReturn(false);
        when(replyReportRepository.findByReply(reply)).thenReturn(Collections.singletonList(replyReport));

        assertTrue(replyReportFilterService.isReplyHideByReporter(reply, reporter));
    }

    @Test
    @DisplayName("Should return false when reply is not hidden by reporter")
    void shouldReturnFalseWhenReplyIsNotHiddenByReporter() {
        replyReport.setHideToReporter(false);
        when(memberReportRepository.existsByTargetAndReporterAndHideToReporter(any(), any(), any())).thenReturn(false);
        when(replyReportRepository.findByReply(reply)).thenReturn(Collections.singletonList(replyReport));

        assertFalse(replyReportFilterService.isReplyHideByReporter(reply, reporter));
    }

    @Test
    @DisplayName("Should return true when author was reported for reply")
    void shouldReturnTrueWhenAuthorWasReportedForReply() {
        replyReport.setHideToReporter(false);
        when(memberReportRepository.existsByTargetAndReporterAndHideToReporter(any(), any(), any())).thenReturn(true);

        assertTrue(replyReportFilterService.isReplyHideByReporter(reply, reporter));
    }

    @Test
    @DisplayName("Should return false when no reports found for reply")
    void shouldReturnFalseWhenNoReportsFoundForReply() {
        when(memberReportRepository.existsByTargetAndReporterAndHideToReporter(any(), any(), any())).thenReturn(false);
        when(replyReportRepository.findByReply(reply)).thenReturn(Collections.emptyList());

        assertFalse(replyReportFilterService.isReplyHideByReporter(reply, reporter));
    }

    @Test
    @DisplayName("목록 필터: 신고로 숨긴 답변만 제외한다")
    void shouldFilterOutRepliesHiddenByReplyReport() {
        Reply hidden = Reply.builder().replyId(10L).author(Member.builder().memberId(100L).build()).build();
        Reply shown = Reply.builder().replyId(11L).author(Member.builder().memberId(101L).build()).build();
        when(memberReportRepository.findHiddenTargetIds(reporter.getMemberId())).thenReturn(Collections.emptyList());
        when(replyReportRepository.findHiddenReplyIds(reporter.getMemberId(), Arrays.asList(10L, 11L)))
                .thenReturn(Collections.singletonList(10L));

        assertEquals(Collections.singletonList(shown),
                replyReportFilterService.filterVisibleToReporter(Arrays.asList(hidden, shown), reporter));
    }

    @Test
    @DisplayName("목록 필터: 신고로 숨긴 회원의 답변을 제외한다")
    void shouldFilterOutRepliesOfHiddenAuthor() {
        Reply hidden = Reply.builder().replyId(10L).author(Member.builder().memberId(100L).build()).build();
        Reply shown = Reply.builder().replyId(11L).author(Member.builder().memberId(101L).build()).build();
        when(memberReportRepository.findHiddenTargetIds(reporter.getMemberId())).thenReturn(Collections.singletonList(100L));
        when(replyReportRepository.findHiddenReplyIds(any(), any())).thenReturn(Collections.emptyList());

        assertEquals(Collections.singletonList(shown),
                replyReportFilterService.filterVisibleToReporter(Arrays.asList(hidden, shown), reporter));
    }

    @Test
    @DisplayName("목록 필터: 차단한 회원의 답변을 제외한다")
    void shouldFilterOutRepliesOfBlockedAuthor() {
        Reply hidden = Reply.builder().replyId(10L).author(Member.builder().memberId(100L).build()).build();
        Reply shown = Reply.builder().replyId(11L).author(Member.builder().memberId(101L).build()).build();
        when(memberReportRepository.findHiddenTargetIds(reporter.getMemberId())).thenReturn(Collections.emptyList());
        when(memberBlockRepository.findBlockedTargetIds(reporter.getMemberId())).thenReturn(Collections.singletonList(100L));
        when(replyReportRepository.findHiddenReplyIds(any(), any())).thenReturn(Collections.emptyList());

        assertEquals(Collections.singletonList(shown),
                replyReportFilterService.filterVisibleToReporter(Arrays.asList(hidden, shown), reporter));
    }

    @Test
    @DisplayName("목록 필터: 빈 목록은 조회 없이 그대로 반환한다")
    void shouldReturnEmptyListWithoutQuery() {
        assertTrue(replyReportFilterService.filterVisibleToReporter(Collections.emptyList(), reporter).isEmpty());
        verifyNoInteractions(memberReportRepository, replyReportRepository);
    }
}
