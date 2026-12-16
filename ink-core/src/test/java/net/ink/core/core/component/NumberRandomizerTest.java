package net.ink.core.core.component;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NumberRandomizerTest {
    private final NumberRandomizer numberRandomizer = new NumberRandomizer();

    @Test
    @DisplayName("1 이상 maximum 이하의 값만 나오고, 1 과 maximum 도 나온다")
    void returnsValueBetweenOneAndMaximumInclusive() {
        int maximum = 64;
        Set<Integer> values = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            int value = numberRandomizer.getRandomInt(maximum);
            assertTrue(value >= 1 && value <= maximum, "범위를 벗어난 값 : " + value);
            values.add(value);
        }
        assertEquals(maximum, values.size());
    }

    @Test
    @DisplayName("maximum 이 1 이면 늘 1 이다")
    void returnsOneWhenMaximumIsOne() {
        for (int i = 0; i < 100; i++) {
            assertEquals(1, numberRandomizer.getRandomInt(1));
        }
    }

    @Test
    @DisplayName("짧은 시간에 연달아 불러도 값이 고르게 바뀐다 (예전에는 부를 때마다 현재 시각으로 시드를 다시 넣어 같은 값이 이어졌다)")
    void variesWhenCalledInQuickSuccession() {
        // 범위가 2의 거듭제곱(질문 64개)일 때 시드가 1ms 늘어도 nextInt 값이 거의 바뀌지 않아 같은 값이 수백 ms 이어졌다
        Set<Integer> values = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            values.add(numberRandomizer.getRandomInt(64));
        }
        assertTrue(values.size() >= 32, "1000번 중 서로 다른 값의 수 : " + values.size());
    }
}
