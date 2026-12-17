package com.example.service;


import com.example.entity.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class UserServiceImpl {

  @Autowired
  private MongoTemplate mongoTemplate;

  public List<User> getUsers() {
    return mongoTemplate.findAll(User.class, "users");
  }

  /**
   * 按主键查询。注意两点：字段名是 _id（不是 id）；User.id 是 String，用 Integer 传参永远匹配不上。
   */
  public User getUser(String id) {
    Query query = Query.query(Criteria.where("_id").is(id));
    return mongoTemplate.findOne(query, User.class);
  }

  public void createUser(User user) {
    mongoTemplate.save(user, "users");
  }
}

