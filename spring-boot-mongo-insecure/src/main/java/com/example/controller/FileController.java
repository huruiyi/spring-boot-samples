package com.example.controller;


import com.example.entity.File;
import com.example.service.FileService;
import com.example.utils.MongoUtils;
import org.bson.types.Binary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Optional;

/**
 * 【XSS 演示靶场】故意保留不安全实现。
 * <p>
 * 本类中的 4 处漏洞是"存储型 XSS"完整链路的教学素材，请勿照抄到生产代码，
 * 也不要把 spring-boot-mongo-insecure 暴露到任何可以被他人访问的地址（server.address 已限定 localhost）。
 * <p>
 * 安全实现对照见同仓库的 spring-boot-mongo-secure 模块；演示说明见 /xss 页面。
 * <pre>
 * 漏洞点 1  handleFileUpload()：直接信任客户端声明的 Content-Type
 * 漏洞点 2  serveFileOnline() ：把落库的 Content-Type 原样回显，且默认内联渲染
 * 漏洞点 3  serveFile()      ：手工拼接 Content-Disposition，可 CRLF 注入、中文乱码
 * 漏洞点 4  类级 @CrossOrigin(origins = "*")：任意站点可跨域调用上传/删除接口
 * </pre>
 */
@CrossOrigin(origins = "*", maxAge = 3600) // 漏洞点 4：允许所有域名访问
@Controller
public class FileController {

  @Autowired
  private FileService fileService;

  @Value("${server.address}")
  private String serverAddress;

  @Value("${server.port}")
  private String serverPort;

  @RequestMapping(value = "/")
  public String index(Model model) {
    // 展示最新二十条数据
    model.addAttribute("files", fileService.listFilesByPage(0, 20));
    return "index";
  }

  /**
   * XSS 演示说明页：漏洞成因、复现步骤、Payload 与防御对照
   */
  @GetMapping("/xss")
  public String xssDemo() {
    return "xss-demo";
  }

  /**
   * Payload G 演示：同一个文件名分别用 th:text / th:utext 渲染。
   * <p>
   * Windows 文件名不允许包含 &lt; &gt; "，所以这里用"反射"版本演示存储型的同一个 bug：
   * 真实应用里是把上传的文件名存进库、再在列表页/后台页用 utext 或前端 innerHTML 渲染。
   */
  @GetMapping("/xss/filename")
  public String xssFilename(@RequestParam(required = false) String name, Model model) {
    model.addAttribute("name", name == null ? "66-desktop-screen.png" : name);
    return "xss-filename";
  }

  /**
   * 分页查询文件
   */
  @GetMapping("files/{pageIndex}/{pageSize}")
  @ResponseBody
  public List<File> listFilesByPage(@PathVariable int pageIndex, @PathVariable int pageSize) {
    return fileService.listFilesByPage(pageIndex, pageSize);
  }

  /**
   * 获取文件片信息
   * <p>
   * 漏洞点 3：文件名用 UTF-8 取字节再按 ISO-8859-1 还原，中文会变乱码；
   * 同时文件名未过滤 \r\n，可向响应头注入额外 header。
   */
  @GetMapping("files/{id}")
  @ResponseBody
  public ResponseEntity<Object> serveFile(@PathVariable String id) throws UnsupportedEncodingException {
    Optional<File> file = fileService.getFileById(id);
    if (file.isPresent()) {
      return ResponseEntity.ok()
          .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; fileName=" + new String(file.get().getName().getBytes("utf-8"), "ISO-8859-1"))
          .header(HttpHeaders.CONTENT_TYPE, "application/octet-stream")
          .header(HttpHeaders.CONTENT_LENGTH, file.get().getSize() + "")
          .header("Connection", "close")
          .body(file.get().getContent().getData());
    } else {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).body("File was not fount");
    }

  }

  /**
   * 在线显示文件
   * <p>
   * 漏洞点 2：Content-Type 用的是上传时客户端自己声明的值，没有做任何校验；
   * Content-Disposition 缺少 attachment，浏览器按内联渲染。
   * 于是"上传一个 .html/.svg"就等于"在站点域下执行任意 JS"。
   */
  @GetMapping("/view/{id}")
  @ResponseBody
  public ResponseEntity<Object> serveFileOnline(@PathVariable String id) {

    Optional<File> file = fileService.getFileById(id);

    if (file.isPresent()) {
      return ResponseEntity.ok()
          .header(HttpHeaders.CONTENT_DISPOSITION, "fileName=\"" + file.get().getName() + "\"")
          .header(HttpHeaders.CONTENT_TYPE, file.get().getContentType()).header(HttpHeaders.CONTENT_LENGTH, file.get().getSize() + "")
          .header("Connection", "close")
          .body(file.get().getContent().getData());
    } else {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).body("File was not fount");
    }

  }

  /**
   * 上传
   * <p>
   * 漏洞点 1：contentType 直接取 file.getContentType()，完全信任客户端；
   * 另外 content 用 getBytes() 读、md5 用 getInputStream() 再读一次，流型 multipart 会读到空内容。
   */
  @PostMapping("/")
  public String handleFileUpload(@RequestParam("file") MultipartFile file, RedirectAttributes redirectAttributes) {
    try {
      File f = new File(file.getOriginalFilename(), file.getContentType(), file.getSize(), new Binary(file.getBytes()));
      f.setMd5(MongoUtils.getMD5(file.getInputStream()));
      fileService.saveFile(f);
    } catch (IOException | NoSuchAlgorithmException ex) {
      redirectAttributes.addFlashAttribute("message", "Your " + file.getOriginalFilename() + " is wrong!");
      return "redirect:/";
    }

    redirectAttributes.addFlashAttribute("message", "You successfully uploaded " + file.getOriginalFilename() + "!");
    return "redirect:/";
  }

  /**
   * 上传接口
   */
  @PostMapping("/upload")
  @ResponseBody
  public ResponseEntity<String> handleFileUpload(@RequestParam("file") MultipartFile file) {
    File returnFile = null;
    try {
      File f = new File(file.getOriginalFilename(), file.getContentType(), file.getSize(), new Binary(file.getBytes()));
      f.setMd5(MongoUtils.getMD5(file.getInputStream()));
      returnFile = fileService.saveFile(f);
      String path = "//" + serverAddress + ":" + serverPort + "/view/" + returnFile.getId();
      return ResponseEntity.status(HttpStatus.OK).body(path);

    } catch (IOException | NoSuchAlgorithmException ex) {
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ex.getMessage());
    }

  }

  /**
   * 删除文件
   *
   * @param id
   * @return
   */
  @DeleteMapping("/{id}")
  @ResponseBody
  public ResponseEntity<String> deleteFile(@PathVariable String id) {
    try {
      fileService.removeFile(id);
      return ResponseEntity.status(HttpStatus.OK).body("DELETE Success!");
    } catch (Exception e) {
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(e.getMessage());
    }
  }
}
