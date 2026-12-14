package net.ink.scheduler.core.config;

import net.ink.scheduler.question.TodayQuestionRefreshJob;
import net.ink.scheduler.todayexpression.maintain.job.TodayExpressionMaintainJob;
import net.ink.scheduler.todayexpression.refresh.job.TodayExpressionRefreshJob;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.spi.TriggerFiredBundle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

@SpringBootTest
@DirtiesContext
class AutowiringSpringBeanJobFactoryTest {
    @Autowired
    private ApplicationContext applicationContext;

    @ParameterizedTest
    @ValueSource(classes = {TodayQuestionRefreshJob.class, TodayExpressionRefreshJob.class, TodayExpressionMaintainJob.class})
    @DisplayName("생성자 주입을 쓰는 Quartz 잡을 만들 수 있다 (예전에는 NoSuchMethodException)")
    void createJobInstance(Class<? extends Job> jobClass) {
        AutowiringSpringBeanJobFactory jobFactory = new AutowiringSpringBeanJobFactory();
        jobFactory.setApplicationContext(applicationContext);
        TriggerFiredBundle bundle = mock(TriggerFiredBundle.class);
        given(bundle.getJobDetail()).willReturn(JobBuilder.newJob(jobClass).build());

        Object job = jobFactory.createJobInstance(bundle);

        assertInstanceOf(jobClass, job);
    }
}
