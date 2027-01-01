package tools.vitruv.methodologist.setup.vsum.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static tools.vitruv.methodologist.setup.vsum.service.TestFiles.fixture;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;
import tools.vitruv.methodologist.setup.vsum.service.build.ImpactAnalysisRunner;
import tools.vitruv.methodologist.setup.vsum.service.build.MavenBuildRunner;
import tools.vitruv.methodologist.setup.vsum.service.constraints.ConstraintsProcessor;
import tools.vitruv.methodologist.setup.vsum.service.metamodel.MetamodelProcessor;
import tools.vitruv.methodologist.setup.vsum.service.problem.VsumBuildException;
import tools.vitruv.methodologist.setup.vsum.service.project.ProjectGenerator;
import tools.vitruv.methodologist.setup.vsum.service.project.ProjectLayout;
import tools.vitruv.methodologist.setup.vsum.service.reactions.ReactionsProcessor;
import tools.vitruv.methodologist.setup.vsum.service.views.NeoJoinChecker;
import tools.vitruv.methodologist.setup.vsum.service.views.NeoJoinViewDefinitionProcessor;

/**
 * Builds of {@code /api/vsum/artifacts} with a fake {@code mvn}: the first call writes the VSUM
 * jar, the analysis call ({@code -P impact-analysis}) runs the script of the test.
 */
@EnabledOnOs({OS.LINUX, OS.MAC})
class VsumArtifactsBuildTest {

  private static final VsumBuildRequest REQUEST =
      new VsumBuildRequest(
          List.of(fixture("model.ecore"), fixture("model2.ecore")),
          List.of(fixture("templateReactions.reactions")),
          List.of(),
          List.of());
  private static final String REPORT = "analysis/target/impact-analysis.json";

  @TempDir Path directory;

  private final VsumBuildProperties properties = new VsumBuildProperties();

  @Test
  void returnsOnlyTheJarWhenTheAnalysisIsDisabled() throws IOException {
    fakeMaven("echo unexpected > " + REPORT);

    Map<String, String> archive = unzip(service().buildArtifactsArchive(REQUEST));

    assertEquals(Map.of("vsum.jar", "jar"), archive);
    assertEquals(1, calls().size());
    assertFalse(calls().get(0).contains("impact-analysis"));
  }

  @Test
  void returnsTheJarAndTheReport() throws IOException {
    properties.getImpactAnalysis().setEnabled(true);
    fakeMaven("mkdir -p analysis/target", "printf '{\"formatVersion\":1}' > " + REPORT);

    Map<String, String> archive = unzip(service().buildArtifactsArchive(REQUEST));

    assertEquals(List.of("vsum.jar", "impact-analysis.json"), List.copyOf(archive.keySet()));
    assertEquals("{\"formatVersion\":1}", archive.get("impact-analysis.json"));
    assertEquals(2, calls().size());
    assertTrue(calls().get(1).contains("-P impact-analysis -pl analysis verify"), calls().get(1));
  }

  @Test
  void skipsTheAnalysisWithoutReactions() throws IOException {
    assertAnalysisSkipped(
        new VsumBuildRequest(REQUEST.metamodels(), List.of(), List.of(), List.of()));
  }

  @Test
  void skipsTheAnalysisWithOnlyTheUtilityClass() throws IOException {
    UploadedFile utility =
        new UploadedFile(
            "Utility.java.reactions",
            "package tools.vitruv.methodologisttemplate.consistency.utils;".getBytes());

    assertAnalysisSkipped(
        new VsumBuildRequest(REQUEST.metamodels(), List.of(), List.of(), List.of(), utility));
  }

  /** The analyser fails without Reactions files, so only the jar is built and returned. */
  private void assertAnalysisSkipped(VsumBuildRequest request) throws IOException {
    properties.getImpactAnalysis().setEnabled(true);
    fakeMaven("echo unexpected > " + REPORT);

    Map<String, String> archive = unzip(service().buildArtifactsArchive(request));

    assertEquals(Map.of("vsum.jar", "jar"), archive);
    assertEquals(1, calls().size());
    assertFalse(calls().get(0).contains("impact-analysis"));
  }

  @Test
  void returnsTheJarAndWarningsWhenTheAnalysisFails() throws IOException {
    properties.getImpactAnalysis().setEnabled(true);
    fakeMaven("mkdir -p analysis/target", "printf '{\"part' > " + REPORT, "exit 1");

    Map<String, String> archive = unzip(service().buildArtifactsArchive(REQUEST));

    assertEquals(List.of("vsum.jar", "warnings.json"), List.copyOf(archive.keySet()));
    assertEquals("jar", archive.get("vsum.jar"));
    List<?> warnings = new ObjectMapper().readValue(archive.get("warnings.json"), List.class);
    assertEquals(
        List.of(
            Map.of(
                "source", "ANALYSIS", "message", "The impact analysis failed without a message.")),
        warnings);
  }

  @Test
  void returnsTheJarWhenTheAnalysisFailsUnexpectedly() throws IOException {
    properties.getImpactAnalysis().setEnabled(true);
    fakeMaven("exit 0");
    ImpactAnalysisRunner failingAnalysis = mock(ImpactAnalysisRunner.class);
    when(failingAnalysis.analyze(any(), any(), any())).thenThrow(new IllegalStateException("bug"));

    Map<String, String> archive = unzip(service(failingAnalysis).buildArtifactsArchive(REQUEST));

    assertEquals(List.of("vsum.jar", "warnings.json"), List.copyOf(archive.keySet()));
    assertTrue(archive.get("warnings.json").contains("The impact analysis could not be run."));
  }

  @Test
  void jarAndProjectBuildsNeverRunTheAnalysis() throws IOException {
    properties.getImpactAnalysis().setEnabled(true);
    fakeMaven("echo unexpected");
    VsumProjectBuildService service = service();

    assertEquals("jar", new String(service.buildProjectJar(REQUEST), StandardCharsets.UTF_8));
    Map<String, String> project = unzip(service.buildProjectArchive(REQUEST));

    assertEquals(2, calls().size());
    assertTrue(calls().stream().noneMatch(call -> call.contains("impact-analysis")));
    assertFalse(project.containsKey("analysis/pom.xml"));
    assertFalse(project.get("pom.xml").contains("impact-analysis"));
  }

  @Test
  void aFailedBuildRunsNoAnalysis() throws IOException {
    properties.getImpactAnalysis().setEnabled(true);
    fakeMavenWithBuild("echo '[ERROR] compilation failed'; exit 1", "echo unexpected");
    VsumProjectBuildService service = service();

    assertThrows(VsumBuildException.class, () -> service.buildArtifactsArchive(REQUEST));

    assertEquals(1, calls().size());
  }

  private VsumProjectBuildService service() {
    return service(new ImpactAnalysisRunner(properties, new MavenBuildRunner(properties)));
  }

  private VsumProjectBuildService service(ImpactAnalysisRunner impactAnalysisRunner) {
    return new VsumProjectBuildService(
        new MetamodelProcessor(),
        new ReactionsProcessor(),
        new ConstraintsProcessor(),
        new NeoJoinChecker(),
        new NeoJoinViewDefinitionProcessor(),
        new ProjectGenerator(properties),
        new MavenBuildRunner(properties),
        impactAnalysisRunner,
        properties);
  }

  /** A fake {@code mvn} whose build writes the jar and whose analysis call runs the given lines. */
  private void fakeMaven(String... analysis) throws IOException {
    fakeMavenWithBuild(
        "mkdir -p vsum/target && printf jar > vsum/target/" + ProjectLayout.VSUM_JAR_FILENAME,
        String.join("\n", analysis));
  }

  private void fakeMavenWithBuild(String build, String analysis) throws IOException {
    Path fakeMaven = directory.resolve("mvn");
    Files.writeString(
        fakeMaven,
        String.join(
            "\n",
            "#!/bin/sh",
            "echo \"$*\" >> " + directory.resolve("calls"),
            "case \"$*\" in",
            "  *impact-analysis*)",
            analysis,
            "  ;;",
            "  *)",
            build,
            "  ;;",
            "esac",
            ""));
    assertTrue(fakeMaven.toFile().setExecutable(true));
    properties.setMavenCommand(fakeMaven.toString());
    properties.setMinFreeDiskSpace(DataSize.ofBytes(0));
  }

  private List<String> calls() throws IOException {
    Path calls = directory.resolve("calls");
    return Files.exists(calls) ? Files.readAllLines(calls) : List.of();
  }

  /** The files of a zip archive, in archive order, as UTF-8 text. */
  private static Map<String, String> unzip(byte[] archive) throws IOException {
    Map<String, String> files = new LinkedHashMap<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        if (!entry.isDirectory()) {
          files.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        }
      }
    }
    return files;
  }
}
