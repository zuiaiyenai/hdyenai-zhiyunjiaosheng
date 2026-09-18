package com.a09.tts.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

@Configuration
@MapperScan("com.a09.tts.mapper")
public class MyBatisConfig {
}
