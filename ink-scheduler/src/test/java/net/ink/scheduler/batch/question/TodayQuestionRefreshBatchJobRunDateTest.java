package net.ink.scheduler.batch.question;

import net.ink.core.question.repository.TodayQuestionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Sql("classpath:local-test-data.sql")
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TodayQuestionRefreshBatchJobRunDateTest {
    @Autowired
    private TodayQuestionRefreshBatchJob todayQuestionRefreshBatchJob;

    @Autowired
    private JobExplorer jobExplorer;

    @Autowired
    private TodayQuestionRepository todayQuestionRepository;

    @Test
    @DisplayName("날짜가 바뀌면 다시 실행되고, 같은 날 두 번째 실행은 건너뛴다 (예전에는 둘째 날부터 실행 안 됨)")
    void runsOncePerDay() {
        LocalDate day1 = LocalDate.of(2026, 12, 15);
        LocalDate day2 = day1.plusDays(1);

        todayQuestionRefreshBatchJob.execute(day1);
        todayQuestionRefreshBatchJob.execute(day1);
        todayQuestionRefreshBatchJob.execute(day2);

        List<JobInstance> instances = jobExplorer.getJobInstances("todayQuestionRefreshJob", 0, 10);
        assertEquals(2, instances.size());
        List<JobExecution> executions = instances.stream()
                .flatMap(instance -> jobExplorer.getJobExecutions(instance).stream())
                .collect(Collectors.toList());
        assertEquals(2, executions.size());
        executions.forEach(execution -> assertEquals(BatchStatus.COMPLETED, execution.getStatus()));
        // 회원 3명 모두 처리(today_question 이 있는 회원)
        executions.forEach(execution -> assertEquals(3,
                execution.getStepExecutions().iterator().next().getWriteCount()));
    }

    @Test
    @DisplayName("today_question 이 없는 회원은 건너뛰고 나머지는 처리한다")
    void skipsMemberWithoutTodayQuestion() {
        todayQuestionRepository.deleteById(2L);

        todayQuestionRefreshBatchJob.execute(LocalDate.of(2026, 12, 20));

        JobInstance instance = jobExplorer.getJobInstances("todayQuestionRefreshJob", 0, 1).get(0);
        JobExecution execution = jobExplorer.getJobExecutions(instance).get(0);
        assertEquals(BatchStatus.COMPLETED, execution.getStatus());
        assertEquals(2, execution.getStepExecutions().iterator().next().getWriteCount());
        assertEquals(1, execution.getStepExecutions().iterator().next().getFilterCount());
    }
}
