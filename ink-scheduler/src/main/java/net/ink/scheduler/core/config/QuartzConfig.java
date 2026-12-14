package net.ink.scheduler.core.config;

import lombok.extern.slf4j.Slf4j;
import org.quartz.Trigger;
import org.quartz.impl.jdbcjobstore.PostgreSQLDelegate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.PropertiesFactoryBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.jdbc.support.MetaDataAccessException;
import org.springframework.scheduling.quartz.SchedulerFactoryBean;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.DatabaseMetaData;
import java.util.List;
import java.util.Properties;

@Slf4j
@Configuration
public class QuartzConfig {
    static final String SCHEDULER_NAME = "InkScheduler";
    static final String DRIVER_DELEGATE_CLASS = "org.quartz.jobStore.driverDelegateClass";

    @Bean
    public Properties quartzProperties() throws IOException {
        PropertiesFactoryBean propertiesFactoryBean = new PropertiesFactoryBean();
        propertiesFactoryBean.setLocation(new ClassPathResource("/quartz.properties"));
        propertiesFactoryBean.afterPropertiesSet();
        return propertiesFactoryBean.getObject();
    }

    /**
     * 모든 잡 트리거를 스케줄러 하나에 등록한다.
     *
     * <p>예전에는 잡마다 스케줄러를 하나씩(스레드 10개, 1초마다 클러스터 체크인) 만들었다.
     * Supabase 풀러는 연결 수가 적어 스케줄러 하나로 합쳐 DB 사용을 줄인다.</p>
     */
    @Bean
    public SchedulerFactoryBean schedulerFactoryBean(DataSource dataSource,
                                                     PlatformTransactionManager transactionManager,
                                                     ApplicationContext applicationContext,
                                                     Properties quartzProperties,
                                                     List<Trigger> triggers,
                                                     @Value("${ink.scheduler.auto-startup:true}") boolean autoStartup) {
        AutowiringSpringBeanJobFactory jobFactory = new AutowiringSpringBeanJobFactory();
        jobFactory.setApplicationContext(applicationContext);

        Properties properties = new Properties();
        properties.putAll(quartzProperties);
        if (!properties.containsKey(DRIVER_DELEGATE_CLASS) && isPostgres(dataSource)) {
            // StdJDBCDelegate 는 Postgres 의 BYTEA 컬럼을 Blob 으로 읽으려다 실패한다
            properties.setProperty(DRIVER_DELEGATE_CLASS, PostgreSQLDelegate.class.getName());
        }
        log.info("Quartz driverDelegateClass : {}", properties.getProperty(DRIVER_DELEGATE_CLASS, "(기본값 StdJDBCDelegate)"));

        SchedulerFactoryBean schedulerFactoryBean = new SchedulerFactoryBean();
        schedulerFactoryBean.setSchedulerName(SCHEDULER_NAME);
        schedulerFactoryBean.setJobFactory(jobFactory);
        schedulerFactoryBean.setTransactionManager(transactionManager);
        schedulerFactoryBean.setDataSource(dataSource);
        schedulerFactoryBean.setOverwriteExistingJobs(true);
        // 테스트에서는 꺼 둔다(src/test/resources/config/application.properties). 켜 두면 5초 잡이 테스트 데이터를 바꾼다
        schedulerFactoryBean.setAutoStartup(autoStartup);
        schedulerFactoryBean.setWaitForJobsToCompleteOnShutdown(true);
        schedulerFactoryBean.setQuartzProperties(properties);
        schedulerFactoryBean.setTriggers(triggers.toArray(new Trigger[0]));
        return schedulerFactoryBean;
    }

    static boolean isPostgres(DataSource dataSource) {
        try {
            String productName = JdbcUtils.extractDatabaseMetaData(dataSource, DatabaseMetaData::getDatabaseProductName);
            return productName != null && productName.toLowerCase().contains("postgres");
        } catch (MetaDataAccessException e) {
            log.warn("DB 종류를 확인하지 못해 Quartz 기본 delegate 를 사용합니다", e);
            return false;
        }
    }
}
