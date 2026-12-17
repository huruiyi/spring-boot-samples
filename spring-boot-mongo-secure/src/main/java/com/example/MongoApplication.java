package com.example;

import com.example.entity.User;
import com.example.repository.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class MongoApplication implements CommandLineRunner {

  private final UserRepository userRepository;

  public MongoApplication(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  public static void main(String[] args) {
    SpringApplication.run(MongoApplication.class, args);
  }

  /**
   * 只在集合为空时灌入示例数据，避免每次启动都覆盖用户数据（幂等）。
   */
  @Override
  public void run(String... args) {
    if (userRepository.count() > 0) {
      return;
    }
    userRepository.save(new User("1", "Robert", "robert@gmail.com"));
    userRepository.save(new User("2", "Dan", "dan@gmail.com"));
  }

}
