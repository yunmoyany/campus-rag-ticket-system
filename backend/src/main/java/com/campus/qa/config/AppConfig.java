package com.campus.qa.config;
import com.campus.qa.auth.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.*;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
@Configuration
@RequiredArgsConstructor
public class AppConfig implements WebMvcConfigurer {
    private final AuthInterceptor authInterceptor;
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor).addPathPatterns("/api/**");
    }
    @Bean("docProcessExecutor") public Executor docProcessExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        // 队列容量按"批量导入"场景放大：默认 20 会让逐篇导入在几十份后就开始拒绝任务（队列已满 → FAILED）。
        executor.setCorePoolSize(2); executor.setMaxPoolSize(2); executor.setQueueCapacity(600);
        executor.setThreadNamePrefix("doc-process-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize(); return executor;
    }
    @Bean("chatExecutor") public Executor chatExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4); executor.setMaxPoolSize(8); executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("chat-"); executor.initialize(); return executor;
    }
}

