package net.ink.scheduler.question;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TodayQuestionRefreshJobTest {
    @Test
    void 실행_날짜는_서울_기준() {
        // 서울 00:00 = UTC 전날 15:00
        Date fireTime = Date.from(ZonedDateTime.parse("2026-12-16T00:00:00+09:00[Asia/Seoul]").toInstant());

        assertEquals(LocalDate.of(2026, 12, 16), TodayQuestionRefreshJob.toRunDate(fireTime));
    }
}
