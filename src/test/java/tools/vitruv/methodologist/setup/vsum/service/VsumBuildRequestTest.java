package tools.vitruv.methodologist.setup.vsum.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import tools.vitruv.methodologist.setup.exception.MethodologistSetupException;

class VsumBuildRequestTest {

  private static final String UTILITY_SOURCE =
      "package tools.vitruv.methodologisttemplate.consistency.utils;\n\n"
          + "public final class Utility {\n  private Utility() {}\n}\n";

  @Test
  void readsAllUploads() {
    VsumBuildRequest request =
        VsumBuildRequest.fromMultipart(
            List.of(file("m.ecore")), List.of(file("r.reactions")), List.of(file("c.ocl")), null);

    assertEquals("m.ecore", request.metamodels().get(0).fileName());
    assertEquals("r.reactions", request.reactions().get(0).fileName());
    assertEquals("c.ocl", request.constraints().get(0).fileName());
    assertTrue(request.viewDefinitions().isEmpty());
  }

  @Test
  void requiresAtLeastOneMetamodel() {
    MethodologistSetupException exception =
        assertThrows(
            MethodologistSetupException.class,
            () -> VsumBuildRequest.fromMultipart(List.of(), null, null, null));

    assertEquals(VsumErrorCodes.INPUT_ERROR, exception.getErrorCode());
  }

  @Test
  void rejectsWrongExtensions() {
    MethodologistSetupException exception =
        assertThrows(
            MethodologistSetupException.class,
            () ->
                VsumBuildRequest.fromMultipart(
                    List.of(file("m.ecore")), List.of(file("r.txt")), null, null));

    assertTrue(exception.getMessage().contains("'.reactions'"), exception.getMessage());
  }

  @Test
  void rejectsViewDefinitionsWithoutTheNeoJoinExtension() {
    MethodologistSetupException exception =
        assertThrows(
            MethodologistSetupException.class,
            () ->
                VsumBuildRequest.fromMultipart(
                    List.of(file("m.ecore")), null, null, List.of(file("view.txt"))));

    assertEquals(VsumErrorCodes.INPUT_ERROR, exception.getErrorCode());
    assertTrue(exception.getMessage().contains("'.nj'"), exception.getMessage());
  }

  @Test
  void acceptsViewDefinitionsWithTheNeoJoinExtension() {
    VsumBuildRequest request =
        VsumBuildRequest.fromMultipart(
            List.of(file("m.ecore")), null, null, List.of(file("Components.NJ")));

    assertEquals("Components.NJ", request.viewDefinitions().get(0).fileName());
  }

  @Test
  void rejectsEmptyFiles() {
    MockMultipartFile empty = new MockMultipartFile("metamodelFiles", "m.ecore", null, new byte[0]);

    assertThrows(
        MethodologistSetupException.class,
        () -> VsumBuildRequest.fromMultipart(List.of(empty), null, null, null));
  }

  @Test
  void rejectsDuplicateFileNames() {
    assertThrows(
        MethodologistSetupException.class,
        () ->
            VsumBuildRequest.fromMultipart(
                List.of(file("m.ecore"), file("M.ecore")), null, null, null));
  }

  @Test
  void sanitizesClientSuppliedFileNames() {
    assertEquals("evil.ecore", UploadedFile.sanitizeFileName("../../etc/evil.ecore"));
    assertEquals("model.ecore", UploadedFile.sanitizeFileName("C:\\Users\\me\\model.ecore"));
    assertEquals("my_model__1_.ecore", UploadedFile.sanitizeFileName("my model (1).ecore"));
    assertEquals("", UploadedFile.sanitizeFileName(null));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Utility.java", "Utility.java.reactions"})
  void acceptsTheUtilityClassWithTheReactions(String name) {
    VsumBuildRequest request =
        VsumBuildRequest.fromMultipart(
            List.of(file("m.ecore")),
            List.of(file("r.reactions"), utilityClass(name, UTILITY_SOURCE)),
            null,
            null);

    assertEquals(
        List.of("r.reactions"), request.reactions().stream().map(UploadedFile::fileName).toList());
    assertEquals(name, request.utilityClass().fileName());
    assertEquals(UTILITY_SOURCE, request.utilityClass().text());
  }

  @Test
  void requestsWithoutTheUtilityClassHaveNone() {
    VsumBuildRequest request =
        VsumBuildRequest.fromMultipart(
            List.of(file("m.ecore")), List.of(file("r.reactions")), null, null);

    assertNull(request.utilityClass());
    assertEquals(
        new VsumBuildRequest(
            List.of(new UploadedFile("m.ecore", "content".getBytes())),
            List.of(new UploadedFile("r.reactions", "content".getBytes())),
            List.of(),
            List.of()),
        request);
  }

  @Test
  void rejectsOtherJavaFilesWithTheReactions() {
    for (String name : List.of("Helper.java", "utility.java", "Helper.java.reactions")) {
      MethodologistSetupException exception =
          assertThrows(
              MethodologistSetupException.class,
              () ->
                  VsumBuildRequest.fromMultipart(
                      List.of(file("m.ecore")),
                      List.of(file("r.reactions"), utilityClass(name, UTILITY_SOURCE)),
                      null,
                      null));

      assertEquals(VsumErrorCodes.INPUT_ERROR, exception.getErrorCode());
      assertEquals(
          "Uploaded reactions file '"
              + name
              + "' must have the extension '.reactions'; the only Java file accepted with the"
              + " reactions is the utility class Utility.java",
          exception.getMessage());
    }
  }

  @Test
  void rejectsAUtilityClassInAnotherPackage() {
    MethodologistSetupException exception =
        assertThrows(
            MethodologistSetupException.class,
            () ->
                VsumBuildRequest.fromMultipart(
                    List.of(file("m.ecore")),
                    List.of(
                        utilityClass(
                            "// package tools.vitruv.methodologisttemplate.consistency.utils;\n"
                                + "package com.example;\npublic final class Utility {}\n")),
                    null,
                    null));

    assertEquals(VsumErrorCodes.INPUT_ERROR, exception.getErrorCode());
    assertEquals(
        "The utility class Utility.java must be in the package"
            + " tools.vitruv.methodologisttemplate.consistency.utils, but it declares the package"
            + " com.example",
        exception.getMessage());
  }

  @Test
  void rejectsAUtilityClassWithoutPackage() {
    MethodologistSetupException exception =
        assertThrows(
            MethodologistSetupException.class,
            () ->
                VsumBuildRequest.fromMultipart(
                    List.of(file("m.ecore")),
                    List.of(utilityClass("public final class Utility {}\n")),
                    null,
                    null));

    assertTrue(
        exception.getMessage().endsWith("but it declares no package"), exception.getMessage());
  }

  @Test
  void rejectsTheUtilityClassSentTwice() {
    MethodologistSetupException exception =
        assertThrows(
            MethodologistSetupException.class,
            () ->
                VsumBuildRequest.fromMultipart(
                    List.of(file("m.ecore")),
                    List.of(
                        utilityClass(UTILITY_SOURCE),
                        utilityClass("Utility.java.reactions", UTILITY_SOURCE)),
                    null,
                    null));

    assertEquals(VsumErrorCodes.INPUT_ERROR, exception.getErrorCode());
    assertEquals(
        "The utility class Utility.java was uploaded more than once", exception.getMessage());
  }

  private static MockMultipartFile utilityClass(String source) {
    return utilityClass("Utility.java", source);
  }

  private static MockMultipartFile utilityClass(String name, String source) {
    return new MockMultipartFile("reactionFiles", name, "text/x-java-source", source.getBytes());
  }

  private static MockMultipartFile file(String name) {
    return new MockMultipartFile("file", name, "text/plain", "content".getBytes());
  }
}
