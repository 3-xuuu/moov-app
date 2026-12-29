package com.moovpark.moovapp.testsupport;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.support.TaskExecutorAdapter;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Trong test, {@code StreamingResponseBody} ghi ngay trên luồng của request. Ở luồng riêng thì nó ghi header cùng lúc với bộ lọc header của Spring Security ở luồng chính, mà
 * {@code MockHttpServletResponse} không chịu được hai luồng: thỉnh thoảng nổ {@code ConcurrentModificationException} ngay trong {@code mvc.perform} và chặn deploy.
 */
@Configuration
class InlineStreamingConfig implements WebMvcConfigurer {

    @Override
    public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
        configurer.setTaskExecutor(new TaskExecutorAdapter(new SyncTaskExecutor()));
    }
}
