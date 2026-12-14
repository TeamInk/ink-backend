package net.ink.scheduler.todayexpression.maintain.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.ink.core.core.component.NumberRandomizer;
import net.ink.core.core.exception.InkException;
import net.ink.core.todayexpression.entity.TodayUsefulExpression;
import net.ink.core.todayexpression.entity.UsefulExpression;
import net.ink.core.todayexpression.repository.TodayUsefulExpressionRepository;
import net.ink.core.todayexpression.repository.UsefulExpressionRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static net.ink.core.core.message.ErrorMessage.EXPRESSION_REFRESH_FAIL;

@Slf4j
@Service
@RequiredArgsConstructor
public class TodayUsefulExpressionMaintainServiceImpl implements TodayUsefulExpressionMaintainService {
    private static final int MAXIMUM_USEFUL_EXPRESSION_COUNT = 2;
    private static final int MAX_TOLERATE = 1000;

    private final UsefulExpressionRepository usefulExpressionRepository;
    private final TodayUsefulExpressionRepository todayUsefulExpressionRepository;
    private final NumberRandomizer numberRandomizer;

    // 2개까지 유지
    public void maintain() {
        List<TodayUsefulExpression> todayUsefulExpressions = todayUsefulExpressionRepository.findAll();
        if (todayUsefulExpressions.size() == MAXIMUM_USEFUL_EXPRESSION_COUNT) {
            return;
        }

        if (todayUsefulExpressions.size() < MAXIMUM_USEFUL_EXPRESSION_COUNT) {
            int rest = MAXIMUM_USEFUL_EXPRESSION_COUNT - todayUsefulExpressions.size();
            long[] randomIds = getRandomIds(rest);
            log.info("오늘의 표현이 {}건이라 {}건 추가 : {}", todayUsefulExpressions.size(), rest, Arrays.toString(randomIds));
            for (long randomId : randomIds) {
                TodayUsefulExpression todayUsefulExpression = TodayUsefulExpression.builder()
                        .usefulExpression(UsefulExpression.builder()
                                .expId(randomId).build())
                        .build();
                todayUsefulExpressionRepository.save(todayUsefulExpression);
            }
        } else {
            log.info("오늘의 표현이 {}건이라 {}건으로 줄임", todayUsefulExpressions.size(), MAXIMUM_USEFUL_EXPRESSION_COUNT);
            // 2개를 넘는 행(인덱스 2 이상)을 지운다. 예전 조건(i > 2)은 3개일 때 아무것도 지우지 않았다
            for (int i = todayUsefulExpressions.size() - 1; i >= MAXIMUM_USEFUL_EXPRESSION_COUNT; i--) {
                todayUsefulExpressionRepository.delete(todayUsefulExpressions.get(i));
            }
        }
        todayUsefulExpressionRepository.flush();
    }

    private long[] getRandomIds(int count) { // TODO 중복 제거
        Set<Long> checked = new HashSet<>();
        long[] randomIds = new long[count];
        int retry = 0;
        int index = 0;
        while (retry < MAX_TOLERATE) {
            retry++;

            long randomId = getRandomId();
            if (checked.contains(randomId)) {
                continue;
            }

            checked.add(randomId);
            randomIds[index] = randomId;
            if (++index == count) {
                return randomIds;
            }
        }

        throw new InkException(EXPRESSION_REFRESH_FAIL);
    }

    private long getRandomId() {
        int highestId = getHighestId();
        for (int i = 0; i < MAX_TOLERATE; i++) {
            long randomId = numberRandomizer.getRandomInt(highestId);
            if (! usefulExpressionRepository.existsById(randomId)) {
                continue;
            }

            return randomId;
        }
        return highestId;
    }

    private int getHighestId() {
        return (int)(long)usefulExpressionRepository.findAll(PageRequest.of(0, 1,
                Sort.by(Sort.Direction.DESC, "expId")))
                .getContent().get(0).getExpId();
    }
}
