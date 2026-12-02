package com.bebopze.tdx.quant.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;


/**
 * 异步request  ->  获取当前线程的请求上下文
 *
 * @author: bebopze
 * @date: 2025/12/8
 */
@Configuration
@EnableAsync
public class AsyncConfig {


    @Bean(name = "taskExecutor")
    public Executor taskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(50);
        executor.setMaxPoolSize(75);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("task-");
        // 设置 TaskDecorator 以复制上下文
        executor.setTaskDecorator(new ContextCopyingTaskDecorator());
        executor.initialize();
        return executor;
    }


    /**
     * 行情刷新专用线程池：
     * - 固定 4 个并发任务（板块、个股/ETF、期权标的、期权）
     * - 有界队列，拒绝时由调用线程执行，避免任务静默丢失
     * - Spring 统一管理生命周期、优雅关闭、监控与上下文传递
     */
    @Bean(name = "klineExecutor")
    public ThreadPoolTaskExecutor klineExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(16);
        executor.setThreadNamePrefix("kline-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setTaskDecorator(new ContextCopyingTaskDecorator());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }


    static class ContextCopyingTaskDecorator implements TaskDecorator {


        @Override
        public Runnable decorate(Runnable runnable) {


            // 在装饰时（即提交任务时），尝试获取当前线程的请求上下文
            // 使用 currentRequestAttributes() 会失败，如果当前没有上下文
            // 改用 getRequestAttributes()，它在没有上下文时返回 null
            RequestAttributes context = RequestContextHolder.getRequestAttributes();


            return () -> {

                if (context != null) {
                    // 存在上下文时才设置它
                    try {
                        // 在新线程中设置获取到的请求上下文
                        RequestContextHolder.setRequestAttributes(context);
                        // 执行原任务
                        runnable.run();
                    } finally {
                        // 清理，防止内存泄漏
                        RequestContextHolder.resetRequestAttributes();
                    }

                } else {
                    // 如果没有上下文，则直接运行任务
                    runnable.run();
                }
            };
        }
    }


}