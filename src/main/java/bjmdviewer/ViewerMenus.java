package bjmdviewer;

import bluej.extensions2.BPackage;
import bluej.extensions2.MenuGenerator;
import bluej.extensions2.PackageNotFoundException;
import bluej.extensions2.ProjectNotOpenException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/**
 * The menu entries added to BlueJ.
 *
 * <p>As the guide requires, every call to a {@code get...MenuItem} method builds a
 * <em>new</em> {@link MenuItem} (JavaFX does not allow one item to be shared between
 * menus), and no reference to the returned items is kept.
 */
final class ViewerMenus extends MenuGenerator {

  /** Tools &gt; Markdown Preview… */
  @Override
  public MenuItem getToolsMenuItem(BPackage pkg) {
    MenuItem item = new MenuItem(Messages.get("menu.tools"));
    item.setOnAction(e -> chooseAndOpen(pkg));
    return item;
  }

  /** Right-click on the diagram background: a submenu listing the package's .md files. */
  @Override
  public MenuItem getPackageMenuItem(BPackage pkg) {
    Menu menu = new Menu(Messages.get("menu.package"));
    for (Path file : markdownFiles(pkg)) {
      MenuItem item = new MenuItem(file.getFileName().toString());
      item.setOnAction(e -> PreviewWindow.open(file));
      menu.getItems().add(item);
    }
    if (!menu.getItems().isEmpty()) {
      menu.getItems().add(new SeparatorMenuItem());
    }
    MenuItem other = new MenuItem(Messages.get("menu.otherFile"));
    other.setOnAction(e -> chooseAndOpen(pkg));
    menu.getItems().add(other);
    return menu;
  }

  /** The .md / .markdown files in the package directory, sorted by name. */
  private static List<Path> markdownFiles(BPackage pkg) {
    if (pkg == null) {
      return List.of();
    }
    try (Stream<Path> entries = Files.list(pkg.getDir().toPath())) {
      return entries
          .filter(Files::isRegularFile)
          .filter(PreviewWindow::isMarkdown)
          .sorted((a, b) -> a.getFileName().toString()
              .compareToIgnoreCase(b.getFileName().toString()))
          .toList();
    } catch (ProjectNotOpenException | PackageNotFoundException | IOException e) {
      return List.of();
    }
  }

  /** Opens a file chooser, starting in the package directory when there is one. */
  private static void chooseAndOpen(BPackage pkg) {
    FileChooser chooser = new FileChooser();
    chooser.setTitle(Messages.get("chooser.title"));
    chooser.getExtensionFilters().addAll(
        new FileChooser.ExtensionFilter(Messages.get("chooser.markdownFiles"), "*.md", "*.markdown"),
        new FileChooser.ExtensionFilter(Messages.get("chooser.allFiles"), "*.*"));
    Window owner = null;
    if (pkg != null) {
      try {
        chooser.setInitialDirectory(pkg.getDir());
        owner = pkg.getWindow();
      } catch (ProjectNotOpenException | PackageNotFoundException e) {
        // no open project: keep the default directory and owner window
      }
    }
    File file = chooser.showOpenDialog(owner);
    if (file != null) {
      PreviewWindow.open(file.toPath());
    }
  }
}
