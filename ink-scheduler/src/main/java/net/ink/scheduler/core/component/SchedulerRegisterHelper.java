package net.ink.scheduler.core.component;

import org.quartz.Job;
import org.quartz.JobDetail;
import org.quartz.impl.triggers.SimpleTriggerImpl;
import org.springframework.scheduling.quartz.CronTriggerFactoryBean;
import org.springframework.scheduling.quartz.JobDetailFactoryBean;
import org.springframework.stereotype.Component;

import java.util.TimeZone;

/**
 * Quartz JobDetail / Trigger Bean 을 생성하는 Helper 클래스입니다.
 * 트리거는 {@link net.ink.scheduler.core.config.QuartzConfig} 의 스케줄러 하나에 모두 등록됩니다.
 */
@Component
public class SchedulerRegisterHelper {

    /**
     * 입력받은 jobClass에 대한 JobDetail 을 생성합니다.
     * @param jobClass JobDetail 을 생성할 Job 클래스
     * @return org.springframework.scheduling.quartz.JobDetailFactoryBean
     */
    public JobDetailFactoryBean createJobDetailFactoryBean(Class<? extends Job> jobClass) {
        JobDetailFactoryBean jobDetailFactoryBean = new JobDetailFactoryBean();
        jobDetailFactoryBean.setJobClass(jobClass);
        jobDetailFactoryBean.setDurability(true);
        return jobDetailFactoryBean;
    }

    /**
     * 입력받은 jobDetail에 대한 CronTriggerFactoryBean 을 생성합니다.
     *
     * @param jobDetail CronTriggerFactoryBean 을 생성할 JobDetail
     * @param cronExpression CronTriggerFactoryBean 의 cronExpression
     * @return org.springframework.scheduling.quartz.CronTriggerFactoryBean
     */
    public CronTriggerFactoryBean createCronTriggerFactoryBean(JobDetail jobDetail, String cronExpression) {
        CronTriggerFactoryBean factoryBean = new CronTriggerFactoryBean();
        factoryBean.setJobDetail(jobDetail);
        factoryBean.setCronExpression(cronExpression);
        // CronTrigger 에서 1 은 MISFIRE_INSTRUCTION_FIRE_ONCE_NOW (꺼져 있던 동안 놓친 실행을 기동 직후 한 번 실행)
        factoryBean.setMisfireInstruction(SimpleTriggerImpl.MISFIRE_INSTRUCTION_FIRE_NOW);
        factoryBean.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
        return factoryBean;
    }
}
