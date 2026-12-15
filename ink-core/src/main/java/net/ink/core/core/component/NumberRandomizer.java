package net.ink.core.core.component;

import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

@Component
public class NumberRandomizer {
    /**
     *  무작위 양의 정수를 구한다.
     *
     *  <p>예전에는 부를 때마다 현재 시각(ms)으로 시드를 다시 넣었다. 그러면 범위가 2의 거듭제곱(예: 64)일 때
     *  같은 값이 수백 ms 동안 이어져, 다시 뽑기를 반복하는 오늘의 질문 새로 고침이 재시도 한도를 넘겼다.
     *  시드를 다시 넣지 않고 {@link ThreadLocalRandom} 을 쓴다.</p>
     *
     * @param maximum 나올 수 있는 최대 숫자
     * @return 1 이상 maximum 이하의 랜덤 숫자
     */
    public int getRandomInt(int maximum) {
        return ThreadLocalRandom.current().nextInt(maximum) + 1;
    }
}
