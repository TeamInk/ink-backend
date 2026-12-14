package net.ink.scheduler.core.config;

import lombok.NonNull;
import org.quartz.spi.TriggerFiredBundle;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.scheduling.quartz.SpringBeanJobFactory;

/**
 * Quartz 잡 인스턴스를 Spring 빈 팩토리로 만든다.
 *
 * <p>잡 클래스는 {@code @RequiredArgsConstructor} + {@code final} 필드(생성자 주입)라 기본 생성자가 없다.
 * 예전 구현은 {@code super.createJobInstance()} 로 기본 생성자를 리플렉션 호출한 뒤 필드 주입을 해서
 * 잡이 만들어지지 않았다({@code NoSuchMethodException: ...<init>()}).
 * {@link AutowireCapableBeanFactory#createBean(Class)} 은 생성자 주입까지 해 준다.</p>
 *
 * <p>{@code super} 가 해 주던 JobDataMap 값의 프로퍼티 주입은 하지 않는다(지금 잡들은 쓰지 않음).</p>
 */
public class AutowiringSpringBeanJobFactory extends SpringBeanJobFactory implements ApplicationContextAware {
	private transient AutowireCapableBeanFactory beanFactory;

	@Override
	public void setApplicationContext(@NonNull ApplicationContext applicationContext) throws BeansException {
		beanFactory = applicationContext.getAutowireCapableBeanFactory();
	}

	@Override
	protected @NonNull Object createJobInstance(@NonNull TriggerFiredBundle bundle) {
		return beanFactory.createBean(bundle.getJobDetail().getJobClass());
	}
}
