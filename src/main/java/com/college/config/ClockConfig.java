package com.college.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {

    /** השעון היחיד שלפיו הצעות נפתחות ונסגרות. בבדיקות מחליפים אותו כדי לבדוק רגע מדויק. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
