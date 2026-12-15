package net.ink.core.question.service;

import net.ink.core.core.component.NumberRandomizer;
import net.ink.core.member.entity.Member;
import net.ink.core.question.entity.Question;
import net.ink.core.question.repository.QuestionRepository;
import net.ink.core.reply.service.ReplyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 실제 {@link NumberRandomizer} 로 오늘의 질문을 여러 회원에 대해 연달아 다시 고른다.
 * 2026-12-16 자정 배치에서 질문 64개(2의 거듭제곱), 회원 227명일 때
 * "질문 새로 고침에 실패하였습니다." 로 작업 전체가 실패한 상황을 본뜬다.
 */
class TodayQuestionSelectionServiceImplRandomTest {
    private static final int QUESTION_COUNT = 64;
    private static final long REPLIED_UNTIL = 32; // 1~32 번 질문은 이미 답변했다
    private static final int MEMBER_COUNT = 227;

    private QuestionService questionService;
    private ReplyService replyService;
    private TodayQuestionService todayQuestionService;
    private TodayQuestionSelectionServiceImpl todayQuestionSelectionService;

    @BeforeEach
    void setUp() {
        QuestionRepository questionRepository = mock(QuestionRepository.class);
        questionService = mock(QuestionService.class);
        replyService = mock(ReplyService.class);
        todayQuestionService = mock(TodayQuestionService.class);

        given(questionRepository.findAll(any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(question(QUESTION_COUNT))));
        given(questionService.existsById(anyLong())).willReturn(true);
        given(questionService.getQuestionById(anyLong()))
                .willAnswer(invocation -> question(invocation.getArgument(0)));
        given(replyService.isQuestionAlreadyReplied(anyLong(), anyLong()))
                .willAnswer(invocation -> (long) invocation.getArgument(0) <= REPLIED_UNTIL);
        given(todayQuestionService.getTodayQuestionByMemberId(anyLong())).willReturn(question(1L));

        todayQuestionSelectionService = new TodayQuestionSelectionServiceImpl(
                questionRepository, questionService, replyService, todayQuestionService, new NumberRandomizer());
    }

    @Test
    @DisplayName("질문 64개, 절반을 이미 답변한 회원 227명을 연달아 다시 골라도 실패하지 않고 답변하지 않은 질문을 고른다")
    void reselectsForManyMembersInQuickSuccession() {
        for (long memberId = 1; memberId <= MEMBER_COUNT; memberId++) {
            Member member = Member.builder().memberId(memberId).build();
            Question selected = assertDoesNotThrow(() -> todayQuestionSelectionService.reselectTodayQuestion(member));
            assertTrue(selected.getQuestionId() > REPLIED_UNTIL, "이미 답변한 질문을 골랐다 : " + selected.getQuestionId());
        }
    }

    @Test
    @DisplayName("답변하지 않은 질문이 하나만 남은 회원들도 그 질문을 고른다 (예전에는 같은 난수만 나와 재시도 한도를 넘겼다)")
    void reselectsTheOnlyUnrepliedQuestion() {
        long unrepliedId = QUESTION_COUNT;
        given(replyService.isQuestionAlreadyReplied(anyLong(), anyLong()))
                .willAnswer(invocation -> (long) invocation.getArgument(0) != unrepliedId);

        for (long memberId = 1; memberId <= MEMBER_COUNT; memberId++) {
            Member member = Member.builder().memberId(memberId).build();
            Question selected = assertDoesNotThrow(() -> todayQuestionSelectionService.reselectTodayQuestion(member));
            assertEquals(unrepliedId, selected.getQuestionId());
        }
    }

    private static Question question(long questionId) {
        return Question.builder().questionId(questionId).build();
    }
}
