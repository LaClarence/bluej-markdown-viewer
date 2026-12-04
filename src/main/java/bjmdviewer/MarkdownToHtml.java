package bjmdviewer;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension;
import org.commonmark.ext.task.list.items.TaskListItemMarker;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.node.Image;
import org.commonmark.node.Link;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.AttributeProvider;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * Markdown to HTML conversion, done by
 * <a href="https://github.com/commonmark/commonmark-java">commonmark-java</a>
 * (CommonMark, plus the GitHub tables, strikethrough, task lists and autolinks).
 *
 * <p>On top of the library, this class:
 * <ul>
 *   <li>resolves relative links and images against the file's directory, so that the
 *       WebView can follow them;</li>
 *   <li>gives each heading an id (GitHub style), so that {@code #section} links work;</li>
 *   <li>marks task list items with the {@code task} class, for the style sheet;</li>
 *   <li>shows raw HTML as text instead of interpreting it.</li>
 * </ul>
 */
public final class MarkdownToHtml {

  private static final List<Extension> EXTENSIONS = List.of(
      TablesExtension.create(),
      StrikethroughExtension.create(),
      TaskListItemsExtension.create(),
      AutolinkExtension.create(),
      HeadingAnchorExtension.create());

  /** Parsers are immutable and thread-safe: one is enough. */
  private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();

  private static final Pattern URI_SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.\\-]*:.*", Pattern.DOTALL);

  private final HtmlRenderer renderer;

  /** @param base directory against which relative links are resolved (may be null) */
  public MarkdownToHtml(URI base) {
    renderer = HtmlRenderer.builder()
        .extensions(EXTENSIONS)
        .escapeHtml(true)
        .attributeProviderFactory(context -> new Attributes(base))
        .build();
  }

  /** Converts a Markdown document to an HTML fragment (the content of {@code <body>}). */
  public String convert(String markdown) {
    String text = markdown.startsWith("﻿") ? markdown.substring(1) : markdown;
    return renderer.render(PARSER.parse(text));
  }

  /** Command-line tool: {@code java -cp bluej-markdown-viewer.jar bjmdviewer.MarkdownToHtml f.md}. */
  public static void main(String[] args) throws IOException {
    if (args.length != 1) {
      System.err.println("usage: java -cp bluej-markdown-viewer.jar bjmdviewer.MarkdownToHtml file.md");
      System.exit(2);
    }
    Path file = Path.of(args[0]).toAbsolutePath().normalize();
    String body = new MarkdownToHtml(file.getParent().toUri())
        .convert(Files.readString(file, StandardCharsets.UTF_8));
    System.out.print(HtmlTemplate.page(file.getFileName().toString(), body));
  }

  /** Escapes text for HTML content and attribute values. */
  static String escape(String text) {
    StringBuilder out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '&' -> out.append("&amp;");
        case '<' -> out.append("&lt;");
        case '>' -> out.append("&gt;");
        case '"' -> out.append("&quot;");
        default -> out.append(c);
      }
    }
    return out.toString();
  }

  /** Attributes added to the rendered HTML: absolute links, and the {@code task} class. */
  private static final class Attributes implements AttributeProvider {

    private final URI base;

    Attributes(URI base) {
      this.base = base;
    }

    @Override
    public void setAttributes(Node node, String tagName, Map<String, String> attributes) {
      if (node instanceof Link) {
        attributes.computeIfPresent("href", (name, url) -> resolve(url));
      } else if (node instanceof Image) {
        attributes.computeIfPresent("src", (name, url) -> resolve(url));
      } else if (node instanceof ListItem && isTask((ListItem) node)) {
        attributes.put("class", "task");
      }
    }

    /** The marker is the first child of the item, or of its first paragraph. */
    private static boolean isTask(ListItem item) {
      Node first = item.getFirstChild();
      return first instanceof TaskListItemMarker
          || first != null && first.getFirstChild() instanceof TaskListItemMarker;
    }

    /** Relative URL to absolute {@code file:} URL; other URLs are left as they are. */
    private String resolve(String url) {
      if (base == null || url.isEmpty() || url.startsWith("#") || URI_SCHEME.matcher(url).matches()) {
        return url;
      }
      int hash = url.indexOf('#');
      String path = hash < 0 ? url : url.substring(0, hash);
      String fragment = hash < 0 ? null : url.substring(hash + 1);
      try {
        // a path that is already percent-encoded (a%20b.md) is decoded first, so that
        // it is not encoded twice; a raw path (a b.md) is used as it is
        String decoded;
        try {
          decoded = new URI(path).getPath();
        } catch (URISyntaxException e) {
          decoded = path;
        }
        return base.resolve(new URI(null, null, decoded, fragment)).toString();
      } catch (URISyntaxException | IllegalArgumentException e) {
        return url;
      }
    }
  }
}
