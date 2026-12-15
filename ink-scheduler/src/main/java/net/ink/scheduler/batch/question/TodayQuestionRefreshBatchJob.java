package net.ink.scheduler.batch.question;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Component
@RequiredArgsConstructor
@Slf4j
public class TodayQuestionRefreshBatchJob {
    /** 하루에 한 번만 갱신되도록 실행 날짜(yyyy-MM-dd)를 식별 파라미터로 쓴다 */
    public static final String PARAM_RUN_DATE = "runDate";

    private final JobLauncher jobLauncher;
    private final Job todayQuestionRefreshJob;

    /**
     * 실행 날짜를 파라미터로 넣어 배치를 실행한다.
     *
     * <p>예전에는 빈 {@link JobParameters} 로 실행해 JobInstance 가 늘 같았다. 첫 실행이 COMPLETED 가 되면
     * 다음 날부터는 {@link JobInstanceAlreadyCompleteException} 으로 실행되지 않았다.
     * 같은 날 두 번 불리면(재기동 직후 misfire 보정 등) 두 번째는 같은 이유로 건너뛴다.
     * 실패(FAILED)한 날은 같은 날짜로 다시 실행할 수 있다.</p>
     */
    public void execute(LocalDate runDate) {
        JobParameters jobParameters = new JobParametersBuilder()
                .addString(PARAM_RUN_DATE, runDate.toString())
                .toJobParameters();
        try {
            JobExecution jobExecution = jobLauncher.run(todayQuestionRefreshJob, jobParameters);
            log.info("job : {} executed, runDate : {}, status : {}",
                    todayQuestionRefreshJob.getName(), runDate, jobExecution.getStatus());
            jobExecution.getStepExecutions().forEach(step -> {
                if (step.getSkipCount() > 0) {
                    log.warn("job : {} runDate : {} step : {} 에서 건너뛴 회원이 있음, read : {}, write : {}, filter : {}, skip : {}",
                            todayQuestionRefreshJob.getName(), runDate, step.getStepName(), step.getReadCount(),
                            step.getWriteCount(), step.getFilterCount(), step.getSkipCount());
                }
            });
        } catch (JobInstanceAlreadyCompleteException e) {
            log.info("job : {} already completed for runDate : {}, skipped", todayQuestionRefreshJob.getName(), runDate);
        } catch (Exception e) {
            log.error("error occurred while executing job : {}, runDate : {}", todayQuestionRefreshJob.getName(), runDate, e);
        }
    }
}
