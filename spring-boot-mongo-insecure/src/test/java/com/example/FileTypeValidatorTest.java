package com.example;

import com.example.exception.FileTypeNotAllowedException;
import com.example.utils.FileTypeValidator;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileTypeValidatorTest {

  private static final byte[] REAL_PNG = Base64.getDecoder().decode(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

  private static final byte[] HTML_PAYLOAD =
      "<html><body><script>alert(document.cookie)</script></body></html>".getBytes(StandardCharsets.UTF_8);

  @Test
  void treatsHtmlAsHtmlEvenWhenClientClaimsImageType() {
    assertThat(FileTypeValidator.detect(HTML_PAYLOAD)).isEqualTo("text/html");
    assertThatThrownBy(() -> FileTypeValidator.requireAllowed(HTML_PAYLOAD))
        .isInstanceOf(FileTypeNotAllowedException.class);
  }

  @Test
  void acceptsRealPngAndOnlyImagesMayBeInlined() {
    assertThat(FileTypeValidator.requireAllowed(REAL_PNG)).isEqualTo("image/png");
    assertThat(FileTypeValidator.isInlineSafe("image/png")).isTrue();
    assertThat(FileTypeValidator.isInlineSafe("text/html")).isFalse();
    assertThat(FileTypeValidator.isInlineSafe("text/plain")).isFalse();
    assertThat(FileTypeValidator.isInlineSafe(null)).isFalse();
  }

  @Test
  void rejectsSvgAndUnknownBinary() {
    assertThat(FileTypeValidator.detect("<svg onload=\"alert(1)\"/>".getBytes(StandardCharsets.UTF_8)))
        .isEqualTo("text/html");
    assertThatThrownBy(() -> FileTypeValidator.requireAllowed(new byte[]{0x00, 0x01, 0x02, 0x03}))
        .isInstanceOf(FileTypeNotAllowedException.class);
  }
}
