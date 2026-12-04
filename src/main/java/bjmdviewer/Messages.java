package bjmdviewer;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * The texts shown to the user, in the language chosen in BlueJ.
 *
 * <p>They are read from {@code /i18n/messages.properties} (English) and its translations,
 * such as {@code messages_fr.properties}. To add a language, add a file named after its
 * ISO code: BlueJ's language names ("french", "german"…) are matched with the English
 * names of the languages known to Java.
 */
final class Messages {

  private static final String BUNDLE = "i18n.messages";

  /** No fallback to the system language: an untranslated language gets English. */
  private static final ResourceBundle.Control NO_FALLBACK =
      ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

  /** System language until {@link #useBlueJLanguage} is called (and outside BlueJ). */
  private static volatile ResourceBundle bundle = load(Locale.getDefault());

  private Messages() {
  }

  /**
   * Uses the language of BlueJ's {@code bluej.language} property, such as "french".
   * BlueJ itself uses English when the property is not set.
   */
  static void useBlueJLanguage(String language) {
    bundle = load(localeOf(language == null ? "english" : language));
  }

  /** The text for this key, with {0}, {1}… replaced by the arguments. */
  static String get(String key, Object... args) {
    String text;
    try {
      text = bundle.getString(key);
    } catch (MissingResourceException e) {
      return key; // a forgotten key shows up in the interface instead of failing
    }
    for (int i = 0; i < args.length; i++) {
      text = text.replace("{" + i + "}", String.valueOf(args[i]));
    }
    return text;
  }

  private static ResourceBundle load(Locale locale) {
    return ResourceBundle.getBundle(BUNDLE, locale, Messages.class.getClassLoader(), NO_FALLBACK);
  }

  /** "french" gives fr: the language whose English name matches; English if none does. */
  private static Locale localeOf(String blueJLanguage) {
    for (String code : Locale.getISOLanguages()) {
      Locale locale = Locale.of(code);
      if (locale.getDisplayLanguage(Locale.ENGLISH).equalsIgnoreCase(blueJLanguage)) {
        return locale;
      }
    }
    return Locale.ENGLISH;
  }
}
