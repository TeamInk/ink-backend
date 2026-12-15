package net.ink.scheduler.core.config;

import net.ink.core.todayexpression.entity.TodayUsefulExpression;
import net.ink.core.todayexpression.entity.UsefulExpression;
import net.ink.core.todayexpression.repository.TodayUsefulExpressionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 스케줄러를 실제로 띄워(H2) 5초 주기 잡이 Quartz 를 거쳐 실행되는지 본다.
 */
@Sql("classpath:local-test-data.sql")
@SpringBootTest(properties = "ink.scheduler.auto-startup=true")
@DirtiesContext
class QuartzSchedulerIntegrationTest {
    @Autowired
    private Scheduler scheduler;

    @Autowired
    private TodayUsefulExpressionRepository todayUsefulExpressionRepository;

    @Test
    @DisplayName("스케줄러 하나에 잡 3개가 등록되고, 유지 잡이 오늘의 표현을 2건으로 맞춘다")
    void schedulerRunsMaintainJob() throws Exception {
        assertEquals(QuartzConfig.SCHEDULER_NAME, scheduler.getSchedulerName());
        assertTrue(scheduler.isStarted());
        Set<TriggerKey> triggerKeys = scheduler.getTriggerKeys(GroupMatcher.anyTriggerGroup());
        assertEquals(Set.of(
                TriggerKey.triggerKey("todayQuestionRefreshJob", "DEFAULT"),
                TriggerKey.triggerKey("todayExpressionRefreshJob", "DEFAULT"),
                TriggerKey.triggerKey("todayExpressionMaintainJob", "DEFAULT")), triggerKeys);

        // 3건으로 만들어 두면 유지 잡(5초 주기)이 2건으로 줄여야 한다
        todayUsefulExpressionRepository.saveAndFlush(TodayUsefulExpression.builder()
                .usefulExpression(UsefulExpression.builder().expId(3L).build())
                .build());
        assertEquals(3, todayUsefulExpressionRepository.count());

        long deadline = System.currentTimeMillis() + 20_000;
        while (todayUsefulExpressionRepository.count() != 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(500);
        }

        assertEquals(2, todayUsefulExpressionRepository.count());
        for (TriggerKey triggerKey : triggerKeys) {
            assertNotEquals(Trigger.TriggerState.ERROR, scheduler.getTriggerState(triggerKey), triggerKey.toString());
        }
    }
}
