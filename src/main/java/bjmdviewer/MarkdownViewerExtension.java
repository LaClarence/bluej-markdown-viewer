package bjmdviewer;

import bluej.extensions2.BlueJ;
import bluej.extensions2.Extension;
import bluej.extensions2.ExternalFileLauncher;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import javafx.application.Platform;

/**
 * BlueJ 5+ extension that shows a rendered preview of Markdown files.
 *
 * <p>Entry points:
 * <ul>
 *   <li>double-clicking a .md file in the class diagram opens the preview and the
 *       extension's editor window, instead of BlueJ's text editor;</li>
 *   <li><b>Tools &gt; Markdown Preview…</b> lets the user pick a .md file;</li>
 *   <li>right-clicking the diagram background shows a <b>Markdown Preview</b> submenu
 *       listing the .md files of the current package.</li>
 * </ul>
 *
 * <p>The extensions API cannot add an entry to the right-click menu of a file that is not
 * a class.
 *
 * <p>This class is the {@code Main-Class} of the jar manifest, as required by the
 * "Writing BlueJ 5+ Extensions" guide.
 */
public class MarkdownViewerExtension extends Extension {

  /**
   * The project version from pom.xml: Maven writes it to the {@code Implementation-Version}
   * attribute of the jar manifest. Outside the jar (classes run from an IDE), there is no
   * manifest and the version is "dev".
   */
  static final String VERSION = version();

  private static String version() {
    String version = MarkdownViewerExtension.class.getPackage().getImplementationVersion();
    return version != null ? version : "dev";
  }

  /** Called before {@link #startup}: requires extensions API 3 (BlueJ 5) or later. */
  @Override
  public boolean isCompatible() {
    return getExtensionsAPIVersionMajor() >= 3;
  }

  /**
   * Chooses the language of the texts, registers the menus and the file launchers, then
   * returns immediately. The guide requires {@code addExternalFileLaunchers} to be called
   * here, in startup.
   */
  @Override
  public void startup(BlueJ bluej) {
    Messages.useBlueJLanguage(bluej.getBlueJPropertyString("bluej.language", null));
    bluej.setMenuGenerator(new ViewerMenus());
    ExternalFileLauncher.OpenExternalFileHandler handler = MarkdownViewerExtension::openFile;
    bluej.addExternalFileLaunchers(List.of(
        new ExternalFileLauncher(".md", handler),
        new ExternalFileLauncher(".markdown", handler)));
  }

  /** Called by BlueJ when a .md file is double-clicked: preview and editor windows. */
  private static void openFile(String path) {
    Path file = Path.of(path);
    if (Platform.isFxApplicationThread()) {
      PreviewWindow.openWithEditor(file);
    } else {
      Platform.runLater(() -> PreviewWindow.openWithEditor(file));
    }
  }

  /** Closes any preview window still open when BlueJ unloads the extension. */
  @Override
  public void terminate() {
    if (Platform.isFxApplicationThread()) {
      PreviewWindow.closeAll();
    } else {
      Platform.runLater(PreviewWindow::closeAll);
    }
  }

  /**
   * Name shown by BlueJ in Help &gt; Installed Extensions. The API documentation asks for
   * 5 to 10 characters.
   */
  @Override
  public String getName() {
    return "MD Viewer";
  }

  @Override
  public String getVersion() {
    return VERSION;
  }

  @Override
  public String getDescription() {
    return Messages.get("extension.description");
  }

  /** No web page for this prototype. */
  @Override
  public URL getURL() {
    return null;
  }
}
