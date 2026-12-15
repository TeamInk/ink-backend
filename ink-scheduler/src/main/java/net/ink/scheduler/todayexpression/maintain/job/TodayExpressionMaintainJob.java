package net.ink.scheduler.todayexpression.maintain.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.ink.scheduler.todayexpression.maintain.service.TodayUsefulExpressionMaintainService;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.scheduling.quartz.QuartzJobBean;

@Slf4j
@RequiredArgsConstructor
public class TodayExpressionMaintainJob extends QuartzJobBean {
    private final TodayUsefulExpressionMaintainService todayUsefulExpressionMaintainService;

    @Override
    protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        log.debug("TodayExpressionMaintainJob executeInternal :: before");
        todayUsefulExpressionMaintainService.maintain();
        log.debug("TodayExpressionMaintainJob executeInternal :: after");
    }
}
