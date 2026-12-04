package bjmdviewer;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * The complete HTML page around the HTML produced by {@link MarkdownToHtml}.
 * The style sheet is read from {@code /css/style.css} in the jar, and inlined
 * in the page, so that the page is self-contained.
 */
final class HtmlTemplate {

  private HtmlTemplate() {
  }

  private static final String STYLE_RESOURCE = "/css/style.css";

  private static final String STYLE = loadStyle();

  private static String loadStyle() {
    try (InputStream in = HtmlTemplate.class.getResourceAsStream(STYLE_RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException(STYLE_RESOURCE + " is missing from the jar");
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot read " + STYLE_RESOURCE, e);
    }
  }

  static String page(String title, String body) {
    return "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"><title>"
        + MarkdownToHtml.escape(title) + "</title>\n<style>\n" + STYLE
        + "</style></head>\n<body>\n" + body + "</body></html>\n";
  }
}
