package com.example.utils;

import com.example.exception.FileTypeNotAllowedException;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按文件头(magic number)判定真实类型，不信任客户端声明的 Content-Type 与扩展名。
 * <p>
 * MDN: Validate the file type, don't trust the Content-Type header as it can be spoofed.
 */
public final class FileTypeValidator {

  /** 无法识别或不允许内联展示时统一下发的类型。 */
  public static final String UNKNOWN_TYPE = "application/octet-stream";

  private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
  private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
  private static final byte[] PDF_MAGIC = {'%', 'P', 'D', 'F', '-'};
  private static final byte[] GIF87A_MAGIC = {'G', 'I', 'F', '8', '7', 'a'};
  private static final byte[] GIF89A_MAGIC = {'G', 'I', 'F', '8', '9', 'a'};

  /** 白名单：只有这里列出的类型才允许落库，黑名单永远会漏。 */
  private static final Map<String, String> EXTENSION_BY_TYPE = new LinkedHashMap<>();

  static {
    EXTENSION_BY_TYPE.put("image/png", "png");
    EXTENSION_BY_TYPE.put("image/jpeg", "jpg");
    EXTENSION_BY_TYPE.put("image/gif", "gif");
    EXTENSION_BY_TYPE.put("application/pdf", "pdf");
    EXTENSION_BY_TYPE.put("text/plain", "txt");
  }

  /** 只有图片允许在浏览器中内联渲染，其余一律按附件下载。 */
  private static final List<String> INLINE_SAFE_TYPES = Arrays.asList("image/png", "image/jpeg", "image/gif");

  private FileTypeValidator() {
  }

  /**
   * 依据文件内容判定真实 MIME 类型；无法识别时返回 {@link #UNKNOWN_TYPE}。
   */
  public static String detect(byte[] data) {
    if (data == null || data.length == 0) {
      return UNKNOWN_TYPE;
    }
    if (startsWith(data, PNG_MAGIC)) {
      return "image/png";
    }
    if (startsWith(data, JPEG_MAGIC)) {
      return "image/jpeg";
    }
    if (startsWith(data, GIF87A_MAGIC) || startsWith(data, GIF89A_MAGIC)) {
      return "image/gif";
    }
    if (startsWith(data, PDF_MAGIC)) {
      return "application/pdf";
    }
    if (looksLikeHtml(data)) {
      return "text/html";
    }
    if (isPlainText(data)) {
      return "text/plain";
    }
    return UNKNOWN_TYPE;
  }

  /**
   * 判定真实类型并要求它在白名单内，否则抛出 {@link FileTypeNotAllowedException}。
   *
   * @return 嗅探出的真实类型，调用方应使用它覆盖客户端声明的 Content-Type
   */
  public static String requireAllowed(byte[] data) {
    String detected = detect(data);
    if (!EXTENSION_BY_TYPE.containsKey(detected)) {
      throw new FileTypeNotAllowedException("不允许的文件类型(按文件头识别为 " + detected + ")");
    }
    return detected;
  }

  /** 只有当类型确实是白名单内的图片时才允许 inline，避免 text/html 等被浏览器执行。 */
  public static boolean isInlineSafe(String contentType) {
    return contentType != null && INLINE_SAFE_TYPES.contains(contentType);
  }

  public static String extensionFor(String contentType) {
    return EXTENSION_BY_TYPE.getOrDefault(contentType, "bin");
  }

  private static boolean startsWith(byte[] data, byte[] magic) {
    if (data.length < magic.length) {
      return false;
    }
    for (int i = 0; i < magic.length; i++) {
      if (data[i] != magic[i]) {
        return false;
      }
    }
    return true;
  }

  private static boolean looksLikeHtml(byte[] data) {
    String head = asciiLower(data, 512).trim();
    if (head.startsWith("\uFEFF")) {
      head = head.substring(1).trim();
    }
    return head.startsWith("<!doctype html") || head.startsWith("<html") || head.startsWith("<head")
        || head.startsWith("<body") || head.startsWith("<script") || head.startsWith("<?xml")
        || head.startsWith("<svg") || head.startsWith("<iframe") || head.startsWith("<!--");
  }

  private static String asciiLower(byte[] data, int maxLength) {
    int limit = Math.min(data.length, maxLength);
    StringBuilder builder = new StringBuilder(limit);
    for (int i = 0; i < limit; i++) {
      int b = data[i] & 0xFF;
      builder.append(b < 0x80 ? (char) Character.toLowerCase(b) : '?');
    }
    return builder.toString();
  }

  private static boolean isPlainText(byte[] data) {
    int limit = Math.min(data.length, 8192);
    for (int i = 0; i < limit; i++) {
      int b = data[i] & 0xFF;
      if (b == '\t' || b == '\n' || b == '\r') {
        continue;
      }
      if (b < 0x20 || b == 0x7F) {
        return false;
      }
    }
    CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT);
    try {
      decoder.decode(ByteBuffer.wrap(data, 0, limit));
      return true;
    } catch (CharacterCodingException ex) {
      return false;
    }
  }
}
