package net.ink.scheduler.batch.question;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.ink.core.core.exception.InkException;
import net.ink.core.member.entity.Member;
import net.ink.core.member.repository.MemberRepository;
import net.ink.core.question.repository.TodayQuestionRepository;
import net.ink.core.question.service.TodayQuestionSelectionService;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.SkipListener;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.JobBuilderFactory;
import org.springframework.batch.core.configuration.annotation.StepBuilderFactory;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.data.RepositoryItemReader;
import org.springframework.batch.item.data.RepositoryItemWriter;
import org.springframework.batch.item.data.builder.RepositoryItemReaderBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Sort;

import java.util.Map;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class TodayQuestionRefreshBatchJobConfig { // 00 am 실행
    /**
     * 한 회원이 실패하면 그 청크를 롤백하고 실패한 회원만 빼고 다시 처리한다.
     * 청크가 크면 다시 처리하는 양이 커지므로 1000 에서 100 으로 줄였다.
     */
    static final int CHUNK_SIZE = 100;
    private final JobBuilderFactory jobBuilderFactory;
    private final StepBuilderFactory stepBuilderFactory;
    private final TodayQuestionSelectionService todayQuestionSelectionService;
    private final MemberRepository memberRepository;
    private final TodayQuestionRepository todayQuestionRepository;

    @Bean
    public Job todayQuestionRefreshJob() {
        return jobBuilderFactory.get("todayQuestionRefreshJob")
                .start(todayQuestionRefreshStep())
                .build();
    }

    @Bean
    public Step todayQuestionRefreshStep() {
        return stepBuilderFactory.get("todayQuestionRefreshStep")
                .<Member, Member>chunk(CHUNK_SIZE)
                .reader(todayQuestionRefreshReader())
                .processor(todayQuestionRefreshProcessor())
                .writer(todayQuestionRefreshWriter())
                // 회원 한 명의 실패(질문 새로 고침 실패 등 InkException)로 작업 전체가 롤백되지 않도록 그 회원만 건너뛴다.
                // DB 연결 오류 같은 그 밖의 예외는 건너뛰지 않고 지금처럼 작업을 실패시킨다.
                .faultTolerant()
                .skip(InkException.class)
                .skipLimit(Integer.MAX_VALUE)
                .listener(todayQuestionRefreshSkipListener())
                .build();
    }

    @Bean
    public RepositoryItemReader<Member> todayQuestionRefreshReader() {
        return new RepositoryItemReaderBuilder<Member>()
                .name("todayQuestionRefreshReader")
                .repository(memberRepository)
                .methodName("findAll")
                .sorts(Map.of("memberId", Sort.Direction.ASC))
                .build();
    }

    @Bean
    public ItemProcessor<Member, Member> todayQuestionRefreshProcessor() {
        return member -> {
            // today_question 행이 없는 회원은 reselect 에서 예외가 나 청크 전체(=작업 전체)가 실패하므로 건너뛴다
            if (! todayQuestionRepository.existsById(member.getMemberId())) {
                log.warn("today_question 이 없는 회원이라 건너뜀, memberId : {}", member.getMemberId());
                return null;
            }
            todayQuestionSelectionService.reselectTodayQuestion(member);
            return member;
        };
    }

    @Bean
    public SkipListener<Member, Member> todayQuestionRefreshSkipListener() {
        return new SkipListener<>() {
            @Override
            public void onSkipInRead(Throwable t) {
                log.warn("오늘의 질문 갱신 중 회원 읽기에 실패해 건너뜀, 사유 : {}", t.toString());
            }

            @Override
            public void onSkipInProcess(Member member, Throwable t) {
                log.warn("오늘의 질문 갱신에 실패해 건너뜀, memberId : {}, 사유 : {}", member.getMemberId(), t.toString());
            }

            @Override
            public void onSkipInWrite(Member member, Throwable t) {
                log.warn("오늘의 질문 갱신 결과 저장에 실패해 건너뜀, memberId : {}, 사유 : {}", member.getMemberId(), t.toString());
            }
        };
    }

    @Bean
    public ItemWriter<Member> todayQuestionRefreshWriter() {
        RepositoryItemWriter<Member> writer = new RepositoryItemWriter<>();
        writer.setRepository(memberRepository);
        writer.setMethodName("save");
        return writer;
    }
}
