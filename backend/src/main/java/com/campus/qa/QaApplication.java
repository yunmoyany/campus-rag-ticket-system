package com.campus.qa;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 校园智能问答与工单协同系统 启动类
 *
 * @author 毕业设计
 */
@SpringBootApplication
@MapperScan("com.campus.qa.mapper")
@ConfigurationPropertiesScan("com.campus.qa.config")
@EnableAsync        // 文档解析与向量化异步执行
public class QaApplication {

    public static void main(String[] args) {
        SpringApplication.run(QaApplication.class, args);
        System.out.println("""
                ============================================================
                  校园智能问答与工单协同系统 启动成功
                  接口文档见 docs/核心接口.md
                  检索测试工具：POST /api/kb/search-test
                ============================================================
                """);
    }
}
