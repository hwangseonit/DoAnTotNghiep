package com.dcm.demo.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/** Đồng hồ nghiệp vụ theo giờ phòng khám; test thay bằng Clock.fixed. */
@Configuration
public class ClockConfig {
    public static final ZoneId CLINIC_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Bean
    public Clock clinicClock() {
        return Clock.system(CLINIC_ZONE);
    }
}
