package com.pmgt.common.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 空集合 IN 兜底（崖山适配）：IN () → IN (NULL)，修 /api/dashboard 空库 500（YAS-04213）
        interceptor.addInnerInterceptor(new EmptyInFixInterceptor());
        PaginationInnerInterceptor page = new PaginationInnerInterceptor(DbType.ORACLE);
        page.setMaxLimit(200L);
        interceptor.addInnerInterceptor(page);
        return interceptor;
    }
}
