package tools.vitruv.methodologist.setup.vsum.service;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.multipart.MultipartFile;
import tools.vitruv.methodologist.setup.exception.MethodologistSetupException;
import tools.vitruv.methodologist.setup.vsum.service.project.ProjectLayout;
import tools.vitruv.methodologist.setup.vsum.service.reactions.ReactionsProcessor;

/**
 * The Java utility class that the backend generates from the utility methods of a VSUM and sends
 * along with the reactions ({@value ProjectLayout#UTILITY_CLASS_FILENAME} in the package {@value
 * ProjectLayout#UTILITY_CLASS_PACKAGE}). It is the only Java file accepted with the reactions. The
 * backend completes the names in the reactions part with {@code .reactions}, so it arrives as
 * {@code Utility.java.reactions}; other clients may send it as {@code Utility.java}.
 */
final class UtilityClass {

  /** The names the utility class is accepted with. */
  static final Set<String> FILE_NAMES =
      Set.of(
          ProjectLayout.UTILITY_CLASS_FILENAME,
          ProjectLayout.UTILITY_CLASS_FILENAME + VsumBuildRequest.REACTIONS_EXTENSION);

  private static final Pattern PACKAGE_DECLARATION =
      Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
  private static final String LABEL = "utility class " + ProjectLayout.UTILITY_CLASS_FILENAME;

  private UtilityClass() {
    throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
  }

  /**
   * Returns whether an upload of the reactions part is the utility class.
   *
   * @param file an upload of the reactions part
   * @return whether its file name is the one of the utility class
   */
  static boolean isUtilityClass(MultipartFile file) {
    return file != null
        && FILE_NAMES.contains(UploadedFile.sanitizeFileName(file.getOriginalFilename()));
  }

  /**
   * Returns whether an upload of the reactions part is a Java file other than the utility class.
   *
   * @param file an upload of the reactions part
   * @return whether it has the extension {@code .java}, possibly completed with {@code .reactions}
   */
  static boolean isOtherJavaFile(MultipartFile file) {
    if (file == null || isUtilityClass(file)) {
      return false;
    }
    String name =
        UploadedFile.sanitizeFileName(file.getOriginalFilename()).toLowerCase(Locale.ROOT);
    return name.endsWith(".java") || name.endsWith(".java" + VsumBuildRequest.REACTIONS_EXTENSION);
  }

  /**
   * Returns the error for a Java file other than the utility class.
   *
   * @param file the Java file
   * @return the exception to throw
   */
  static MethodologistSetupException otherJavaFile(MultipartFile file) {
    return new MethodologistSetupException(
        VsumErrorCodes.INPUT_ERROR,
        String.format(
            "Uploaded reactions file '%s' must have the extension '.reactions'; the only Java file"
                + " accepted with the reactions is the %s",
            UploadedFile.sanitizeFileName(file.getOriginalFilename()), LABEL));
  }

  /**
   * Reads the utility class from the uploads of the reactions part that have its file name.
   *
   * @param uploads those uploads; at most one is allowed
   * @return the utility class, or {@code null} if there is none
   * @throws MethodologistSetupException when it was uploaded more than once, is empty, or does not
   *     declare the expected package
   */
  static UploadedFile read(List<MultipartFile> uploads) {
    if (uploads.isEmpty()) {
      return null;
    }
    if (uploads.size() > 1) {
      throw new MethodologistSetupException(
          VsumErrorCodes.INPUT_ERROR, "The " + LABEL + " was uploaded more than once");
    }
    UploadedFile file = UploadedFile.fromMultipart(uploads.get(0), LABEL, null);
    String declared = declaredPackage(file.text());
    if (!ProjectLayout.UTILITY_CLASS_PACKAGE.equals(declared)) {
      throw new MethodologistSetupException(
          VsumErrorCodes.INPUT_ERROR,
          String.format(
              "The %s must be in the package %s, but %s",
              LABEL,
              ProjectLayout.UTILITY_CLASS_PACKAGE,
              declared == null ? "it declares no package" : "it declares the package " + declared));
    }
    return file;
  }

  /** The package the Java source declares, or {@code null}; comments are ignored. */
  static String declaredPackage(String source) {
    String code = ReactionsProcessor.stripComments(source.replace("\uFEFF", ""));
    Matcher matcher = PACKAGE_DECLARATION.matcher(code);
    return matcher.find() ? matcher.group(1) : null;
  }
}
