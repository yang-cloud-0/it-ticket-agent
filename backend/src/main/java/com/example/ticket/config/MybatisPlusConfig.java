package com.example.ticket.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MybatisPlusConfig {
    /**
     * 分页拦截器：不配置的话 selectPage 不会报错，但会把全表都查出来、total 也是 0，
     * 这是 MyBatis-Plus 最常见的坑之一。
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor page = new PaginationInnerInterceptor(DbType.MYSQL);
        page.setMaxLimit(100L); // 单页最多 100 条，防止前端传 size=100000
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor()); // 让 @Version 生效
        interceptor.addInnerInterceptor(page);
        return interceptor;
    }
}
