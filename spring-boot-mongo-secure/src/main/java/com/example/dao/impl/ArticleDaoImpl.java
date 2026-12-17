package com.example.dao.impl;


import com.example.dao.ArticleDao;
import com.example.entity.Article;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;

@Component
public class ArticleDaoImpl implements ArticleDao {

  /**
   * 注意：@Id 在 MongoDB 里落库的字段名是 _id，不是 id。
   * 用 Criteria.where("id") 查永远查不到、更新永远 0 行（且不会报错），是这套示例最容易踩的坑。
   */
  private static final String ID_FIELD = "_id";

  @Resource
  private MongoTemplate mongoTemplate;

  @Override
  public void saveArticle(Article demoEntity) {
    mongoTemplate.save(demoEntity);
  }

  @Override
  public void removeArticle(String id) {
    // remove(Object) 是把入参当实体删除，传 id 字符串是删不掉的，必须显式构造 Query
    mongoTemplate.remove(new Query(Criteria.where(ID_FIELD).is(id)), Article.class);
  }

  @Override
  public void updateArticle(Article demoEntity) {
    Query query = new Query(Criteria.where(ID_FIELD).is(demoEntity.getId()));

    Update update = new Update();
    update.set("title", demoEntity.getTitle());
    update.set("description", demoEntity.getDescription());
    update.set("by", demoEntity.getBy());
    update.set("url", demoEntity.getUrl());

    mongoTemplate.updateFirst(query, update, Article.class);
  }

  @Override
  public Article findArticleById(String id) {
    Query query = new Query(Criteria.where(ID_FIELD).is(id));
    return mongoTemplate.findOne(query, Article.class);
  }

  @Override
  public List<Article> list() {
    return mongoTemplate.findAll(Article.class);
  }
}
