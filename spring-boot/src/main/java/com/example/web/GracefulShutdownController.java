package com.example.web;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Graceful Shutdown 演示接口。
 * <p>
 * 用法见模块 {@code README.md} 中「Graceful Shutdown」章节。
 */
@Slf4j
@RestController
@RequestMapping("/graceful")
public class GracefulShutdownController {

  private static final DateTimeFormatter TIME_FORMATTER =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

  private static final int MIN_WAIT_SECONDS = 1;
  private static final int MAX_WAIT_SECONDS = 60;

  @Value("${server.shutdown:immediate}")
  private String shutdownMode;

  @Value("${spring.lifecycle.timeout-per-shutdown-phase:30s}")
  private String shutdownTimeout;

  @GetMapping("/config")
  public Map<String, Object> config() {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("server.shutdown", shutdownMode);
    body.put("spring.lifecycle.timeout-per-shutdown-phase", shutdownTimeout);
    body.put("webServer", "Undertow");
    body.put("hint", "先请求 /graceful/slow，再 POST /actuator/shutdown；约 1 秒后新请求在 Undertow 上会得到 503，进行中的慢请求应能完成。");
    return body;
  }

  @GetMapping("/ping")
  public Map<String, Object> ping() {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", "UP");
    body.put("time", TIME_FORMATTER.format(LocalDateTime.now()));
    body.put("thread", Thread.currentThread().getName());
    return body;
  }

  /**
   * 模拟耗时请求。优雅停机演示时，在该请求尚未返回时触发关闭，观察它能否正常完成。
   */
  @GetMapping("/slow")
  public Map<String, Object> slow(@RequestParam(defaultValue = "8") int seconds)
      throws InterruptedException {
    int waitSeconds = Math.min(Math.max(seconds, MIN_WAIT_SECONDS), MAX_WAIT_SECONDS);
    String requestId = UUID.randomUUID().toString().substring(0, 8);
    long startedAt = System.currentTimeMillis();

    log.info("[graceful-demo] 慢请求开始 id={} wait={}s thread={}",
        requestId, waitSeconds, Thread.currentThread().getName());
    TimeUnit.SECONDS.sleep(waitSeconds);
    long elapsedMs = System.currentTimeMillis() - startedAt;
    log.info("[graceful-demo] 慢请求完成 id={} elapsed={}ms", requestId, elapsedMs);

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("requestId", requestId);
    body.put("waitSeconds", waitSeconds);
    body.put("elapsedMs", elapsedMs);
    body.put("completed", true);
    body.put("finishedAt", TIME_FORMATTER.format(LocalDateTime.now()));
    return body;
  }

}
