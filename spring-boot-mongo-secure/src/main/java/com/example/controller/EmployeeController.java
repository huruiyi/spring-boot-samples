package com.example.controller;

import com.example.entity.Employee;
import com.example.service.EmployeeService;
import com.fasterxml.jackson.core.JsonProcessingException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/**
 * 标准实现：
 * <ul>
 *   <li>写操作用 POST，不再用 GET 触发数据变更（GET 可能被预取、重放、缓存）；</li>
 *   <li>去掉类级 consumes，否则浏览器直接访问（不带 Content-Type: application/json）会被判 415；</li>
 *   <li>只保留 @Slf4j 提供的 log，不再额外声明 Logger 字段。</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping(value = "/api/", produces = APPLICATION_JSON_VALUE)
public class EmployeeController {

  private final EmployeeService service1;

  private final EmployeeService service2;

  public EmployeeController(
      @Qualifier("v1") EmployeeService service1,
      @Qualifier("v2") EmployeeService service2) {
    this.service1 = service1;
    this.service2 = service2;
  }

  /**
   * 演示 v1 实现：先清空再批量写入，返回全量。
   */
  @PostMapping("/v1/employee")
  public Iterable<Employee> employee1() throws JsonProcessingException {
    Iterable<Employee> employees = service1.findAll();
    service1.remove(employees);

    for (int i = 0; i < 10; i++) {
      service1.save(new Employee("V1-" + (UUID.randomUUID().toString().substring(1, 10) + "-" + i).replace("-", ""), 96, "胡大哥"));
    }
    return service1.findAll();
  }

  /**
   * 演示 v2 实现：仅追加写入，返回全量。
   */
  @PostMapping("/v2/employee")
  public Iterable<Employee> employee2() throws JsonProcessingException {
    for (int i = 0; i < 10; i++) {
      service2.save(new Employee("V2-" + (UUID.randomUUID().toString().substring(1, 10) + "-" + i).replace("-", ""), 96, "胡大哥"));
    }
    return service2.findAll();
  }
}
