package com.example.controller;


import com.example.dao.ArticleDao;
import com.example.entity.Article;
import com.example.utils.MongoUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 标准实现：写操作一律用 POST，读操作用 GET，避免 GET 产生副作用。
 */
@RestController
@RequestMapping("/article")
public class ArticleController {

  @Autowired
  ArticleDao articleDao;

  @PostMapping("/add")
  public String add(@RequestParam String name) {
    try {
      Article demoEntity = new Article();
      demoEntity.setId(MongoUtils.getId());
      demoEntity.setTitle(name);
      demoEntity.setDescription(name);
      demoEntity.setUrl("www.baidu.com");
      demoEntity.setBy(name);
      articleDao.saveArticle(demoEntity);
    } catch (Exception ex) {
      return ex.getMessage();
    }
    return "success";
  }

  @GetMapping("/list")
  public List<Article> list() {
    return articleDao.list();
  }

  @GetMapping("/get")
  public Article get(@RequestParam String id) {
    return articleDao.findArticleById(id);
  }

}
