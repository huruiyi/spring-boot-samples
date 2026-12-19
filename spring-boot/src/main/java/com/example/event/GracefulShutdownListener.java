package com.example.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 在启动完成和上下文关闭时打印 Graceful Shutdown 相关配置，便于对照日志观察宽限期。
 */
@Slf4j
@Component
public class GracefulShutdownListener {

  @Value("${server.shutdown:immediate}")
  private String shutdownMode;

  @Value("${spring.lifecycle.timeout-per-shutdown-phase:30s}")
  private String shutdownTimeout;

  @EventListener(ApplicationReadyEvent.class)
  public void onReady() {
    log.info("[graceful-demo] 应用已就绪 server.shutdown={} timeout-per-shutdown-phase={}",
        shutdownMode, shutdownTimeout);
  }

  @EventListener(ContextClosedEvent.class)
  public void onClosed() {
    log.info("[graceful-demo] 收到 ContextClosedEvent，开始关闭应用上下文。"
            + "若 server.shutdown=graceful，Web 服务器会先进入宽限期：已接收请求继续处理，新请求不再受理。");
  }

}
