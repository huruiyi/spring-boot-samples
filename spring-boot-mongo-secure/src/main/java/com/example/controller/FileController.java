package com.example.controller;


import com.example.entity.File;
import com.example.exception.FileTypeNotAllowedException;
import com.example.service.FileService;
import com.example.utils.FileTypeValidator;
import com.example.utils.MongoUtils;
import org.bson.types.Binary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Optional;

/**
 * 【标准实现】文件上传/下载/预览的安全写法。
 * <p>
 * 与 spring-boot-mongo-insecure（XSS 演示靶场）的差异：
 * <ol>
 *   <li>落库前按文件头嗅探真实类型，白名单外直接拒绝，并用真实类型覆盖客户端声明值；</li>
 *   <li>只有 png/jpeg/gif 允许内联渲染，其余强制 attachment + application/octet-stream；</li>
 *   <li>响应加 X-Content-Type-Options: nosniff 与 CSP sandbox，阻断被当成页面执行的可能；</li>
 *   <li>文件名去路径分隔符与控制字符，并用 RFC 5987 编码，既防 CRLF 注入也解决中文乱码。</li>
 * </ol>
 * 另外不再声明 @CrossOrigin：同源的 Thymeleaf 页面用不到跨域，真要对外提供上传能力时应显式列出白名单来源。
 */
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
   * 分页查询文件
   */
  @GetMapping("files/{pageIndex}/{pageSize}")
  @ResponseBody
  public List<File> listFilesByPage(@PathVariable int pageIndex, @PathVariable int pageSize) {
    return fileService.listFilesByPage(pageIndex, pageSize);
  }

  /**
   * 下载文件(始终按附件下发)
   */
  @GetMapping("files/{id}")
  @ResponseBody
  public ResponseEntity<Object> serveFile(@PathVariable String id) {
    Optional<File> file = fileService.getFileById(id);
    if (!file.isPresent()) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).body("File was not fount");
    }
    return downloadResponse(file.get(), ContentDisposition.attachment());
  }

  /**
   * 在线显示文件;只有白名单内的图片允许内联渲染,其余强制下载
   */
  @GetMapping("/view/{id}")
  @ResponseBody
  public ResponseEntity<Object> serveFileOnline(@PathVariable String id) {
    Optional<File> file = fileService.getFileById(id);
    if (!file.isPresent()) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).body("File was not fount");
    }

    File stored = file.get();
    boolean inline = FileTypeValidator.isInlineSafe(stored.getContentType());
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION,
            buildDisposition(inline ? ContentDisposition.inline() : ContentDisposition.attachment(), stored.getName()))
        .header(HttpHeaders.CONTENT_TYPE, inline ? stored.getContentType() : FileTypeValidator.UNKNOWN_TYPE)
        .header(HttpHeaders.CONTENT_LENGTH, stored.getSize() + "")
        .header("X-Content-Type-Options", "nosniff")
        .header("Content-Security-Policy", "default-src 'none'; sandbox")
        .header("Connection", "close")
        .body(stored.getContent().getData());
  }

  private ResponseEntity<Object> downloadResponse(File stored, ContentDisposition.Builder disposition) {
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, buildDisposition(disposition, stored.getName()))
        .header(HttpHeaders.CONTENT_TYPE, FileTypeValidator.UNKNOWN_TYPE)
        .header(HttpHeaders.CONTENT_LENGTH, stored.getSize() + "")
        .header("X-Content-Type-Options", "nosniff")
        .header("Connection", "close")
        .body(stored.getContent().getData());
  }

  /** 用 RFC 5987 编码文件名,同时避免 CRLF 注入到响应头 */
  private String buildDisposition(ContentDisposition.Builder builder, String fileName) {
    return builder.filename(sanitizeFileName(fileName), StandardCharsets.UTF_8).build().toString();
  }

  /**
   * 上传
   */
  @PostMapping("/")
  public String handleFileUpload(@RequestParam("file") MultipartFile file, RedirectAttributes redirectAttributes) {
    try {
      fileService.saveFile(toEntity(file));
    } catch (FileTypeNotAllowedException ex) {
      redirectAttributes.addFlashAttribute("message", "Upload rejected: " + ex.getMessage());
      return "redirect:/";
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
    try {
      File returnFile = fileService.saveFile(toEntity(file));
      String path = "//" + serverAddress + ":" + serverPort + "/view/" + returnFile.getId();
      return ResponseEntity.status(HttpStatus.OK).body(path);
    } catch (FileTypeNotAllowedException ex) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST)
          .contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
          .body(ex.getMessage());
    } catch (IOException | NoSuchAlgorithmException ex) {
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ex.getMessage());
    }
  }

  /**
   * 落库前按文件头校验真实类型,并用真实类型覆盖客户端声明的 Content-Type
   */
  private File toEntity(MultipartFile upload) throws IOException, NoSuchAlgorithmException {
    byte[] bytes = upload.getBytes();
    String contentType = FileTypeValidator.requireAllowed(bytes);
    File entity = new File(sanitizeFileName(upload.getOriginalFilename()), contentType, bytes.length, new Binary(bytes));
    entity.setMd5(MongoUtils.getMD5(bytes));
    return entity;
  }

  /** 去掉路径分隔符与控制字符,防止路径穿越和响应头注入 */
  private static String sanitizeFileName(String originalFilename) {
    String name = originalFilename == null ? "" : originalFilename.replace('\\', '/');
    name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").trim();
    if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
      return "file";
    }
    return name.length() > 255 ? name.substring(name.length() - 255) : name;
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
