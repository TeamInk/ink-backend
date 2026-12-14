package net.ink.scheduler.question;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.ink.scheduler.batch.question.TodayQuestionRefreshBatchJob;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.scheduling.quartz.QuartzJobBean;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;

@RequiredArgsConstructor
@Slf4j
public class TodayQuestionRefreshJob extends QuartzJobBean {
    static final ZoneId ZONE_SEOUL = ZoneId.of("Asia/Seoul");

    private final TodayQuestionRefreshBatchJob todayQuestionRefreshBatchJob;

    @Override
    protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        LocalDate runDate = toRunDate(context.getScheduledFireTime());
        log.info("TodayQuestionRefreshJob executeInternal :: before, runDate : {}", runDate);
        todayQuestionRefreshBatchJob.execute(runDate);
        log.info("TodayQuestionRefreshJob executeInternal :: after, runDate : {}", runDate);
    }

    /** 예정 실행 시각의 서울 날짜 */
    static LocalDate toRunDate(Date scheduledFireTime) {
        Date base = scheduledFireTime != null ? scheduledFireTime : new Date();
        return base.toInstant().atZone(ZONE_SEOUL).toLocalDate();
    }
}
