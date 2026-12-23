package com.tourneymanager.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class SaTokenConfiguration implements WebMvcConfigurer {
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // Enables @SaCheckLogin / @SaCheckPermission and related annotation checks on API controllers.
        registry.addInterceptor(new SaInterceptor()).addPathPatterns("/api/**");
    }
}
