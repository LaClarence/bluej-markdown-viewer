package bjmdviewer;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.text.Font;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;

/**
 * A window that shows a Markdown file rendered as HTML in a {@link WebView}.
 *
 * <ul>
 *   <li>a link to another .md file opens it in the same window (Back button);</li>
 *   <li>other links open in the system browser or the associated application;</li>
 *   <li>the file is read again as soon as it changes on disk (checked every second);</li>
 *   <li>the Edit button opens the Markdown text in a separate editor window; the preview
 *       follows the text as it is typed, before it is saved.</li>
 * </ul>
 *
 * <p>Everything runs on the JavaFX thread, as the BlueJ guide requires for user interface
 * objects. JavaScript is disabled in the page.
 */
final class PreviewWindow {

  private static final List<PreviewWindow> OPEN_WINDOWS = new ArrayList<>();

  // Shortcuts: Cmd on macOS, Ctrl elsewhere; getDisplayText() shows them in the system's style
  private static final KeyCombination RELOAD_KEY =
      new KeyCodeCombination(KeyCode.R, KeyCombination.SHORTCUT_DOWN);
  private static final KeyCombination EDIT_KEY =
      new KeyCodeCombination(KeyCode.E, KeyCombination.SHORTCUT_DOWN);
  private static final KeyCombination SAVE_KEY =
      new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN);
  private static final KeyCombination CLOSE_KEY =
      new KeyCodeCombination(KeyCode.W, KeyCombination.SHORTCUT_DOWN);

  private final Stage stage = new Stage();
  private final WebView view = new WebView();
  /** Separate window with the Markdown text, shown by the Edit button. */
  private final Stage editorStage = new Stage();
  private final TextArea editor = new TextArea();
  /** Renders the editor text once typing pauses, instead of after every key. */
  private final PauseTransition livePreview = new PauseTransition(Duration.millis(300));
  private final Label pathLabel = new Label();
  private final Button backButton = new Button(Messages.get("preview.back"));
  private final Button reloadButton = new Button(Messages.get("preview.reload"));
  private final ToggleButton editButton = new ToggleButton(Messages.get("preview.edit"));
  private final Button saveButton = new Button(Messages.get("editor.save"));
  private final Deque<Path> history = new ArrayDeque<>();
  private final Timeline watcher;
  private Path file;
  private FileTime lastModified;

  /** Encoding of the file as read: written back with the same one. */
  private Charset charset = StandardCharsets.UTF_8;
  /** Windows line endings in the file: the text area uses \n, restored when saving. */
  private boolean crlf;
  /** Text of the editor as last loaded or saved, to detect unsaved changes. */
  private String savedText = "";
  /** File shown by the last rendering: rendering it again keeps the scroll position. */
  private Path renderedFile;
  /** Vertical scroll position to restore once the page is loaded. */
  private double pendingScroll;
  /** The editor window is placed next to the preview the first time only. */
  private boolean editorPlaced;

  /** Opens a preview, or brings to front the window already showing this file. */
  static void open(Path file) {
    find(file).stage.toFront();
  }

  /** Opens the preview and the editor window of the file (double-click in BlueJ). */
  static void openWithEditor(Path file) {
    PreviewWindow window = find(file);
    if (window.isEditing()) {
      window.editorStage.toFront();
    } else {
      window.editButton.setSelected(true);
      window.openEditor();
    }
  }

  /** The window showing this file, shown again; a new one if there is none. */
  private static PreviewWindow find(Path file) {
    Path normalized = file.toAbsolutePath().normalize();
    for (PreviewWindow window : OPEN_WINDOWS) {
      if (window.file.equals(normalized)) {
        window.refresh();
        window.stage.show();
        return window;
      }
    }
    PreviewWindow window = new PreviewWindow(normalized);
    window.stage.show();
    return window;
  }

  /** Called when BlueJ unloads the extension: unsaved changes are saved, not lost. */
  static void closeAll() {
    for (PreviewWindow window : new ArrayList<>(OPEN_WINDOWS)) {
      if (window.isModified()) {
        try {
          window.write();
        } catch (IOException e) {
          // nothing more can be done while BlueJ is unloading the extension
        }
      }
      window.editorStage.close();
      window.stage.close();
    }
  }

  static boolean isMarkdown(Path file) {
    String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
    return name.endsWith(".md") || name.endsWith(".markdown");
  }

  private PreviewWindow(Path file) {
    this.file = file;

    WebEngine engine = view.getEngine();
    engine.setJavaScriptEnabled(false);
    engine.locationProperty().addListener((obs, oldLocation, newLocation) -> onNavigate(newLocation));
    engine.getLoadWorker().stateProperty().addListener((obs, oldState, state) -> {
      if (state == Worker.State.SUCCEEDED && pendingScroll > 0) {
        engine.executeScript("window.scrollTo(0, " + pendingScroll + ")");
      }
    });

    // colours and size in /css/editor.css; the font family depends on the system
    editor.getStyleClass().add("markdown-editor");
    editor.setStyle("-fx-font-family: '" + monospacedFamily() + "';");
    editor.setWrapText(true);
    editor.textProperty().addListener((obs, oldText, newText) -> {
      updateControls();
      if (isEditing()) {
        livePreview.playFromStart();
      }
    });
    livePreview.setOnFinished(e -> refresh());

    reloadButton.setOnAction(e -> refresh());
    backButton.setOnAction(e -> goBack());
    editButton.setOnAction(e -> {
      if (editButton.isSelected()) {
        openEditor();
      } else {
        closeEditor();
      }
    });
    editButton.setTooltip(
        new Tooltip(Messages.get("preview.edit.tooltip", EDIT_KEY.getDisplayText())));
    saveButton.setOnAction(e -> save());
    buildEditorWindow();

    BorderPane root = new BorderPane(view);
    root.setTop(new ToolBar(backButton, reloadButton, editButton, new Separator(), pathLabel));

    Scene scene = new Scene(root, 900, 700);
    scene.getAccelerators().put(RELOAD_KEY, this::refresh);
    scene.getAccelerators().put(new KeyCodeCombination(KeyCode.F5), this::refresh);
    scene.getAccelerators().put(EDIT_KEY, editButton::fire);
    scene.getAccelerators().put(SAVE_KEY, () -> {
      if (isModified()) {
        save();
      }
    });
    scene.getAccelerators().put(CLOSE_KEY, () -> {
      if (canClose()) {
        stage.close();
      }
    });
    stage.setScene(scene);
    stage.setOnCloseRequest(e -> {
      if (!canClose()) {
        e.consume();
      }
    });

    watcher = new Timeline(new KeyFrame(Duration.seconds(1), e -> checkForChanges()));
    watcher.setCycleCount(Animation.INDEFINITE);
    stage.setOnShown(e -> watcher.play());
    stage.setOnHidden(e -> {
      watcher.stop();
      livePreview.stop();
      editorStage.hide();
      OPEN_WINDOWS.remove(this);
    });

    OPEN_WINDOWS.add(this);
    refresh();
  }

  /** The editor window: Save, and shortcuts to save, close it, or go back to the preview. */
  private void buildEditorWindow() {
    Label hint = new Label(Messages.get("editor.hint", SAVE_KEY.getDisplayText()));
    BorderPane editorRoot = new BorderPane(editor);
    editorRoot.setTop(new ToolBar(saveButton, new Separator(), hint));
    Scene editorScene = new Scene(editorRoot, 640, 700);
    editorScene.getStylesheets().add(
        PreviewWindow.class.getResource("/css/editor.css").toExternalForm());
    editorScene.getAccelerators().put(SAVE_KEY, () -> {
      if (isModified()) {
        save();
      }
    });
    editorScene.getAccelerators().put(CLOSE_KEY, this::closeEditor);
    editorScene.getAccelerators().put(EDIT_KEY, stage::toFront);
    editorStage.setScene(editorScene);
    editorStage.setOnCloseRequest(e -> {
      e.consume(); // closed by closeEditor, unless the user cancels
      closeEditor();
    });
  }

  private boolean isEditing() {
    return editButton.isSelected();
  }

  private boolean isModified() {
    return isEditing() && !editor.getText().equals(savedText);
  }

  /**
   * Converts and shows the editor text while editing, otherwise the file as it is on disk.
   * When the same file is shown again, the scroll position is kept.
   */
  private void refresh() {
    String body;
    try {
      String markdown;
      if (isEditing()) {
        markdown = editor.getText();
      } else {
        lastModified = Files.getLastModifiedTime(file);
        markdown = read();
      }
      body = new MarkdownToHtml(file.getParent().toUri()).convert(markdown);
    } catch (IOException e) {
      body = "<p class=\"error\">" + MarkdownToHtml.escape(
          Messages.get("error.read", file, String.valueOf(e.getMessage()))) + "</p>";
    }
    updateControls();
    pendingScroll = file.equals(renderedFile) ? scrollPosition() : 0;
    renderedFile = file;
    view.getEngine().loadContent(HtmlTemplate.page(file.getFileName().toString(), body));
  }

  /** Works although JavaScript is disabled: only the page's own scripts are blocked. */
  private double scrollPosition() {
    try {
      return ((Number) view.getEngine().executeScript("window.scrollY")).doubleValue();
    } catch (RuntimeException e) {
      return 0;
    }
  }

  /** The first monospaced font installed, among the usual ones of macOS, Windows and Linux. */
  private static String monospacedFamily() {
    List<String> installed = Font.getFamilies();
    for (String family : List.of("Menlo", "Consolas", "DejaVu Sans Mono", "Liberation Mono")) {
      if (installed.contains(family)) {
        return family;
      }
    }
    return "Monospaced";
  }

  /** Title, path and buttons, according to the mode and the unsaved changes. */
  private void updateControls() {
    boolean editing = isEditing();
    String modified = isModified() ? " *" : "";
    stage.setTitle(Messages.get("preview.title", file.getFileName() + modified));
    editorStage.setTitle(Messages.get("editor.title", file.getFileName() + modified));
    pathLabel.setText(file.toString());
    backButton.setDisable(editing || history.isEmpty());
    reloadButton.setDisable(editing);
    saveButton.setDisable(!isModified());
  }

  /** UTF-8 first; if the file is not valid UTF-8, Latin-1 (which accepts any byte). */
  private String read() throws IOException {
    try {
      charset = StandardCharsets.UTF_8;
      return Files.readString(file, charset);
    } catch (MalformedInputException e) {
      charset = StandardCharsets.ISO_8859_1;
      return new String(Files.readAllBytes(file), charset);
    }
  }

  /** Shows the Markdown text of the file in the editor. */
  private void loadEditor() throws IOException {
    lastModified = Files.getLastModifiedTime(file);
    String text = read();
    crlf = text.contains("\r\n");
    savedText = text.replace("\r\n", "\n");
    int caret = editor.getCaretPosition();
    editor.setText(savedText);
    editor.positionCaret(Math.min(caret, savedText.length()));
  }

  private void openEditor() {
    try {
      loadEditor();
    } catch (IOException e) {
      editButton.setSelected(false);
      showError(Messages.get("error.read", file, e.getMessage()));
      return;
    }
    updateControls();
    if (!editorPlaced) {
      placeEditorNextToPreview();
      editorPlaced = true;
    }
    editorStage.show();
    editorStage.toFront();
    editor.requestFocus();
  }

  /**
   * Beside the preview: on its right, or on its left, if the screen has room there.
   * Otherwise the editor goes against the right edge of the screen, and the preview is moved,
   * and narrowed if needed (not below 480 pixels), to fit on its left.
   */
  private void placeEditorNextToPreview() {
    Rectangle2D screen = Screen.getScreensForRectangle(
        stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight())
        .stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
    double width = editorStage.getScene().getWidth();
    double right = stage.getX() + stage.getWidth();
    double x;
    if (right + width <= screen.getMaxX()) {
      x = right;
    } else if (stage.getX() - width >= screen.getMinX()) {
      x = stage.getX() - width;
    } else {
      x = screen.getMaxX() - width;
      double previewWidth = Math.min(stage.getWidth(), screen.getWidth() - width);
      if (previewWidth >= 480) {
        stage.setWidth(previewWidth);
        stage.setX(x - previewWidth);
      }
    }
    editorStage.setX(x);
    editorStage.setY(stage.getY());
    editorStage.setHeight(stage.getHeight());
  }

  /** Closes the editor window, after offering to save the changes. False if cancelled. */
  private boolean closeEditor() {
    editButton.setSelected(true);
    if (!canClose()) {
      return false; // cancelled: keep the editor
    }
    hideEditor();
    refresh(); // the file as it is on disk (changes may have been discarded)
    return true;
  }

  /** Closes the editor window, without saving. */
  private void hideEditor() {
    livePreview.stop();
    editButton.setSelected(false);
    editorStage.hide();
    updateControls();
  }

  /**
   * Saves the editor text. If the file was changed on disk since it was loaded (in
   * another editor, for example), asks before overwriting it.
   */
  private boolean save() {
    try {
      if (!Files.getLastModifiedTime(file).equals(lastModified)) {
        ButtonType overwrite = new ButtonType(Messages.get("dialog.ok"), ButtonData.OK_DONE);
        if (!ask(Messages.get("dialog.overwrite"), overwrite, cancelButton())
            .equals(Optional.of(overwrite))) {
          return false;
        }
      }
      write();
      return true;
    } catch (IOException e) {
      showError(Messages.get("error.save", file, e.getMessage()));
      return false;
    }
  }

  private void write() throws IOException {
    String text = editor.getText();
    Files.writeString(file, crlf ? text.replace("\n", "\r\n") : text, charset);
    lastModified = Files.getLastModifiedTime(file);
    savedText = text;
    updateControls();
  }

  /** Before closing the window: offers to save the unsaved changes. */
  private boolean canClose() {
    if (!isModified()) {
      return true;
    }
    ButtonType saveChanges = new ButtonType(Messages.get("editor.save"), ButtonData.YES);
    ButtonType discard = new ButtonType(Messages.get("dialog.dontSave"), ButtonData.NO);
    Optional<ButtonType> answer = ask(Messages.get("dialog.saveChanges", file.getFileName()),
        saveChanges, discard, cancelButton());
    return answer.equals(Optional.of(saveChanges)) ? save() : answer.equals(Optional.of(discard));
  }

  /**
   * JavaFX translates its own ButtonType.CANCEL into the system language, which may not be
   * BlueJ's: this one uses the extension's texts.
   */
  private static ButtonType cancelButton() {
    return new ButtonType(Messages.get("dialog.cancel"), ButtonData.CANCEL_CLOSE);
  }

  private Optional<ButtonType> ask(String question, ButtonType... buttons) {
    Alert alert = new Alert(Alert.AlertType.CONFIRMATION, question, buttons);
    alert.initOwner(editorStage.isShowing() ? editorStage : stage);
    alert.setHeaderText(null);
    alert.setTitle(Messages.get("dialog.title"));
    return alert.showAndWait();
  }

  /**
   * Every second: in the preview, shows the new version of the file; in the editor, loads
   * it only if there are no unsaved changes (otherwise, saving asks before overwriting).
   */
  private void checkForChanges() {
    try {
      if (Files.getLastModifiedTime(file).equals(lastModified)) {
        return;
      }
      if (!isEditing()) {
        refresh();
      } else if (!isModified()) {
        loadEditor();
      }
    } catch (IOException e) {
      // file briefly missing (being saved): try again on the next check
    }
  }

  private void goBack() {
    if (!history.isEmpty()) {
      file = history.pop();
      refresh();
    }
  }

  /**
   * Called when the WebView starts following a link. The displayed page comes from
   * {@code loadContent}, so its location is empty or {@code about:}: any other location
   * is a click by the user, which is handled here instead of by the WebView.
   */
  private void onNavigate(String location) {
    if (location == null || location.isBlank() || location.startsWith("about:")
        || location.startsWith("data:")) {
      return;
    }
    Platform.runLater(() -> {
      try {
        URI uri = new URI(location);
        if ("file".equalsIgnoreCase(uri.getScheme())) {
          URI withoutFragment = new URI(uri.getScheme(), uri.getSchemeSpecificPart(), null);
          Path target = Path.of(withoutFragment).normalize();
          if (isMarkdown(target) && Files.isRegularFile(target)) {
            if (isEditing()) {
              if (!canClose()) { // unsaved changes: Save, Don't Save or Cancel
                refresh();
                return;
              }
              hideEditor();
            }
            history.push(file);
            file = target;
            refresh();
            return;
          }
          openWithSystem(withoutFragment);
        } else {
          openWithSystem(uri);
        }
      } catch (URISyntaxException | IllegalArgumentException e) {
        showError(Messages.get("error.invalidLink", location));
      }
      refresh(); // the WebView left the document: show it again
    });
  }

  /** Browser for http(s) and mailto, associated application for a local file. */
  private static void openWithSystem(URI uri) {
    Thread thread = new Thread(() -> {
      try {
        if (!Desktop.isDesktopSupported()) {
          throw new IOException(Messages.get("error.desktopUnsupported"));
        }
        Desktop desktop = Desktop.getDesktop();
        if ("file".equalsIgnoreCase(uri.getScheme())) {
          desktop.open(new File(uri));
        } else {
          desktop.browse(uri);
        }
      } catch (Exception e) {
        Platform.runLater(() -> showError(Messages.get("error.open", uri, e.getMessage())));
      }
    }, "bluej-markdown-viewer-link");
    thread.setDaemon(true);
    thread.start();
  }

  private static void showError(String message) {
    Alert alert = new Alert(Alert.AlertType.WARNING, message);
    alert.initStyle(StageStyle.UTILITY);
    alert.setHeaderText(null);
    alert.setTitle(Messages.get("dialog.title"));
    alert.show();
  }
}
