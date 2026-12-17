package com.example.exception;

/**
 * 上传文件的真实类型不在白名单内。
 */
public class FileTypeNotAllowedException extends RuntimeException {

  public FileTypeNotAllowedException(String message) {
    super(message);
  }
}
