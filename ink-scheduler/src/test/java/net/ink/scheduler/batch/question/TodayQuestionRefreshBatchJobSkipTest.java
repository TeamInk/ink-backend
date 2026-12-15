package net.ink.scheduler.batch.question;

import net.ink.core.core.exception.InkException;
import net.ink.core.member.entity.Member;
import net.ink.core.question.repository.TodayQuestionRepository;
import net.ink.core.question.service.TodayQuestionSelectionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;

import java.time.LocalDate;

import static net.ink.core.core.message.ErrorMessage.QUESTION_REFRESH_FAIL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.willThrow;

@Sql("classpath:local-test-data.sql")
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@ExtendWith(OutputCaptureExtension.class)
class TodayQuestionRefreshBatchJobSkipTest {
    private static final long FAILING_MEMBER_ID = 2L;

    @Autowired
    private TodayQuestionRefreshBatchJob todayQuestionRefreshBatchJob;

    @Autowired
    private JobExplorer jobExplorer;

    @Autowired
    private TodayQuestionRepository todayQuestionRepository;

    @SpyBean
    private TodayQuestionSelectionService todayQuestionSelectionService;

    @Test
    @DisplayName("한 회원의 오늘의 질문 갱신이 실패해도 그 회원만 건너뛰고 나머지 회원은 갱신한다 (예전에는 작업 전체가 롤백됐다)")
    void skipsFailingMemberAndRefreshesOthers(CapturedOutput output) {
        willThrow(new InkException(QUESTION_REFRESH_FAIL)).given(todayQuestionSelectionService)
                .reselectTodayQuestion(argThat((Member member) -> member.getMemberId() == FAILING_MEMBER_ID));

        todayQuestionRefreshBatchJob.execute(LocalDate.of(2026, 12, 16));

        JobInstance instance = jobExplorer.getJobInstances("todayQuestionRefreshJob", 0, 1).get(0);
        JobExecution execution = jobExplorer.getJobExecutions(instance).get(0);
        StepExecution step = execution.getStepExecutions().iterator().next();
        assertEquals(BatchStatus.COMPLETED, execution.getStatus());
        assertEquals(ExitStatus.COMPLETED.getExitCode(), execution.getExitStatus().getExitCode());
        assertEquals(3, step.getReadCount());
        assertEquals(2, step.getWriteCount());
        assertEquals(1, step.getProcessSkipCount());
        assertEquals(1, step.getSkipCount());

        // 실패한 회원은 그대로, 나머지 회원은 이미 답변한 질문에서 다른 질문으로 바뀌었다
        assertEquals(2L, todayQuestionQuestionId(FAILING_MEMBER_ID));
        assertNotEquals(1L, todayQuestionQuestionId(1L));
        assertNotEquals(3L, todayQuestionQuestionId(3L));

        assertTrue(output.getOut().contains("오늘의 질문 갱신에 실패해 건너뜀, memberId : " + FAILING_MEMBER_ID
                + ", 사유 : net.ink.core.core.exception.InkException: " + QUESTION_REFRESH_FAIL));
    }

    private long todayQuestionQuestionId(long memberId) {
        return todayQuestionRepository.findById(memberId).orElseThrow().getQuestion().getQuestionId();
    }
}
